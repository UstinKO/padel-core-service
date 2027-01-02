import { readFileSync } from 'node:fs';
import { afterEach, expect, it, vi } from 'vitest';

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('uses the rendered policy without requests and preserves form state', async () => {
  document.documentElement.lang = 'ru';
  document.body.innerHTML = `<form><div class="form-group"><div class="auth-entry-inset"><input id="nombre" value="Иван" data-player-name="nombre"><label for="nombre">Имя</label></div></div>
    <input id="old-name" value="Иван" data-player-name="nombre" data-player-name-original="Иван">
    <input id="server-error" value="Test" data-player-name="nombre" aria-invalid="true"></form>`;
  const fetchMock = vi.fn();
  vi.stubGlobal('fetch', fetchMock);
  const script = document.createElement('script');
  script.dataset.latinNamesEnabled = 'true';
  vi.spyOn(document, 'currentScript', 'get').mockReturnValue(script);
  const source = readFileSync(
    '../padel-web/src/main/resources/static/js/player-name-policy.js',
    'utf8',
  );
  window.eval(source);
  const input = document.getElementById('nombre') as HTMLInputElement;
  const old = document.getElementById('old-name') as HTMLInputElement;
  document.querySelector('form')?.addEventListener('input', (event) => {
    // Существующая форма очищает прежнюю ошибку в своём обработчике.
    (event.target as HTMLInputElement).setAttribute('aria-invalid', 'false');
  });
  await vi.waitFor(() => expect(input.validity.customError).toBe(true));
  expect(fetchMock).not.toHaveBeenCalled();
  expect(input.nextElementSibling?.tagName).toBe('LABEL');
  expect(input.parentElement?.querySelector('small')).toBeNull();
  expect(input.value).toBe('Иван');
  expect(old.validity.customError).toBe(false);
  expect(document.getElementById('server-error')?.getAttribute('aria-invalid')).toBe('true');
  old.value = 'Пётр';
  old.dispatchEvent(new Event('input', { bubbles: true }));
  expect(old.validity.customError).toBe(true);
  expect(old.getAttribute('aria-invalid')).toBe('true');
  input.value = 'Jose\u0301';
  input.dispatchEvent(new Event('input', { bubbles: true }));
  expect(input.validity.customError).toBe(false);
  expect(input.value).toBe('Jose\u0301');
});
