import { expect, test, type Route } from '@playwright/test'

const ok = (data: unknown) => JSON.stringify({ code: 0, message: 'ok', data })
const row = (overrides: Record<string, unknown> = {}) => ({
  id: 2, source: 'SANDBOX', merchantId: null, sessionId: 's-sandbox', traceId: 'trace-2',
  provider: null, model: 'deepseek-chat', modelCalled: false, latencyMs: 45,
  promptTokens: null, completionTokens: null, upstreamRequestId: null,
  fallbackUsed: true, fallbackReason: 'TIMEOUT', guardBlocked: false, guardReason: null,
  faultInjected: 'TIMEOUT', createdAt: '2026-12-23T12:00:00Z',
  // Deliberately impossible extra fields: the page must render only the sanitized whitelist.
  question: 'SECRET-PROMPT-SHOULD-NOT-RENDER', answer: 'SECRET-ANSWER-SHOULD-NOT-RENDER',
  ...overrides,
})

test('调用日志页只读展示脱敏字段、筛选并分页到服务端下一页', async ({ page }) => {
  const urls: string[] = []
  const auths: string[] = []
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  await page.route('**/api/admin/agent/audit-logs**', async (route: Route) => {
    const request = route.request()
    urls.push(request.url())
    auths.push(request.headers()['authorization'] ?? '')
    const pageNo = Number(new URL(request.url()).searchParams.get('page') ?? '1')
    await route.fulfill({
      status: 200, contentType: 'application/json',
      body: ok({
        items: [
          row(),
          row({ id: 1, source: 'PLATFORM', merchantId: 'acp-platform', sessionId: 's-platform', traceId: 'trace-1',
            provider: 'deepseek', modelCalled: true, latencyMs: 123, promptTokens: 321, completionTokens: 88,
            upstreamRequestId: 'req-normal-001', fallbackUsed: false, fallbackReason: null,
            guardBlocked: true, guardReason: 'WRITE_ACTION', faultInjected: null }),
        ],
        page: pageNo, size: 10, total: 25, pages: 3,
      }),
    })
  })

  await page.goto('/admin/agent-audit')
  await expect(page.getByRole('heading', { name: 'Agent 调用日志' })).toBeVisible()
  await expect(page.getByText('s-sandbox')).toBeVisible()
  await expect(page.getByRole('table').getByText('已降级')).toBeVisible()
  await expect(page.getByRole('table').getByText('未拦截')).toBeVisible()
  await expect(page.getByText('45 ms')).toBeVisible()
  await expect(page.getByText('req-normal-001')).toBeVisible()
  await expect(page.getByText('SECRET-PROMPT-SHOULD-NOT-RENDER')).toHaveCount(0)
  await expect(page.getByText('SECRET-ANSWER-SHOULD-NOT-RENDER')).toHaveCount(0)
  await expect(page.getByText('共 25 条')).toBeVisible()

  await page.getByLabel('来源筛选').selectOption('SANDBOX')
  await page.getByLabel('降级筛选').selectOption('true')
  await page.getByLabel('拦截筛选').selectOption('false')
  await page.getByLabel('会话ID筛选').fill('s-sandbox')
  await page.getByRole('button', { name: '查询' }).click()
  await expect.poll(() => urls.at(-1) ?? '').toContain('source=SANDBOX')
  expect(urls.at(-1)).toContain('fallbackUsed=true')
  expect(urls.at(-1)).toContain('guardBlocked=false')
  expect(urls.at(-1)).toContain('sessionId=s-sandbox')
  expect(urls.at(-1)).toContain('page=1')

  await page.getByRole('button', { name: '下一页' }).click()
  await expect.poll(() => urls.at(-1) ?? '').toContain('page=2')
  expect(auths.every((value) => value === 'Bearer seller-token')).toBe(true)
})

test('调用日志页在接口异常时给出明确错误，不展示伪造数据', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  await page.route('**/api/admin/agent/audit-logs**', (route: Route) =>
    route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: 50000, message: '服务异常' }) }))
  await page.goto('/admin/agent-audit')
  await expect(page.getByText('调用日志读取失败')).toBeVisible()
  await expect(page.getByText('暂无调用日志')).toBeVisible()
})
