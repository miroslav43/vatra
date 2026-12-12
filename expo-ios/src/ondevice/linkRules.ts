// Analiza locală a linkurilor, fără rețea: aceeași logică cu `rules.extract_links`, `rules._split`
// (adică `urllib.parse.urlsplit` din Python 3.12) și `rules.assess_link`, portată din LinkRules.kt.
// Contează doar nivelul de risc; motivele nu ajung pe ecran.

import { nfkc } from './textFold';

export type LinkRisk = 'none' | 'low' | 'medium' | 'high';

export interface LinkLists {
  readonly shorteners: ReadonlySet<string>;
  readonly riskyTlds: ReadonlySet<string>;
  readonly brandTokens: ReadonlySet<string>;
  readonly brandParts: readonly string[];
  readonly official: ReadonlySet<string>;
  readonly secondLevel: ReadonlySet<string>;
  readonly points: Readonly<Record<string, number>>;
  readonly highScore: number;
  readonly mediumScore: number;
  readonly minHyphens: number;
}

// --------------------------------------------- ajutoare cu semantica Kotlin (substringBefore/After)

function before(value: string, delimiter: string): string {
  const index = value.indexOf(delimiter);
  return index < 0 ? value : value.slice(0, index);
}

function after(value: string, delimiter: string, missing: string = value): string {
  const index = value.indexOf(delimiter);
  return index < 0 ? missing : value.slice(index + delimiter.length);
}

function afterLast(value: string, delimiter: string): string {
  const index = value.lastIndexOf(delimiter);
  return index < 0 ? value : value.slice(index + delimiter.length);
}

function allAscii(value: string): boolean {
  for (let i = 0; i < value.length; i += 1) if (value.charCodeAt(i) >= 0x80) return false;
  return true;
}

// --------------------------------------------- urlsplit, redus la ce folosește rules._split

interface Parsed {
  readonly netloc: string;
  readonly hostname: string;
  readonly ipLiteral: boolean;
}

const SCHEME_CHARS = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789+-.';
const MAX_PORT = 65535;
const IPV_FUTURE = /^v[a-fA-F0-9]+\.[^\n]+$/;

function netlocOf(candidate: string): string {
  const colon = candidate.indexOf(':');
  let rest = candidate;
  const first = candidate.charAt(0);
  if (colon > 0 && /^[A-Za-z]$/.test(first) && [...candidate.slice(0, colon)].every((c) => SCHEME_CHARS.includes(c))) {
    rest = candidate.slice(colon + 1);
  }
  if (!rest.startsWith('//')) return '';
  let end = -1;
  for (let i = 2; i < rest.length; i += 1) {
    if (rest[i] === '/' || rest[i] === '?' || rest[i] === '#') {
      end = i;
      break;
    }
  }
  return rest.slice(2, end < 0 ? rest.length : end);
}

/** `_check_bracketed_host`: „v…” trebuie să fie IPvFuture; altfel ce are „:” trece drept IPv6. */
function bracketedHostValid(hostname: string): boolean {
  return hostname.startsWith('v') ? IPV_FUTURE.test(hostname) : hostname.includes(':');
}

/** `urlsplit` + `_check_bracketed_netloc`: parantezele drepte doar în jurul unui IPv6 valid. */
function bracketsValid(netloc: string): boolean {
  const open = netloc.includes('[');
  const close = netloc.includes(']');
  if (open !== close) return false;
  if (!open) return true;
  const hostAndPort = afterLast(netloc, '@');
  let hostname: string;
  if (hostAndPort.includes('[')) {
    if (before(hostAndPort, '[') !== '') return false;
    const inside = after(hostAndPort, '[');
    hostname = before(inside, ']');
    const tail = inside.includes(']') ? after(inside, ']') : '';
    if (tail && !tail.startsWith(':')) return false;
  } else {
    hostname = before(hostAndPort, ':');
  }
  return bracketedHostValid(hostname);
}

