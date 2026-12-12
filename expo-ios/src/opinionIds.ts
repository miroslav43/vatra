// `request_id`-ul cererii „Cere părerea” pentru un mesaj verificat (ca ShareRequestIds.kt pe Android):
// pe server pleacă doar un id aleator, din care nu se poate ghici mesajul. Același mesaj, de la același om,
// cerut din nou în 10 minute, primește același id, deci un singur incident. Legătura mesaj → id stă doar în
// memorie, ca hash SHA-256, niciodată pe disc sau pe server.

import { CryptoDigestAlgorithm, digestStringAsync, randomUUID } from 'expo-crypto';

const WINDOW_MS = 10 * 60 * 1000;
const MAX_ENTRIES = 32;

const entries = new Map<string, { requestId: string; createdAt: number }>();

export async function opinionRequestId(memberId: string, text: string, now = Date.now()): Promise<string> {
  const normalized = text.trim().replace(/\s+/g, ' ');
  const key = await digestStringAsync(CryptoDigestAlgorithm.SHA256, `${memberId}\u0000${normalized}`);
  const known = entries.get(key);
  if (known && now - known.createdAt < WINDOW_MS) return known.requestId;
  const fresh = { requestId: `req_${randomUUID().replace(/-/g, '')}`, createdAt: now };
  entries.delete(key);
  entries.set(key, fresh);
  for (const [entryKey, entry] of entries) {
    if (now - entry.createdAt >= WINDOW_MS || entries.size > MAX_ENTRIES) entries.delete(entryKey);
  }
  return fresh.requestId;
}
