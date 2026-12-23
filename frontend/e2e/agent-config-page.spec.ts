import { expect, test, type Route } from '@playwright/test'

const huge = '123456789012345678901234567890'

const status = {
  code: 0,
  message: 'ok',
  data: {
    discoveryUrl: 'https://shop.example.com/.well-known/acp.json',
    publicBaseUrl: 'https://shop.example.com',
    releaseStage: 1,
    merchantId: 'acp-platform',
    merchantKeyConfigured: true,
    deepseek: { configured: true, provider: 'deepseek', model: 'deepseek-chat', baseUrlConfigured: true, timeoutMs: 7000 },
    sandboxFaultInjectionEnabled: false,
    allChecksPassed: false,
    checks: [
      { code: 'MERCHANT_KEY', ok: true, message: '商户密钥已配置（值不显示）' },
      { code: 'PLATFORM_BASE_URL', ok: false, message: 'PLATFORM_BASE_URL ends with \'/\' (remove it)' },
      { code: 'FEED_ENDPOINT', ok: true, message: 'Feed 地址位于公网入口之下' },
    ],
    discovery: {
      protocol: { name: 'acp', supported_versions: ['2026-11-19'] },
      endpoints: { product_feed: 'https://shop.example.com/api/agent/feed', carts: '', checkout_sessions: '' },
    },
    lastProbe: { success: true, httpStatus: 200, checkedAt: '2026-12-21T09:30:00Z', message: '本机发现接口鉴权通过，返回的文档与上方一致' },
  },
}

test('后台 Agent+ 接入页读服务端状态与 Feed 预览，不直连发现文档也不带商户密钥', async ({ page }) => {
  const seen: { url: string; authorization?: string }[] = []
  page.on('request', (request) => {
    seen.push({ url: request.url(), authorization: request.headers()['authorization'] })
  })
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  await page.route('**/api/admin/agent/status', async (route: Route) => {
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(status) })
  })
  await page.route('**/api/products/agent-feed*', async (route: Route) => {
    const body = JSON.stringify({
      products: [{ id: '8', sku: 'CUP', name: '刻字杯', price: 3990, stock: 'HUGE', category: '日用',
        description: 'x', images: [], attributes: {}, created_at: '2026-12-02T00:30:00Z', updated_at: '2026-12-19T02:00:00Z' }],
      total: 1, page: 1, size: 3,
    }).replace('"stock":"HUGE"', `"stock":${huge}`)
    await route.fulfill({ status: 200, contentType: 'application/json', body })
  })

  await page.goto('/admin/agent-config')
  await expect(page.getByText('Agent+ 接入配置')).toBeVisible()
  await expect(page.getByText('https://shop.example.com/.well-known/acp.json').first()).toBeVisible()
  await expect(page.getByText('已读取')).toBeVisible()
  await expect(page.getByText('阶段 1')).toBeVisible()
  await expect(page.getByText('已配置').first()).toBeVisible()
  await expect(page.getByText('DeepSeek 模型')).toBeVisible()
  await expect(page.getByText(/deepseek \/ deepseek-chat/)).toBeVisible()
  await expect(page.getByText('7000 ms')).toBeVisible()
  await expect(page.getByText('有未通过项')).toBeVisible()
  await expect(page.getByText("PLATFORM_BASE_URL ends with '/' (remove it)")).toBeVisible()
  await expect(page.getByText('本机网关自检')).toBeVisible()
  await expect(page.getByText('本机发现接口鉴权通过，返回的文档与上方一致')).toBeVisible()
  await expect(page.getByText(/HTTP 200/)).toBeVisible()
  await expect(page.getByText('刻字杯')).toBeVisible()
  await expect(page.getByText(`"stock": "${huge}"`)).toBeVisible()
  await expect(page.getByText('待 AG-020 状态接口')).toHaveCount(0)

  expect(seen.filter((entry) => entry.url.includes('/.well-known/'))).toEqual([])
  expect(seen.filter((entry) => entry.url.includes('/api/agent/'))).toEqual([])
  // only the seller's own JWT may travel, and only to the admin endpoint
  const authorized = seen.filter((entry) => entry.authorization)
  expect(authorized.every((entry) => entry.url.includes('/api/admin/'))).toBe(true)
  expect(authorized.every((entry) => entry.authorization === 'Bearer seller-token')).toBe(true)
})

test('后台 Agent+ 接入页：状态接口失败时给出错误且不影响其他卡片', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  await page.route('**/api/admin/agent/status', async (route: Route) => {
    await route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: 50000, message: '服务异常' }) })
  })
  await page.route('**/api/products/agent-feed*', async (route: Route) => {
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ products: [], total: 0, page: 1, size: 3 }) })
  })

  await page.goto('/admin/agent-config')
  await expect(page.getByText('Agent+ 状态读取失败')).toBeVisible()
  await expect(page.getByText('状态读取失败，无法显示配置。')).toBeVisible()
  await expect(page.getByText('Feed JSON 预览')).toBeVisible()
})

test('后台 Agent+ 接入页：本机网关自检失败或无响应时如实显示，旧后端没有该字段时不报错', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  const failed = structuredClone(status)
  failed.data.lastProbe = { success: false, httpStatus: null as unknown as number, checkedAt: '2026-12-21T09:30:00Z', message: '本机发现接口自检失败，请确认服务正常运行' }
  await page.route('**/api/products/agent-feed*', async (route: Route) => {
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ products: [], total: 0, page: 1, size: 3 }) })
  })

  await page.route('**/api/admin/agent/status', async (route: Route) => {
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(failed) })
  })
  await page.goto('/admin/agent-config')
  await expect(page.getByText('本机发现接口自检失败，请确认服务正常运行')).toBeVisible()
  await expect(page.getByText('（无响应）')).toBeVisible()

  const legacy = structuredClone(status) as { data: Record<string, unknown> }
  delete legacy.data.lastProbe
  await page.unroute('**/api/admin/agent/status')
  await page.route('**/api/admin/agent/status', async (route: Route) => {
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(legacy) })
  })
  await page.reload()
  await expect(page.getByText('有未通过项')).toBeVisible()
  await expect(page.getByText('本机网关自检')).toHaveCount(0)
})
