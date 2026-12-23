import { expect, test } from '@playwright/test'

test('Agent API 添加协议请求头并解析标准错误对象', async ({ page }) => {
  let feedHeaders: Record<string, string> | undefined
  let cartHeaders: Record<string, string> | undefined
  await page.addInitScript(() => {
    localStorage.setItem('customer_token', 'customer-token')
    localStorage.setItem('seller_token', 'seller-token')
  })
  await page.route('**/api/products/agent-feed*', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        products: [{
          id: 'custom-item',
          sku: 'CUSTOM-001',
          name: 'Custom item',
          price: 999,
          stock: 3,
          category: 'Custom',
          description: '需回 Web 端下单',
          images: [],
          attributes: {},
          created_at: '2026-12-20T00:00:00Z',
          updated_at: '2026-12-20T00:00:00Z',
        }],
        total: 1,
        page: 1,
        size: 50,
      }),
    })
  })
  await page.route('**/api/agent/feed*', async (route) => {
    feedHeaders = route.request().headers()
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ products: [], total: 0, page: 1, size: 50 }),
    })
  })
  await page.route('**/carts', async (route) => {
    cartHeaders = route.request().headers()
    await route.fulfill({
      status: 400,
      contentType: 'application/json',
      headers: { 'Idempotent-Replayed': 'true' },
      body: JSON.stringify({
        type: 'invalid_request',
        code: 'INVALID_PARAMS',
        message: '购物车明细无效。',
        param: '$.line_items',
      }),
    })
  })

  await page.goto('/agent')
  await expect(page.getByRole('heading', { name: 'Agent 商品 Feed' })).toBeVisible()
  const customizationTag = page.getByText('需回 Web 端下单')
  await expect(customizationTag).toBeVisible()
  await expect(customizationTag).toHaveCSS('white-space', 'normal')
  await expect(customizationTag).toHaveCSS('max-width', '100%')

  const result = await page.evaluate(async () => {
    const { createAgentApi } = await import('/src/api/agent.ts')
    const api = createAgentApi({ merchantToken: 'test-merchant-token' })
    await api.request({
      url: '/api/agent/feed',
      method: 'GET',
      params: { page: 1, size: 50 },
    })

    try {
      await api.request({
        url: '/carts',
        method: 'POST',
        data: { line_items: [] },
      })
      return null
    } catch (error) {
      const { AgentApiError } = await import('/src/api/agent.ts')
      if (!(error instanceof AgentApiError)) return { name: 'UnexpectedError' }
      return {
        name: error.name,
        type: error.type,
        code: error.code,
        message: error.message,
        param: error.param,
        status: error.status,
        replayed: error.replayed,
      }
    }
  })

  expect(feedHeaders).toMatchObject({
    authorization: 'Bearer test-merchant-token',
    'api-version': '2026-11-19',
  })
  expect(feedHeaders).not.toHaveProperty('idempotency-key')
  expect(cartHeaders).toMatchObject({
    authorization: 'Bearer test-merchant-token',
    'api-version': '2026-11-19',
  })
  expect(cartHeaders?.['idempotency-key']).toMatch(
    /^[\da-f]{8}-[\da-f]{4}-4[\da-f]{3}-[89ab][\da-f]{3}-[\da-f]{12}$/i,
  )
  expect(result).toEqual({
    name: 'AgentApiError',
    type: 'invalid_request',
    code: 'INVALID_PARAMS',
    message: '购物车明细无效。',
    param: '$.line_items',
    status: 400,
    replayed: true,
  })
})
