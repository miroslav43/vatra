// „Chrome pe Windows”: cum apare pagina la „Unde sunt conectat”. Din `userAgentData`, cu rezervă pe `userAgent`.

const LABEL_MAX = 60;

function systemName(hint, agent) {
  if (/chrom(e )?os/i.test(hint) || /CrOS/.test(agent)) return 'Chromebook';
  if (/windows/i.test(hint) || /Windows/.test(agent)) return 'Windows';
  if (/android/i.test(hint) || /Android/.test(agent)) return 'Android';
  if (/iPhone|iPad/.test(agent)) return 'iPhone';
  if (/mac/i.test(hint) || /Macintosh|Mac OS X/.test(agent)) return 'Mac';
  if (/linux/i.test(hint) || /Linux/.test(agent)) return 'Linux';
  return 'calculator';
}

function browserName(brands, agent) {
  if (brands.some((brand) => /edge/i.test(brand)) || /Edg\//.test(agent)) return 'Edge';
  if (/OPR\//.test(agent)) return 'Opera';
  if (/Firefox\//.test(agent)) return 'Firefox';
  if (brands.length > 0 || /Chrome\/|CriOS\//.test(agent)) return 'Chrome';
  return /Safari\//.test(agent) ? 'Safari' : 'browser';
}

export function deviceLabel() {
  const agent = navigator.userAgent ?? '';
  const hints = navigator.userAgentData;
  const brands = (hints?.brands ?? []).map((item) => item.brand);
  return `${browserName(brands, agent)} pe ${systemName(hints?.platform ?? '', agent)}`.slice(0, LABEL_MAX);
}
