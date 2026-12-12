// Cererile deja anunțate (notificare + vibrație), ca fiecare să sune o singură dată, și după repornire.
// Doar id-uri de incident, fără nume sau situație, deci pot sta în AsyncStorage.

import AsyncStorage from '@react-native-async-storage/async-storage';

const ANNOUNCED_KEY = 'vatra.announced';
const MAX_IDS = 100; // inbox-ul are cel mult 50 de cereri

export async function loadAnnounced(): Promise<Set<string>> {
  try {
    const raw: unknown = JSON.parse((await AsyncStorage.getItem(ANNOUNCED_KEY)) ?? '[]');
    return new Set(Array.isArray(raw) ? raw.filter((id): id is string => typeof id === 'string') : []);
  } catch {
    return new Set();
  }
}

export async function saveAnnounced(ids: Iterable<string>): Promise<void> {
  try {
    await AsyncStorage.setItem(ANNOUNCED_KEY, JSON.stringify([...ids].slice(-MAX_IDS)));
  } catch {
    // Fără scriere: în cel mai rău caz, o cerere se mai anunță o dată după repornire.
  }
}

export async function clearAnnounced(): Promise<void> {
  await AsyncStorage.removeItem(ANNOUNCED_KEY);
}