/** `_checknetloc`: caractere care, după NFKC, ar schimba unde duce adresa. */
function nfkcValid(netloc: string): boolean {
  if (!netloc || allAscii(netloc)) return true;
  const stripped = netloc.replace(/[@:#?]/g, '');
  const normalized = nfkc(stripped);
  if (normalized === null || stripped === normalized) return true;
  return ![...normalized].some((c) => '/?#@:'.includes(c));
}

function validPort(port: string): boolean {
  if (!/^[0-9]*$/.test(port)) return false;
  const significant = port.replace(/^0+/, '');
  return significant.length <= String(MAX_PORT).length && (Number.parseInt(significant, 10) || 0) <= MAX_PORT;
}

/** null exact când Python aruncă ValueError. */
function split(url: string, webScheme: RegExp): Parsed | null {
  // ca un browser: „\” devine „/”, iar caracterele de control și spațiile dispar
  let cleaned = '';
  for (const unit of url.replace(/\\/g, '/')) {
    const code = unit.charCodeAt(0);
    if (code > 0x20 && code !== 0x7f) cleaned += unit;
  }
  const candidate = webScheme.test(cleaned) ? cleaned : `http://${cleaned}`;
  const netloc = netlocOf(candidate);
  if (!bracketsValid(netloc) || !nfkcValid(netloc)) return null;
  const hostinfo = afterLast(netloc, '@');
  const bracketed = hostinfo.includes('[');
  let hostname: string;
  let port: string;
  if (bracketed) {
    const inside = after(hostinfo, '[');
    hostname = before(inside, ']');
    port = inside.includes(']') ? after(after(inside, ']'), ':', '') : '';
  } else {
    hostname = before(hostinfo, ':');
    port = after(hostinfo, ':', '');
  }
  if (port && !validPort(port)) return null;
  // cu paranteze, doar o adresă IPv6 validă ajunge aici (sau forma „v1.x”, care nu e IP)
  return { netloc, hostname, ipLiteral: bracketed && !hostname.startsWith('v') };
}

// --------------------------------------------- regulile linkurilor

function isOctet(octet: string): boolean {
  if (!octet || octet.length > 3 || !/^[0-9]+$/.test(octet)) return false;
  if (octet !== '0' && octet.startsWith('0')) return false;
  return Number.parseInt(octet, 10) <= 255;
}

/** `ipaddress.IPv4Address`: patru octeți zecimali, fără zerouri la început, cel mult 255. */
function isIpv4(host: string): boolean {
  const octets = host.split('.');
  return octets.length === 4 && octets.every(isOctet);
}

export class LinkRules {
  constructor(
    private readonly linkRegex: RegExp, // globală, fără diferență de majuscule
    private readonly stripTrailing: ReadonlySet<string>,
    private readonly callToAction: RegExp,
    private readonly confidenceByRisk: Readonly<Partial<Record<LinkRisk, number>>>,
    private readonly ctaConfidence: number,
    private readonly lists: LinkLists,
    private readonly webScheme: RegExp, // ancorată la început
  ) {}

  /** Linkurile exact cum apar în text, fără punctuația de la final, fără repetări. */
  extract(text: string): string[] {
    const found = new Set<string>();
    this.linkRegex.lastIndex = 0;
    let match: RegExpExecArray | null;
    while ((match = this.linkRegex.exec(text)) !== null) {
      if (match[0].length === 0) {
        this.linkRegex.lastIndex += 1;
        continue;
      }
      let link = match[0];
      while (link.length > 0 && this.stripTrailing.has(link[link.length - 1] ?? '')) link = link.slice(0, -1);
      if (link) found.add(link);
    }
    return [...found];
  }

  /** Încrederea pentru tiparul „link suspect” (`rules._link_confidence`); `folded` = textul normalizat. */
  confidence(link: string, folded: string): number {
    const risk = this.assess(link);
    if (risk === 'low' && this.callToAction.test(folded)) return this.ctaConfidence;
    return this.confidenceByRisk[risk] ?? 0;
  }

  assess(url: string): LinkRisk {
    const parsed = split(url, this.webScheme);
    if (!parsed) return 'high';
    let host = parsed.hostname.toLowerCase();
    if (host.startsWith('www.')) host = host.slice(4);
    if (!host) return 'medium';
    if (parsed.netloc.includes('@') || url.includes('\\') || parsed.netloc.endsWith(':')) return 'high';
    const registered = this.registered(host);
    if (this.lists.official.has(registered) || this.lists.official.has(host)) return 'none';
    if (parsed.ipLiteral || isIpv4(host)) return 'high';
    if (host.includes('xn--')) return 'high';
    return this.scored(host, registered);
  }

  private scored(host: string, registered: string): LinkRisk {
    const { lists } = this;
    const checks: [string, boolean][] = [
      ['shortener', lists.shorteners.has(registered)],
      ['risky_tld', lists.riskyTlds.has(afterLast(host, '.'))],
      ['brand', this.looksLikeBrand(host)],
      ['hyphens', [...host].filter((c) => c === '-').length >= lists.minHyphens],
    ];
    const score = checks.filter(([, hit]) => hit).reduce((sum, [name]) => sum + (lists.points[name] ?? 0), 0);
    if (score >= lists.highScore) return 'high';
    if (score >= lists.mediumScore) return 'medium';
    return 'low';
  }

  private registered(host: string): string {
    const labels = host.split('.');
    const parts = labels.length >= 3 && this.lists.secondLevel.has(labels[labels.length - 2] ?? '') ? 3 : 2;
    return labels.slice(-parts).join('.');
  }

  private looksLikeBrand(host: string): boolean {
    return host.split(/[.-]/).some((token) => this.lists.brandTokens.has(token))
      || this.lists.brandParts.some((part) => host.includes(part));
  }
}
