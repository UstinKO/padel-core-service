import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './e2e',
  testMatch: 'pairTermsDialog.spec.ts',
  workers: 2,
  reporter: 'list',
  use: { browserName: 'webkit' },
});
