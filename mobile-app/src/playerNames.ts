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

export const playerNameCopy = {
  ru: 'Введите имя и фамилию латиницей. Диакритика, пробелы, дефисы и апострофы допустимы.',
  es: 'Escribí el nombre y apellido con letras latinas. Se permiten tildes, espacios, guiones y apóstrofos.',
  en: 'Use Latin letters for first and last names. Accents, spaces, hyphens and apostrophes are allowed.'
};
export async function loadNamePolicy(fetcher: typeof fetch = fetch): Promise<boolean> {
  try {
    const response = await fetcher('https://1-padel.com/api/public/player-name-policy', { cache: 'no-store', credentials: 'omit' });
    return response.ok && (await response.json()).latinNamesEnabled === true;
  } catch { return false; }
}
