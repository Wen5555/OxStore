import { defineConfig, devices } from '@playwright/test'

/**
 * AG-033 真实后端联调配置：不启动 Mock webServer，直接连由外部启动的
 * Vite（默认 4174，代理到真实后端）与后端（默认 8081）。
 */
export default defineConfig({
  testDir: './e2e',
  testMatch: /agent-033-(real-api|token-expiry)\.spec\.ts/,
  timeout: 180_000,
  fullyParallel: false,
  workers: 1,
  outputDir: 'test-results/agent-033',
  reporter: [['list']],
  use: {
    baseURL: process.env.OXSTORE_FULLSTACK_BASE_URL || 'http://127.0.0.1:4174',
    channel: 'chrome',
    trace: 'retain-on-failure',
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
    },
  ],
})
