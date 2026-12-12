// Anunțul unei cereri noi cât aplicația e deschisă: o notificare LOCALĂ cu text generic și o vibrație.
// Push nu există în Expo Go, deci nu cerem token push și nu chemăm `/devices/push-token`.
// Notificarea nu conține nume, situație sau conținut (00-MASTER §3, „Notificarea FCM”).

import * as Haptics from 'expo-haptics';
import * as Notifications from 'expo-notifications';

const TITLE = 'Vatra';
const BODY = 'Ai o cerere de ajutor';

let allowed = false;

/** O singură dată, la pornire: notificările locale se arată și cu aplicația în prim-plan. */
export function setupAlerts(): void {
  Notifications.setNotificationHandler({
    handleNotification: async () => ({
      shouldShowBanner: true,
      shouldShowList: true,
      shouldPlaySound: true,
      shouldSetBadge: false,
    }),
  });
}

/** Cere permisiunea pentru notificări (o dată); fără ea rămân vibrația și lista. */
export async function ensureNotificationPermission(): Promise<boolean> {
  try {
    const current = await Notifications.getPermissionsAsync();
    if (current.granted) {
      allowed = true;
      return true;
    }
    if (!current.canAskAgain) {
      allowed = false;
      return false;
    }
    const asked = await Notifications.requestPermissionsAsync({
      ios: { allowAlert: true, allowSound: true, allowBadge: false },
    });
    allowed = asked.granted;
  } catch {
    allowed = false;
  }
  return allowed;
}

/** Vibrația și, dacă e permisă, notificarea locală. Erorile nu opresc lista. */
export async function announceNewRequest(): Promise<void> {
  await Haptics.notificationAsync(Haptics.NotificationFeedbackType.Warning).catch(() => undefined);
  if (!allowed) return;
  await Notifications.scheduleNotificationAsync({
    content: { title: TITLE, body: BODY, sound: true },
    trigger: null,
  }).catch(() => undefined);
}
