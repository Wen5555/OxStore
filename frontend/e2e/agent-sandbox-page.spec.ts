import { expect, test, type Route } from '@playwright/test'

const ok = (data: unknown) => JSON.stringify({ code: 0, message: 'ok', data })

const status = (enabled = true) => ok({
  discoveryUrl: 'https://shop.example.com/.well-known/acp.json',
  publicBaseUrl: 'https://shop.example.com', releaseStage: 4, merchantId: 'acp-platform',
  merchantKeyConfigured: true, allChecksPassed: true, checks: [], discovery: {},
  deepseek: { configured: true, provider: 'deepseek', model: 'deepseek-chat', baseUrlConfigured: true, timeoutMs: 7000 },
  sandboxFaultInjectionEnabled: enabled,
})

const audit = (overrides: Record<string, unknown> = {}) => ({
  id: 9, source: 'SANDBOX', merchantId: null, sessionId: 'sandbox-1', traceId: 'trace-sb',
  provider: 'deepseek', model: 'deepseek-chat', modelCalled: true, latencyMs: 123,
  promptTokens: 120, completionTokens: 30, upstreamRequestId: 'req-sandbox-ok',
  fallbackUsed: false, fallbackReason: null, guardBlocked: false, guardReason: null,
  faultInjected: null, createdAt: '2026-12-23T12:00:00Z', ...overrides,
})

test('沙箱页展示模型状态、提交正常问询并显示调用/降级/拦截/耗时标志', async ({ page }) => {
  const bodies: Record<string, unknown>[] = []
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  await page.route('**/api/admin/agent/status', (route: Route) => route.fulfill({ status: 200, contentType: 'application/json', body: status(true) }))
  await page.route('**/api/admin/agent/sandbox/chat', async (route: Route) => {
    const body = route.request().postDataJSON() as Record<string, unknown>
    bodies.push(body)
    await route.fulfill({
      status: 200, contentType: 'application/json',
      body: ok({ answer: 'AG048标准保温杯售价12.50元，当前库存10件。', products: ['10'], audit: audit() }),
    })
  })

  await page.goto('/admin/agent-sandbox')
  await expect(page.getByRole('heading', { name: 'Agent 对话沙箱' })).toBeVisible()
  await expect(page.getByText('deepseek-chat').first()).toBeVisible()
  await expect(page.getByText('已配置', { exact: true })).toBeVisible()
  await expect(page.getByText('故障注入已开启')).toBeVisible()
  await expect(page.getByText('7000 ms')).toBeVisible()

  await page.getByLabel('沙箱问题').fill('AG048标准保温杯价格和库存是多少？')
  await page.getByLabel('沙箱商品ID（可选）').fill('10')
  await page.getByRole('button', { name: '发送问询' }).click()
  await expect(page.getByText('AG048标准保温杯售价12.50元，当前库存10件。')).toBeVisible()
  await expect(page.getByText('已调用模型')).toBeVisible()
  await expect(page.getByText('未降级')).toBeVisible()
  await expect(page.getByText('未拦截')).toBeVisible()
  await expect(page.getByText('123 ms')).toBeVisible()
  await expect(page.getByText('req-sandbox-ok')).toBeVisible()
  expect(bodies[0]).toMatchObject({
    question: 'AG048标准保温杯价格和库存是多少？',
    context: { product_id: '10' },
  })
  expect(String(bodies[0].session_id)).toMatch(/^sandbox-/)
  expect(bodies[0]).not.toHaveProperty('fault')
})

test('沙箱可注入故障并清晰显示未调用模型、已降级和故障原因', async ({ page }) => {
  const bodies: Record<string, unknown>[] = []
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  await page.route('**/api/admin/agent/status', (route: Route) => route.fulfill({ status: 200, contentType: 'application/json', body: status(true) }))
  await page.route('**/api/admin/agent/sandbox/chat', async (route: Route) => {
    bodies.push(route.request().postDataJSON() as Record<string, unknown>)
    await route.fulfill({
      status: 200, contentType: 'application/json',
      body: ok({
        answer: 'AG048标准保温杯售价12.50元，当前库存10件。现有资料未提供的细节不会编造。',
        products: ['10'],
        audit: audit({ provider: null, modelCalled: false, latencyMs: 45, promptTokens: null, completionTokens: null,
          upstreamRequestId: null, fallbackUsed: true, fallbackReason: 'TIMEOUT', faultInjected: 'TIMEOUT' }),
      }),
    })
  })

  await page.goto('/admin/agent-sandbox')
  await page.getByLabel('沙箱问题').fill('AG048标准保温杯价格和库存是多少？')
  await page.getByLabel('故障注入').selectOption('TIMEOUT')
  await page.getByRole('button', { name: '发送问询' }).click()
  expect(bodies[0].fault).toBe('TIMEOUT')
  await expect(page.getByText('未调用模型')).toBeVisible()
  await expect(page.getByText('已降级')).toBeVisible()
  await expect(page.getByText('TIMEOUT').last()).toBeVisible()
  await expect(page.getByText('45 ms')).toBeVisible()
  await expect(page.getByText('未拦截')).toBeVisible()
})

test('模型状态关闭故障开关时页面禁用故障选择并说明仅测试环境可开启', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  await page.route('**/api/admin/agent/status', (route: Route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: status(false) }))
  await page.goto('/admin/agent-sandbox')
  await expect(page.getByText('故障注入未开启（仅测试环境可开启）')).toBeVisible()
  await expect(page.getByLabel('故障注入')).toBeDisabled()
})
