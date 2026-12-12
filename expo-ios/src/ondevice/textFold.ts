// Normalizarea textului, exact ca `rules._fold_with_index` de pe server și TextFold.kt de pe Android:
// litere mici, fără diacritice (NFKD, apoi fără semnele combinante), apostrofurile și cratimele tipografice
// unificate, spațiile comprimate într-unul singur. Se lucrează pe puncte de cod (emoji = un caracter).
// Șirurile JavaScript sunt UTF-16, ca în Java, deci pozițiile din potriviri sunt aceleași ca pe Android.

const ASCII_LIMIT = 0x80;

/** Blocurile de semne combinante (diacriticele separate de literă după NFKD). */
const COMBINING_RANGES: readonly (readonly [number, number])[] = [
  [0x0300, 0x036f], [0x1ab0, 0x1aff], [0x1dc0, 0x1dff], [0x20d0, 0x20ff], [0xfe20, 0xfe2f],
];

/** Rezerva fără `String.prototype.normalize`: literele cu diacritice obișnuite din română și vecini. */
const FALLBACK_BASE: Readonly<Record<string, string>> = {
  ă: 'a', â: 'a', á: 'a', à: 'a', ä: 'a', ã: 'a', å: 'a', î: 'i', í: 'i', ì: 'i', ï: 'i',
  ș: 's', ş: 's', ț: 't', ţ: 't', é: 'e', è: 'e', ê: 'e', ë: 'e', ó: 'o', ò: 'o', ô: 'o',
  ö: 'o', õ: 'o', ő: 'o', ú: 'u', ù: 'u', û: 'u', ü: 'u', ű: 'u', ç: 'c', ñ: 'n',
};

function isCombining(cp: number): boolean {
  return COMBINING_RANGES.some(([from, to]) => cp >= from && cp <= to);
}

const CAN_NORMALIZE = (() => {
  try {
    return typeof ''.normalize === 'function' && 'ă'.normalize('NFKD').length === 2;
  } catch {
    return false;
  }
})();

export function nfkd(value: string): string {
  return CAN_NORMALIZE ? value.normalize('NFKD') : value;
}

export function nfkc(value: string): string | null {
  return CAN_NORMALIZE ? value.normalize('NFKC') : null;
}

function foldCodePoint(cp: number): string {
  if (cp < ASCII_LIMIT) return String.fromCharCode(cp).toLowerCase();
  const char = String.fromCodePoint(cp);
  if (!CAN_NORMALIZE) {
    const low = char.toLowerCase();
    return FALLBACK_BASE[low] ?? low;
  }
  let out = '';
  for (const part of nfkd(char)) {
    for (const low of part.toLowerCase()) {
      if (!isCombining(low.codePointAt(0) ?? 0)) out += low;
    }
  }
  return out;
}

const isHigh = (unit: number) => unit >= 0xd800 && unit <= 0xdbff;
const isLow = (unit: number) => unit >= 0xdc00 && unit <= 0xdfff;

export class TextFold {
  constructor(
    private readonly charMap: ReadonlyMap<number, number>,
    private readonly whitespace: ReadonlySet<number>,
  ) {}

  fold(text: string): string {
    let out = '';
    let pendingSpace = false;
    for (const char of text) {
      const raw = char.codePointAt(0) ?? 0;
      const cp = this.charMap.get(raw) ?? raw;
      if (this.whitespace.has(cp)) {
        pendingSpace = true;
        continue;
      }
      if (pendingSpace && out.length > 0) out += ' ';
      pendingSpace = false;
      out += foldCodePoint(cp);
    }
    return out;
  }

  /** Cuvintele unui text, ca `str.split()` din Python (fără bucăți goale). */
  words(text: string): string[] {
    const words: string[] = [];
    let current = '';
    for (const char of text) {
      if (this.whitespace.has(char.codePointAt(0) ?? 0)) {
        if (current) words.push(current);
        current = '';
      } else {
        current += char;
      }
    }
    if (current) words.push(current);
    return words;
  }

  /**
   * Indicele aflat la `count` puncte de cod de `index` (negativ = înapoi), oprit la marginile textului.
   * Fereastra de urgență din Python se numără în puncte de cod, nu în unități UTF-16.
   */
  static shift(text: string, index: number, count: number): number {
    let position = index;
    let left = Math.abs(count);
    while (left > 0) {
      if (count < 0) {
        if (position <= 0) return 0;
        const pair = position >= 2 && isLow(text.charCodeAt(position - 1)) && isHigh(text.charCodeAt(position - 2));
        position -= pair ? 2 : 1;
      } else {
        if (position >= text.length) return text.length;
        const pair = position + 1 < text.length && isHigh(text.charCodeAt(position)) && isLow(text.charCodeAt(position + 1));
        position += pair ? 2 : 1;
      }
      left -= 1;
    }
    return position;
  }
}
