import { expect, test } from '@playwright/test'

const apiResponse = (data: unknown, message = 'ok') => ({
  status: 200,
  contentType: 'application/json',
  body: JSON.stringify({ code: 0, message, data }),
})

const base64Url = (value: object) =>
  Buffer.from(JSON.stringify(value))
    .toString('base64')
    .replace(/=+$/, '')
    .replace(/\+/g, '-')
    .replace(/\//g, '_')

const jwtWithExpiry = (expSeconds: number) =>
  `${base64Url({ alg: 'HS256', typ: 'JWT' })}.${base64Url({ sub: '13800000000', userId: 17, role: 'CUSTOMER', exp: expSeconds })}.signature`

const agentOrder = () => ({
  orderId: '123',
  orderNo: 'AG-123',
  customerId: '17',
  status: 'PENDING_PAYMENT',
  items: [{
    orderItemId: '9001',
    productId: '42',
    productName: 'Agent 测试商品',
    unitPrice: '12.50',
    quantity: '1',
    lineAmount: '12.50',
    afterSaleId: null,
  }],
  totalAmount: '12.50',
  createdAt: '2026-12-23T10:00:00',
  cancelledBy: null,
  cancelledAt: null,
  cancelReason: null,
  allowedActions: ['PAY', 'CANCEL'],
  contractVersion: 'A',
  deliveryAddress: { recipient: '张三', phone: '13800000000', region: '浙江省', detail: '学正街 18 号' },
  payment: { status: 'UNPAID', method: null, paidAt: null, activeAttempt: null },
  refunds: [],
  hasAfterSale: false,
  logistics: null,
})

const seedExpiredSession = async (page: import('@playwright/test').Page) => {
  const expired = jwtWithExpiry(Math.floor(Date.now() / 1000) - 60)
  await page.addInitScript((token) => {
    localStorage.setItem('customer_token', token)
    localStorage.setItem('customer_username', '13800000000')
    localStorage.setItem('customer_user_id', '17')
  }, expired)
}

test('未登录打开 permalink 订单链接只回登录页，不发订单请求也不展示订单', async ({ page }) => {
  const orderCalls: string[] = []
  page.on('request', (request) => {
    if (request.url().includes('/api/me/orders')) orderCalls.push(request.url())
  })

  await page.goto('/orders/123')

  await expect(page).toHaveURL(/\/login$/)
  await expect(page.getByText('订单详情')).toHaveCount(0)
  await expect(page.getByText('AG-123')).toHaveCount(0)
  expect(orderCalls).toEqual([])
})

test('令牌已过期时清理会话并回登录页，提示重新登录', async ({ page }) => {
  await seedExpiredSession(page)

  await page.goto('/orders/123')

  await expect(page).toHaveURL(/\/login$/)
  await expect(page.getByText('登录状态已失效，请重新登录。')).toBeVisible()
  expect(await page.evaluate(() => localStorage.getItem('customer_token'))).toBeNull()
  expect(await page.evaluate(() => localStorage.getItem('customer_username'))).toBeNull()
  expect(await page.evaluate(() => localStorage.getItem('customer_user_id'))).toBeNull()
})

test('令牌有效且是本人时正常展示订单手机号与地址', async ({ page }) => {
  const valid = jwtWithExpiry(Math.floor(Date.now() / 1000) + 3600)
  await page.addInitScript((token) => localStorage.setItem('customer_token', token), valid)
  await page.route('**/api/me/orders/123', (route) => route.fulfill(apiResponse(agentOrder())))

  await page.goto('/orders/123')

  await expect(page).toHaveURL(/\/orders\/123$/)
  await expect(page.getByText('AG-123')).toBeVisible()
  await expect(page.getByText('13800000000')).toBeVisible()
  await expect(page.getByText('学正街 18 号')).toBeVisible()
})

test('非本人访问他人订单只看到统一无权限提示，不泄露订单号、手机号与地址', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('customer_token', 'customer-token'))
  await page.route('**/api/me/orders/123', (route) => route.fulfill({
    status: 403,
    contentType: 'application/json',
    body: JSON.stringify({ code: 40302, message: '无权访问该订单', data: null, traceId: 'trace-034' }),
  }))

  await page.goto('/orders/123')

  await expect(page.getByText('订单不存在或无权查看')).toBeVisible()
  await expect(page.getByText('AG-123')).toHaveCount(0)
  await expect(page.getByText('13800000000')).toHaveCount(0)
  await expect(page.getByText('学正街 18 号')).toHaveCount(0)
  await expect(page.getByRole('button', { name: /重\s*试/ })).toHaveCount(0)
})

test('接口返回令牌失效（40101）后清理令牌并回登录页，登录后回到原订单链接', async ({ page }) => {
  await page.route('**/api/me/orders/123', (route) => route.fulfill({
    status: 401,
    contentType: 'application/json',
    body: JSON.stringify({ code: 40101, message: '请先登录', data: null }),
  }))

  // 先落一个失效令牌再打开受保护页面（不能用 addInitScript，重定向后会被重新写回）。
  await page.goto('/')
  await page.evaluate(() => localStorage.setItem('customer_token', 'stale-token'))
  await page.goto('/orders/123')

  await expect(page).toHaveURL(/\/login\?returnTo=%2Forders%2F123$/)
  await expect(page.getByText('请先登录')).toBeVisible()
  expect(await page.evaluate(() => localStorage.getItem('customer_token'))).toBeNull()
})

test('Feed 图片优先选 HTTPS，只有 HTTP 时升级为 HTTPS', async ({ page }) => {
  const feedProduct = (id: string, name: string, images: string[]) => ({
    id, sku: `SKU-${id}`, name, price: 100, stock: 1, category: '测试',
    description: '测试', images, attributes: {},
    created_at: '2026-12-01T00:30:00Z', updated_at: '2026-12-19T02:00:00Z',
  })
  await page.route('**/api/products/agent-feed*', (route) => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({
      products: [
        feedProduct('1', '仅 HTTP 图', ['http://cdn.example.com/only.png']),
        feedProduct('2', '混合图', ['http://cdn.example.com/plain.png', 'https://cdn.example.com/secure.png']),
      ],
      total: 2, page: 1, size: 50,
    }),
  }))

  await page.goto('/agent')

  await expect(page.locator('img[alt="仅 HTTP 图"]')).toHaveAttribute('src', 'https://cdn.example.com/only.png')
  await expect(page.locator('img[alt="混合图"]')).toHaveAttribute('src', 'https://cdn.example.com/secure.png')
})

test('商品列表页把 HTTP 主图升级为 HTTPS，危险协议回退占位图', async ({ page }) => {
  await page.route('**/api/categories/tree', (route) => route.fulfill(apiResponse([])))
  await page.route('**/api/products?**', (route) => route.fulfill(apiResponse({
    items: [
      {
        productId: 1, name: 'HTTP 主图商品', price: 12.5, category2Id: 2, category2Name: '测试',
        mainImagePath: 'http://cdn.example.com/list.png', sellingMode: 'FIXED_PRICE',
      },
      {
        productId: 2, name: '危险协议商品', price: 13, category2Id: 2, category2Name: '测试',
        mainImagePath: 'javascript:alert(1)', sellingMode: 'FIXED_PRICE',
      },
    ],
    page: 1, size: 10, total: 2, pages: 1,
  })))

  await page.goto('/')

  await expect(page.locator('img[alt="HTTP 主图商品"]')).toHaveAttribute('src', 'https://cdn.example.com/list.png')
  await expect(page.locator('img[alt="危险协议商品"]')).toHaveAttribute('src', '/placeholder-product.svg')
})
