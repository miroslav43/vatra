// Culorile Vatra, aceleași ca pe telefonul Android (android/.../ui/theme/Theme.kt) și pe web
// (backend/app/web/app.css): stilul Apple aprobat (runda 3). Fundal #F2F2F7, carduri albe, un singur accent
// albastru; roșul doar pentru pericol și „Ajutor acum”. Vezi .ux-profile.md (regula 6: Android ⇄ iOS).

export const colors = Object.freeze({
  ink: '#1c1c1e',
  inkSoft: '#3a3a3c',
  inkMuted: '#6c6c70',          // text secundar, contrast 5,1:1 pe alb
  background: '#f2f2f7',
  surface: '#ffffff',
  separator: '#c6c6c8',
  chevron: '#c4c4c7',           // săgețile din liste, doar decorative
  accent: '#0071e3',
  accentElder: '#0a4699',       // accentul bunicii, contrast peste 7:1
  accentContainer: '#e5f0fc',
  attention: '#9a4a00',
  attentionContainer: '#fff0de',
  danger: '#c0182b',
  dangerElder: '#a30f22',
  dangerContainer: '#fde8ea',
  safe: '#1b6e34',
  safeContainer: '#e4f4e8',
  neutralButton: '#e5e5ea',
  hearthNight: '#120c09',       // fundalul din spatele focului
});

/** Pătratele colorate ale iconițelor, ca în Setări și în Assistive Access (doar decorative). */
export const tiles = Object.freeze({
  blue: '#0a84ff',
  green: '#34c759',
  orange: '#ff9500',
  indigo: '#5856d6',
  gray: '#8e8e93',
});

export const space = Object.freeze({ xs: 4, s: 8, m: 12, l: 16, xl: 24 });

export const radius = 12;

/** Ținta minimă de atingere cerută pentru bunică și pentru toată lumea: 48 pt (Apple cere 44). */
export const MIN_TOUCH = 48;

/** Butoanele bunicii: 72 pt, ca pe Android (VatraTheme pentru bunică: butoane de 72dp, text de 22sp). */
export const ELDER_TOUCH = 72;

export const text = Object.freeze({
  largeTitle: { fontSize: 34, lineHeight: 41, fontWeight: '700' as const, color: colors.ink },
  title: { fontSize: 22, lineHeight: 28, fontWeight: '600' as const, color: colors.ink },
  headline: { fontSize: 18, lineHeight: 24, fontWeight: '600' as const, color: colors.ink },
  body: { fontSize: 17, lineHeight: 24, color: colors.ink },
  meta: { fontSize: 15, lineHeight: 21, color: colors.inkMuted },
  section: { fontSize: 15, lineHeight: 20, fontWeight: '600' as const, color: colors.inkSoft },
});

/** Textul mai mare de pe ecranele bunicii; tot urmează mărimea aleasă în iOS. */
export const elderText = Object.freeze({
  title: { fontSize: 28, lineHeight: 34, fontWeight: '700' as const, color: colors.ink },
  headline: { fontSize: 24, lineHeight: 30, fontWeight: '600' as const, color: colors.ink },
  body: { fontSize: 22, lineHeight: 30, color: colors.ink },
  meta: { fontSize: 18, lineHeight: 25, color: colors.inkMuted },
});
