import { expect, test } from '@playwright/test'

test('Agent+ configuration uses seller status auth and previews the feed without credentials', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-session-token'))

  let statusAuthorization: string | undefined
  let feedAuthorization: string | undefined
  let anonymousDiscoveryRequests = 0

  await page.route('**/api/admin/agent/status', async (route) => {
    statusAuthorization = route.request().headers().authorization
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: 0,
        message: 'ok',
        data: {
          publicBaseUrl: 'https://shop.example.test',
          releaseStage: 1,
          merchantKeyConfigured: true,
          lastProbe: { status: 'SUCCESS', checkedAt: '2026-12-20T12:00:00Z' },
          discovery: {
            name: 'OxStore Agent+',
            endpoints: { product_feed: 'https://shop.example.test/api/products/agent-feed' },
            merchantApiKey: 'must-not-be-rendered',
          },
          selfCheck: { status: 'HEALTHY' },
        },
      }),
    })
  })
  await page.route('**/api/products/agent-feed', async (route) => {
    feedAuthorization = route.request().headers().authorization
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ items: [{ id: 'product-1', sku: 'SKU-1' }], total: 1 }),
    })
  })
  await page.route('**/.well-known/acp.json', async (route) => {
    anonymousDiscoveryRequests += 1
    await route.fulfill({ status: 401, body: 'Unauthorized' })
  })

  await page.goto('/admin/agent-config')

  await expect(page.getByText('https://shop.example.test/.well-known/acp.json')).toBeVisible()
  await expect(page.getByText('已配置（密钥隐藏）')).toBeVisible()
  await expect(page.getByText('"SKU-1"')).toBeVisible()
  await expect(page.getByText('must-not-be-rendered')).toHaveCount(0)
  expect(statusAuthorization).toBe('Bearer seller-session-token')
  expect(feedAuthorization).toBeUndefined()
  expect(anonymousDiscoveryRequests).toBe(0)
})
