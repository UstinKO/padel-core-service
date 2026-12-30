import { describe, expect, it } from 'vitest';
import { latinName, nameChanged } from './playerNames';

describe('player names', () => {
  it.each(['José', 'Jose\u0301', 'Peña', 'Jean-Luc', 'O’Neill', "D'Angelo", 'J. R.', 'Łukasz'])(
    'keeps Latin spelling %s',
    (name) => expect(latinName(name)).toBe(true),
  );
  it.each(['Иван', 'Ivаn', '张伟', 'Αλέξης', 'Test2', '🙂', '\u0301Jose', '---', 'Jose\u200d'])(
    'rejects unsupported spelling %s',
    (name) => expect(latinName(name)).toBe(false),
  );
  it('grandfathers only unchanged old names and canonically equivalent input', () => {
    expect(nameChanged('Иван', ' Иван ')).toBe(false);
    expect(nameChanged('Иван', 'Пётр')).toBe(true);
    expect(nameChanged('José', 'Jose\u0301')).toBe(false);
    expect(nameChanged(undefined, 'Иван')).toBe(true);
  });
});
