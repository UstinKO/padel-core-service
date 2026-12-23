import { useQuery } from '@tanstack/react-query';
import { apiFetch } from './client';

export function latinName(value: string): boolean {
  if (!value.trim()) return true;
  let letter = false;
  let base = false;
  for (const char of value.normalize('NFC')) {
    if (/\p{L}/u.test(char) && /\p{Script=Latin}/u.test(char)) {
      letter = true;
      base = true;
    } else if (base && /\p{Mn}/u.test(char) && /\p{Script=Inherited}/u.test(char)) {
      continue;
    } else if (" .'’-".includes(char)) {
      base = false;
    } else return false;
  }
  return letter;
}

export function usePlayerNames() {
  const policy = useQuery({
    queryKey: ['player-name-policy'],
    queryFn: () => apiFetch<{ latinNamesEnabled: boolean }>('/api/public/player-name-policy'),
    retry: false,
    staleTime: 60_000,
  });
  return policy.data?.latinNamesEnabled === true;
}
export function nameChanged(saved: string | undefined, value: string) {
  return saved === undefined || saved.normalize('NFC').trim() !== value.normalize('NFC').trim();
}
