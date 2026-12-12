// Numerele de telefon ale celor din familie: DOAR pe acest telefon (Keychain), niciodată la server.
// Cheia e id-ul membrului; validarea e aceeași ca în android/.../core/Session.kt (setPhone).

import * as SecureStore from 'expo-secure-store';

const PHONES_KEY = 'vatra.phones';
const OPTIONS: SecureStore.SecureStoreOptions = {
  keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY,
};
const PHONE_ALLOWED = /^\+?[0-9 ()-]{3,24}$/;
const PHONE_MIN_DIGITS = 3;
const PHONE_MAX_DIGITS = 15;

export type Phones = Readonly<Record<string, string>>;

/** Numărul curățat de spații la capete, sau null dacă nu arată a număr de telefon. */
export function validPhone(value: string): string | null {
  const trimmed = value.trim();
  const digits = trimmed.replace(/\D/g, '').length;
  return PHONE_ALLOWED.test(trimmed) && digits >= PHONE_MIN_DIGITS && digits <= PHONE_MAX_DIGITS ? trimmed : null;
}

/** Adresa `tel:` doar cu cifre și „+”. */
export function telUrl(phone: string): string {
  return `tel:${phone.replace(/[^0-9+]/g, '')}`;
}

export async function loadPhones(): Promise<Phones> {
  try {
    const raw: unknown = JSON.parse((await SecureStore.getItemAsync(PHONES_KEY, OPTIONS)) ?? '{}');
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return {};
    const phones: Record<string, string> = {};
    for (const [memberId, phone] of Object.entries(raw)) {
      if (typeof phone === 'string' && validPhone(phone)) phones[memberId] = phone;
    }
    return phones;
  } catch {
    return {};
  }
}

export async function phoneFor(memberId: string | null): Promise<string | null> {
  if (!memberId) return null;
  return (await loadPhones())[memberId] ?? null;
}

/** Înlocuiește toate numerele salvate (un număr gol înseamnă „fără număr”). */
export async function savePhones(phones: Phones): Promise<void> {
  await SecureStore.setItemAsync(PHONES_KEY, JSON.stringify(phones), OPTIONS);
}

export async function clearPhones(): Promise<void> {
  await SecureStore.deleteItemAsync(PHONES_KEY, OPTIONS);
}
