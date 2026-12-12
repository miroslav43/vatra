// Cererea HTTP comună (portată din backend/app/web/api.js): timeout, Bearer, mesaje în română.
// Nimic de aici nu ajunge în log: nici tokenul, nici codul, nici corpul răspunsului.

import { API_BASE } from '../config';

const REQUEST_TIMEOUT_MS = 10000;
export const NETWORK_MESSAGE = 'Nu am putut ajunge la server. Verifică internetul; încerc din nou.';
export const BAD_RESPONSE = 'Serverul a răspuns neașteptat. Încearcă din nou peste câteva secunde.';

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

/** Statusul HTTP al unei erori (0 = rețea sau răspuns stricat); altfel null. */
export function statusOf(error: unknown): number | null {
  return error instanceof ApiError ? error.status : null;
}

export function messageOf(error: unknown): string {
  return error instanceof ApiError ? error.message : BAD_RESPONSE;
}

type Method = 'GET' | 'POST' | 'PUT';

async function readJson(response: Response): Promise<unknown> {
  try {
    return await response.json();
  } catch {
    return null;
  }
}

/** `detail` text de la server (FastAPI); la 422 detaliile pot fi o listă, deci nu le folosim. */
function detailOf(data: unknown): string | null {
  if (data && typeof data === 'object') {
    const detail = (data as { detail?: unknown }).detail;
    if (typeof detail === 'string' && detail.length > 0) return detail;
  }
  return null;
}

/** POST și PUT trimit `{}` dacă nu au corp, ca aplicația Android și pagina web. */
export async function send(method: Method, path: string, token?: string | null, body?: unknown): Promise<unknown> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  const headers: Record<string, string> = { Accept: 'application/json', 'Cache-Control': 'no-store' };
  if (token) headers.Authorization = `Bearer ${token}`;
  const hasBody = method === 'POST' || method === 'PUT';
  if (hasBody) headers['Content-Type'] = 'application/json';
  try {
    const response = await fetch(API_BASE + path, {
      method,
      headers,
      body: hasBody ? JSON.stringify(body ?? {}) : undefined,
      signal: controller.signal,
      credentials: 'omit',
    });
    const data = await readJson(response);
    if (!response.ok) throw new ApiError(response.status, detailOf(data) ?? BAD_RESPONSE);
    return data;
  } catch (error) {
    if (error instanceof ApiError) throw error;
    throw new ApiError(0, NETWORK_MESSAGE);
  } finally {
    clearTimeout(timer);
  }
}

/** Verifică forma răspunsului; una neașteptată devine o eroare cu mesaj pe înțeles. */
export function parsed<T>(parse: (raw: unknown) => T, data: unknown): T {
  try {
    return parse(data);
  } catch {
    throw new ApiError(0, BAD_RESPONSE);
  }
}
