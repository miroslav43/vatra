/* Eticheta dispozitivului, așa cum o vede părintele în „Copiii mei”: „Chrome pe Windows”, „Edge pe Mac”,
   „Chrome pe Chromebook”. Se ia din `navigator.userAgentData`, cu rezervă pe `userAgent`. Serverul primește cel mult
   60 de caractere. */

const LABEL_MAX = 60;

/** Sistemul, în cuvintele pe care le știe un părinte. */
function systemName() {
  const hint = navigator.userAgentData?.platform ?? "";
  const agent = navigator.userAgent ?? "";
  if (/chrom(e )?os/i.test(hint) || /CrOS/.test(agent)) return "Chromebook";
  if (/windows/i.test(hint) || /Windows/.test(agent)) return "Windows";
  if (/mac/i.test(hint) || /Macintosh|Mac OS X/.test(agent)) return "Mac";
  if (/android/i.test(hint) || /Android/.test(agent)) return "Android";
  if (/linux/i.test(hint) || /Linux/.test(agent)) return "Linux";
  return "calculator";
}

/** Edge și Chrome sunt singurele browsere pe care merge extensia; orice altă bază Chromium se numește tot „Chrome”. */
function browserName() {
  const brands = (navigator.userAgentData?.brands ?? []).map((item) => item.brand);
  if (brands.some((brand) => /edge/i.test(brand))) return "Edge";
  if (brands.length) return "Chrome";
  return /Edg\//.test(navigator.userAgent ?? "") ? "Edge" : "Chrome";
}

function deviceLabel() {
  return `${browserName()} pe ${systemName()}`.slice(0, LABEL_MAX);
}
