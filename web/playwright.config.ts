import { defineConfig } from '@playwright/test'

/** Tests the complete Docker stack. Start it first with the demo camera, see README.md. */
export default defineConfig({
  testDir: 'e2e',
  timeout: 120_000,
  expect: { timeout: 30_000 },
  workers: 1,
  reporter: 'list',
  use: {
    baseURL: process.env.STACK_URL ?? 'http://localhost:8090',
    // The bundled Chromium cannot decode H.264, which is what cameras send.
    channel: 'chrome',
    viewport: { width: 1280, height: 800 },
    screenshot: 'only-on-failure',
  },
})
