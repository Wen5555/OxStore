import { defineConfig, devices } from '@playwright/test'

export default defineConfig({
  testDir: './e2e',
  testMatch: /challenge-c-fullstack\.spec\.ts/,
  fullyParallel: false,
  workers: 1,
  outputDir: 'test-results-challenge-c-fullstack',
  reporter: [['list'], ['html', { open: 'never', outputFolder: 'playwright-challenge-c-fullstack-report' }]],
  use: {
    baseURL: process.env.OXSTORE_C_FULLSTACK_BASE_URL || 'http://127.0.0.1:4175',
    channel: 'chrome',
    trace: 'retain-on-failure',
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
    },
  ],
  webServer: {
    command: 'npm run dev -- --host 127.0.0.1 --port 4175 --strictPort',
    url: 'http://127.0.0.1:4175',
    reuseExistingServer: false,
    timeout: 60_000,
  },
})
