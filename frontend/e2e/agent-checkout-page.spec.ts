import { expect, test, type Page } from '@playwright/test'

function preview(status: string) {
  return {
    code: 0,
    message: 'ok',
    data: {
      id: 'cs_demo',
      status,
      currency: 'CNY',
      line_items: [{ id: '7', name: '红色手机', quantity: 2, unit_price: 199900, line_total: 399800 }],
      totals: [{ label: 'subtotal', amount: 399800 }],
    },
  }
}

async function serve(page: Page, status: string) {
  await page.route('**/api/checkout-previews/cs_demo', (route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(preview(status)) }))
}

test('进行中的会话展示服务端价格，且页面没有任何修改入口', async ({ page }) => {
  const seen: { url: string; method: string }[] = []
  page.on('request', (request) => seen.push({ url: request.url(), method: request.method() }))
  await serve(page, 'in_progress')

  await page.goto('/agent/checkout/cs_demo')

  await expect(page.getByText('红色手机')).toBeVisible()
  await expect(page.getByText('合计：¥3998.00')).toBeVisible()
  await expect(page.getByText('进行中')).toBeVisible()
  await expect(page.getByRole('button', { name: /完成|取消|更新/ })).toHaveCount(0)
  expect(seen.filter((entry) => entry.url.includes('/checkout_sessions'))).toEqual([])
  expect(seen.filter((entry) => entry.url.includes('/api/') && entry.method !== 'GET')).toEqual([])
})

test('已下单的会话引导买家登录查看订单', async ({ page }) => {
  await serve(page, 'completed')
  await page.goto('/agent/checkout/cs_demo')
  await expect(page.getByText('订单已生成')).toBeVisible()
  await expect(page.getByRole('link', { name: '查看我的订单' })).toBeVisible()
})

test('已取消的会话说明没有订单', async ({ page }) => {
  await serve(page, 'canceled')
  await page.goto('/agent/checkout/cs_demo')
  await expect(page.getByText('该结算会话已取消，未生成订单。')).toBeVisible()
})

test('读取失败时给出服务端原因，重试后恢复', async ({ page }) => {
  // a flag, not a call count: the development build mounts effects twice, so the page asks twice on load
  let available = false
  await page.route('**/api/checkout-previews/cs_demo', (route) => available
    ? route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(preview('canceled')) })
    : route.fulfill({
      status: 404,
      contentType: 'application/json',
      body: JSON.stringify({ type: 'invalid_request', code: 'SESSION_NOT_FOUND', message: '结算会话不存在', param: 'x' }),
    }))

  await page.goto('/agent/checkout/cs_demo')
  await expect(page.getByRole('alert').filter({ hasText: '结算会话不存在' })).toBeVisible()
  available = true
  await page.getByRole('button', { name: /重\s?试/ }).click()
  await expect(page.getByText('红色手机')).toBeVisible()
})

test('结算页网络异常时给出网络状态，网络恢复后自动重试', async ({ page }) => {
  let healthy = false
  await page.route('**/api/checkout-previews/cs_demo', async (route) => {
    if (!healthy) {
      await route.abort('failed')
      return
    }
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(preview('in_progress')) })
  })

  await page.goto('/agent/checkout/cs_demo')
  await expect(page.getByRole('alert').filter({ hasText: '网络异常，未能读取结算会话' })).toBeVisible()

  healthy = true
  await page.evaluate(() => window.dispatchEvent(new Event('online')))
  await expect(page.getByText('红色手机')).toBeVisible()
})

test('已下单的会话不把幂等重放显示成重复订单', async ({ page }) => {
  await serve(page, 'completed')
  await page.goto('/agent/checkout/cs_demo')
  await expect(page.getByText('订单已生成')).toHaveCount(1)
  await expect(page.getByText('同一会话重复完成只会返回同一张订单，不会重复下单。')).toBeVisible()
  await expect(page.getByRole('link', { name: /订单/ })).toHaveCount(1)
})

test('输入会话 ID 后可直接按回车查看会话', async ({ page }) => {
  await serve(page, 'canceled')
  await page.goto('/agent/checkout')
  await expect(page.getByText('请从智能体给出的链接进入，或输入会话 ID')).toBeVisible()
  await page.getByLabel('结算会话 ID').fill('cs_demo')
  await page.keyboard.press('Enter')
  await expect(page.getByText('该结算会话已取消，未生成订单。')).toBeVisible()
})
