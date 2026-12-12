// Coada locală a cererilor de ajutor, în AsyncStorage: doar id-ul cererii, tipul, situația din catalog și
// starea. Fără nume, numere sau text de mesaj. O cerere scrisă aici supraviețuiește închiderii aplicației.

import AsyncStorage from '@react-native-async-storage/async-storage';

const QUEUE_KEY = 'vatra.helpQueue';
const KEEP_DONE_MS = 24 * 60 * 60 * 1000;
const MAX_ITEMS = 20;

export type QueueStatus = 'PENDING' | 'SENT' | 'FAILED';

export interface QueuedHelp {
  readonly requestId: string;
  readonly kind: 'HELP_NOW' | 'HELP_REQUEST';
  readonly situation: string | null;
  readonly status: QueueStatus;
  readonly incidentId: string | null;
  readonly attempts: number;
  readonly failure: string | null;
  readonly createdAt: number;
}

function isQueued(value: unknown): value is QueuedHelp {
  const raw = value as QueuedHelp | null;
  return !!raw && typeof raw.requestId === 'string' && (raw.kind === 'HELP_NOW' || raw.kind === 'HELP_REQUEST')
    && (raw.status === 'PENDING' || raw.status === 'SENT' || raw.status === 'FAILED')
    && typeof raw.createdAt === 'number';
}

export async function loadQueue(): Promise<QueuedHelp[]> {
  try {
    const raw: unknown = JSON.parse((await AsyncStorage.getItem(QUEUE_KEY)) ?? '[]');
    return Array.isArray(raw) ? raw.filter(isQueued) : [];
  } catch {
    return [];
  }
}

/** Păstrează toate cererile în așteptare și, din cele terminate, doar pe cele din ultima zi. */
export async function saveQueue(items: readonly QueuedHelp[], now = Date.now()): Promise<void> {
  const kept = items.filter((item) => item.status === 'PENDING' || now - item.createdAt < KEEP_DONE_MS);
  await AsyncStorage.setItem(QUEUE_KEY, JSON.stringify(kept.slice(-MAX_ITEMS)));
}

export async function clearHelpQueue(): Promise<void> {
  await AsyncStorage.removeItem(QUEUE_KEY);
}
