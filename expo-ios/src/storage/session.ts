// Sesiunea telefonului, în expo-secure-store (Keychain), nu în AsyncStorage: tokenul dispozitivului,
// cine sunt, cine mă sprijină și pe cine sprijin. `WHEN_UNLOCKED_THIS_DEVICE_ONLY`: nu pleacă în backup și nici pe alt telefon.

import * as SecureStore from 'expo-secure-store';

import type { FamilyLinks, Person } from '../api/model';
import { clearAnnounced } from './announced';
import { clearPhones } from './phones';
import { clearHelpQueue } from './queueStore';

const TOKEN_KEY = 'vatra.token';
const PROFILE_KEY = 'vatra.profile';

export const STORE_OPTIONS: SecureStore.SecureStoreOptions = {
  keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY,
};

export interface Session {
  readonly token: string;
  readonly memberId: string;
  readonly name: string;
  readonly family: string;
  readonly role: string;
  readonly helpers: readonly Person[];
  readonly supported: readonly Person[];
}

type Profile = Omit<Session, 'token'>;

function isPerson(value: unknown): value is Person {
  const raw = value as Person | null;
  return !!raw && typeof raw.id === 'string' && typeof raw.name === 'string';
}

function toProfile(value: unknown): Profile | null {
  const raw = value as Partial<Profile> | null;
  if (!raw || typeof raw.memberId !== 'string' || typeof raw.name !== 'string') return null;
  return {
    memberId: raw.memberId,
    name: raw.name,
    family: typeof raw.family === 'string' ? raw.family : '',
    role: typeof raw.role === 'string' ? raw.role : '',
    helpers: Array.isArray(raw.helpers) ? raw.helpers.filter(isPerson) : [],
    supported: Array.isArray(raw.supported) ? raw.supported.filter(isPerson) : [],
  };
}

/** Sesiunea salvată, sau null dacă lipsește ori e stricată (atunci se cere din nou codul). */
export async function loadSession(): Promise<Session | null> {
  try {
    const token = await SecureStore.getItemAsync(TOKEN_KEY, STORE_OPTIONS);
    const profile = toProfile(JSON.parse((await SecureStore.getItemAsync(PROFILE_KEY, STORE_OPTIONS)) ?? 'null'));
    if (!token || !profile) return null;
    return Object.freeze({ token, ...profile });
  } catch {
    return null;
  }
}

export async function saveSession(session: Session): Promise<void> {
  const { token, ...profile } = session;
  await SecureStore.setItemAsync(PROFILE_KEY, JSON.stringify(profile), STORE_OPTIONS);
  await SecureStore.setItemAsync(TOKEN_KEY, token, STORE_OPTIONS);
}

/** Legăturile mele, așa cum le-a întors `GET /me/family` (alt om sau alt telefon le-a putut schimba). */
export async function saveLinks(session: Session, links: FamilyLinks): Promise<Session> {
  const next = Object.freeze({ ...session, helpers: links.helpers, supported: links.supported });
  await saveSession(next);
  return next;
}

/** „Ieși” sau tokenul respins: tot ce ține de sesiune se șterge, numerele și coada de cereri incluse. */
export async function clearAll(): Promise<void> {
  await Promise.allSettled([
    SecureStore.deleteItemAsync(TOKEN_KEY, STORE_OPTIONS),
    SecureStore.deleteItemAsync(PROFILE_KEY, STORE_OPTIONS),
    clearPhones(),
    clearAnnounced(),
    clearHelpQueue(),
  ]);
}
