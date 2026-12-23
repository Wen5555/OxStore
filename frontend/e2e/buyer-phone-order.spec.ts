import { expect, test, type Page } from '@playwright/test'

const apiResponse = (data: unknown, message = 'ok') => ({
  status: 200,
  contentType: 'application/json',
  body: JSON.stringify({ code: 0, message, data }),
})

const agentOrder = (overrides: Record<string, unknown> = {}) => ({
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
  deliveryAddress: null,
  payment: { status: 'UNPAID', method: null, paidAt: null, activeAttempt: null },
  refunds: [],
  hasAfterSale: false,
  logistics: null,
  ...overrides,
})

const mockHomePage = async (page: Page) => {
  await page.route('**/api/categories/tree', (route) => route.fulfill(apiResponse([])))
  await page.route('**/api/products?**', (route) =>
    route.fulfill(apiResponse({ items: [], page: 1, size: 10, total: 0, pages: 0 })),
  )
}

test('从订单链接进入登录页默认手机号登录，72 位密码可设置并回到该订单', async ({ page }) => {
  const loginRequests: Array<{ phone: string; code: string }> = []
  let passwordBody: unknown
  await page.route('**/api/auth/phone/code', (route) => route.fulfill(apiResponse(null, '验证码已发送')))
  await page.route('**/api/auth/phone/login', (route) => {
    loginRequests.push(route.request().postDataJSON() as { phone: string; code: string })
    return route.fulfill(apiResponse({ token: 'customer-token', userId: 17, role: 'CUSTOMER', username: '13800000000' }))
  })
  await page.route('**/api/me/password', (route) => {
    passwordBody = route.request().postDataJSON()
    return route.fulfill(apiResponse(null, '登录密码已更新'))
  })
  await page.route('**/api/me/orders/123', (route) => route.fulfill(apiResponse(agentOrder())))

  await page.goto('/orders/123')
  await expect(page).toHaveURL(/\/login$/)
  await expect(page.getByRole('tab', { name: '手机号登录' })).toHaveAttribute('aria-selected', 'true')

  await page.getByRole('tabpanel').getByRole('textbox', { name: /手机号/ }).fill('13800000000')
  await page.getByRole('button', { name: '发送验证码' }).click()
  await expect(page.locator('.ant-message-notice').filter({ hasText: '验证码已发送' })).toBeVisible()
  await page.getByPlaceholder('6 位验证码').fill('123456')
  await page.getByRole('button', { name: '登录并继续' }).click()
  await expect(page.getByText('设置登录密码（可选）')).toBeVisible()

  const longPassword = 'a'.repeat(72)
  await page.getByLabel('新密码').fill(longPassword)
  await page.getByLabel('确认密码').fill(longPassword)
  await page.getByRole('button', { name: '保存并继续' }).click()

  await expect(page).toHaveURL(/\/orders\/123$/)
  await expect(page.getByText('待补充收货地址')).toBeVisible()
  expect(loginRequests).toEqual([{ phone: '13800000000', code: '123456' }])
  expect(passwordBody).toEqual({ newPassword: longPassword })
  expect(await page.evaluate(() => localStorage.getItem('customer_password_prompted:17'))).toBe('1')
})

test('已引导过设置密码的账号再次验证码登录不再弹设置密码框', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('customer_password_prompted:17', '1'))
  await mockHomePage(page)
  await page.route('**/api/auth/phone/code', (route) => route.fulfill(apiResponse(null, '验证码已发送')))
  await page.route('**/api/auth/phone/login', (route) =>
    route.fulfill(apiResponse({ token: 'customer-token', userId: 17, role: 'CUSTOMER', username: '13800000000' })),
  )

  await page.goto('/login')
  await page.getByRole('tab', { name: '手机号登录' }).click()
  await page.getByRole('tabpanel').getByRole('textbox', { name: /手机号/ }).fill('13800000000')
  await page.getByRole('button', { name: '发送验证码' }).click()
  await page.getByPlaceholder('6 位验证码').fill('123456')
  await page.getByRole('button', { name: '登录并继续' }).click()

  await expect(page).toHaveURL('/')
  await expect(page.getByText('设置登录密码（可选）')).toHaveCount(0)
})

test('下单后从订单链接注册的新买家，登录后仍回到该订单', async ({ page }) => {
  await page.route('**/api/auth/register', (route) =>
    route.fulfill(apiResponse({ customerId: 18, username: 'newbuyer', phone: '13800000000' }, '注册成功')),
  )
  await page.route('**/api/auth/login', (route) =>
    route.fulfill(apiResponse({ token: 'customer-token', userId: 17, role: 'CUSTOMER', username: 'newbuyer' })),
  )
  await page.route('**/api/me/orders/123', (route) => route.fulfill(apiResponse(agentOrder())))

  await page.goto('/orders/123')
  await expect(page).toHaveURL(/\/login$/)
  await page.getByRole('link', { name: '注册' }).click()
  await expect(page).toHaveURL(/\/register$/)
  await page.getByLabel('用户名').fill('newbuyer')
  await page.getByLabel('密码').fill('Buyer-Passw0rd')
  await page.getByLabel('手机号').fill('13800000000')
  await page.getByRole('button', { name: /注\s*册/ }).click()

  await expect(page).toHaveURL(/\/login$/)
  await page.getByLabel('用户名').fill('newbuyer')
  await page.getByLabel('密码').fill('Buyer-Passw0rd')
  await page.getByRole('button', { name: /登\s*录/ }).click()
  await expect(page).toHaveURL(/\/orders\/123$/)
})

test('Agent 缺址订单页可补充地址，提交后刷新订单并隐藏补址入口', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('customer_token', 'customer-token'))
  let savedAddress: unknown
  let currentOrder = agentOrder()
  await page.route('**/api/me/orders/123/delivery-address', (route) => {
    savedAddress = route.request().postDataJSON()
    currentOrder = agentOrder({
      deliveryAddress: { recipient: '张三', phone: '13800000000', region: '', detail: '学正街 18 号' },
    })
    return route.fulfill(apiResponse(currentOrder, '收货地址已提交'))
  })
  await page.route('**/api/me/orders/123', (route) => route.fulfill(apiResponse(currentOrder)))

  await page.goto('/orders/123')
  await expect(page.getByText('待补充收货地址')).toBeVisible()
  await expect(page.getByText('发货前必须补齐有效收货地址')).toBeVisible()

  await page.getByRole('button', { name: '补充收货地址' }).click()
  await page.getByLabel('收货人').fill('张三')
  await page.getByLabel('收货电话').fill('13800000000')
  await page.getByLabel('详细地址').fill('学正街 18 号')
  await page.getByRole('button', { name: /保\s?存/ }).click()

  await expect(page.getByText('学正街 18 号').first()).toBeVisible()
  await expect(page.getByRole('button', { name: '补充收货地址' })).toHaveCount(0)
  expect(savedAddress).toEqual({ recipient: '张三', phone: '13800000000', detail: '学正街 18 号' })
})

test('非本人打开订单链接只显示无权查看，不展示订单内容', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('customer_token', 'stranger-token'))
  await page.route('**/api/me/orders/123', (route) =>
    route.fulfill({
      status: 403,
      contentType: 'application/json',
      body: JSON.stringify({ code: 40302, message: '无权操作该订单', data: null }),
    }),
  )

  await page.goto('/orders/123')
  await expect(page.getByText('订单不存在或无权查看')).toBeVisible()
  await expect(page.getByText('待补充收货地址')).toHaveCount(0)
  await expect(page.getByText('AG-123')).toHaveCount(0)
})
