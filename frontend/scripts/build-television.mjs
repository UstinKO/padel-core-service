import { readFile, mkdir, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';
import { transformAsync } from '@babel/core';
import presetEnv from '@babel/preset-env';
import { parse } from 'acorn';
import { build } from 'vite';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const result = await build({
  configFile: false,
  logLevel: 'error',
  build: {
    write: false,
    minify: false,
    target: 'es2015',
    lib: {
      entry: resolve(root, 'frontend/television/entry.js'),
      name: 'PadelTelevision',
      formats: ['iife'],
    },
  },
});
const output = (Array.isArray(result) ? result : [result]).flatMap((item) => item.output);
const source = output.find((item) => item.type === 'chunk');
if (!source) throw new Error('Не сформирована сборка TV');
const compiled = await transformAsync(source.code, {
  babelrc: false,
  configFile: false,
  comments: false,
  presets: [
    [
      presetEnv,
      {
        targets: { chrome: '49' },
        forceAllTransforms: true,
        modules: false,
        bugfixes: true,
      },
    ],
  ],
});
parse(compiled.code, { ecmaVersion: 5 });
const directory = resolve(root, 'target/generated-resources/frontend/static/js');
await mkdir(directory, { recursive: true });
const licenses = await Promise.all(
  ['core-js/LICENSE', '@babel/core/LICENSE'].map((name) =>
    readFile(resolve(root, 'frontend/node_modules', name), 'utf8'),
  ),
);
await writeFile(
  resolve(directory, 'television-tv.js'),
  '/*!\n' + licenses.join('\n') + '\n*/\n' + compiled.code + '\n',
);
const css = await readFile(
  resolve(root, 'padel-web/src/main/resources/static/css/television.css'),
  'utf8',
);
if (css.includes('var(--tv-')) {
  throw new Error('Оформление TV должно работать без CSS-переменных');
}
