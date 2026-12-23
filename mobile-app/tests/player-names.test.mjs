import test from 'node:test';
import assert from 'node:assert/strict';
import { latinName, loadNamePolicy } from '../src/playerNames.ts';
import { PlayerRequestError } from '../src/auth.ts';
for (const name of ['José', 'Peña', 'Jose\u0301', 'Jean-Luc', 'O’Neill', "D'Angelo", 'J. R.', 'Đorđe', 'Łukasz']) {
  test(`accepts Latin spelling: ${name}`, () => assert.equal(latinName(name), true));
}
for (const name of ['Иван', 'Ivаn', 'Pаul', '张伟', 'Αλέξης', 'Test2', '🙂', '\u0301Jose', '---', 'Jose\u200d']) {
  test(`rejects unsupported spelling: ${name}`, () => assert.equal(latinName(name), false));
}
test('policy is optional for an old server and transient network failure', async () => {
  assert.equal(await loadNamePolicy(async () => new Response('', { status: 404 })), false);
  assert.equal(await loadNamePolicy(async () => { throw new Error('offline'); }), false);
  assert.equal(await loadNamePolicy(async () => Response.json({ latinNamesEnabled: true })), true);
});
test('typed name errors retain server fields and do not discard form data', () => {
  const error = new PlayerRequestError({ detail: 'Use Latin letters', fieldErrors: [{ field: 'apellido', code: 'NAME_LATIN', message: 'Latin surname' }] });
  assert.equal(error.detail, 'Use Latin letters');
  assert.equal(error.fieldErrors[0].field, 'apellido');
});
