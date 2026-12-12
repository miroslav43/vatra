// Adresa serverului: EXPO_PUBLIC_API_URL, fără /v1 (aplicația îl adaugă o singură dată, ca pe Android).
// Expo înlocuiește `process.env.EXPO_PUBLIC_API_URL` la construirea pachetului, deci se scrie exact așa.

const DEFAULT_API_URL = 'https://cluj.solemtrix.ro';

function hostFrom(raw: string | undefined): string {
  const value = (raw ?? '').trim().replace(/\/+$/, '');
  if (!value) return DEFAULT_API_URL;
  if (!/^https?:\/\//.test(value)) {
    throw new Error('EXPO_PUBLIC_API_URL trebuie să înceapă cu http:// sau https://.');
  }
  if (/\/v1$/.test(value)) {
    throw new Error('EXPO_PUBLIC_API_URL se scrie fără /v1: aplicația îl adaugă singură.');
  }
  return value;
}

export const API_BASE = `${hostFrom(process.env.EXPO_PUBLIC_API_URL)}/v1`;
