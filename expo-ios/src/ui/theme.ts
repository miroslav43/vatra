// Culorile Vatra (aceleași ca backend/app/web/app.css și android/.../ui/theme/Theme.kt), pe un aspect
// iOS obișnuit: fundal gri deschis, carduri albe, fontul sistemului. Textul urmează mărimea din iOS.

export const colors = Object.freeze({
  ink: '#111111',
  inkSoft: '#3d3d3d',
  inkMuted: '#595959',
  background: '#f2f2f7',
  surface: '#ffffff',
  separator: '#c6c6c8',
  ember: '#8a2a06',
  emberContainer: '#ffe0d2',
  danger: '#b00020',
  dangerContainer: '#ffdad6',
  safe: '#1b5e20',
  safeContainer: '#dcefdc',
  neutralButton: '#e5e5ea',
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
