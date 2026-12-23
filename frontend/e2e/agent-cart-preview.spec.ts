import { expect, test } from '@playwright/test'

const preview = {
  id: 'cart_demo',
  line_items: [{
    id: 'li_0',
    item: { id: '42', name: '预览商品', unit_amount: 1250 },
    quantity: 2,
    totals: [{ type: 'subtotal', amount: 2500 }],
  }],
  currency: 'CNY',
  totals: [{ type: 'subtotal', amount: 2500 }, { type: 'total', amount: 2500 }],
  expires_at: '2026-12-23T03:00:00Z',
}

test('continue_url 预览仅只读，不发送商户凭据或调用 ACP Cart 写接口', async ({ page }) => {
  const requests: { method: string; url: string; authorization?: string }[] = []
  page.on('request', (request) => {
    requests.push({
      method: request.method(),
      url: request.url(),
      authorization: request.headers()['authorization'],
    })
  })
  await page.route('**/api/cart-previews/cart_demo', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      headers: { 'Cache-Control': 'no-store' },
      body: JSON.stringify({ code: 0, message: 'ok', data: preview }),
    })
  })

  await page.goto('/cart/cart_demo')
  await expect(page.getByRole('heading', { name: 'Agent 购物车预览' })).toBeVisible()
  await expect(page.getByText('预览商品')).toBeVisible()
  await expect(page.getByText('商品编号：42')).toBeVisible()
  await expect(page.getByText('¥12.50')).toBeVisible()
  await expect(page.getByRole('cell', { name: '¥25.00' })).toBeVisible()
  await expect(page.getByRole('heading', { name: '合计：¥25.00 CNY' })).toBeVisible()
  await expect(page.getByText(/预览仅只读/)).toBeVisible()

  const previewRequests = requests.filter((request) => request.url.includes('/api/cart-previews/'))
  expect(previewRequests.length).toBeGreaterThan(0)
  expect(previewRequests.every((request) => request.method === 'GET')).toBe(true)
  expect(requests.filter((request) => request.authorization)).toEqual([])
  expect(requests.filter((request) => /\/carts(?:\/|$)/.test(new URL(request.url).pathname))).toEqual([])
  await expect(page.getByRole('button', { name: '登录并导入' })).toBeVisible()
  await expect(page.getByRole('button', { name: /取消|清空|更新/ })).toHaveCount(0)
})

test('已取消或过期的购物车明确展示失效状态并允许重试', async ({ page }) => {
  let shouldFail = true
  await page.route('**/api/cart-previews/cart_expired', async (route) => {
    if (shouldFail) {
      await route.fulfill({
        status: 404,
        contentType: 'application/json',
        body: JSON.stringify({
          type: 'invalid_request',
          code: 'CART_NOT_FOUND',
          message: '购物车不存在、已取消或已过期',
          param: 'cart_id',
        }),
      })
      return
    }
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ code: 0, message: 'ok', data: { ...preview, id: 'cart_expired' } }),
    })
  })

  await page.goto('/cart/cart_expired')
  await expect(page.getByText('购物车已失效')).toBeVisible()
  await expect(page.getByText('购物车不存在、已取消或已过期')).toBeVisible()
  await expect(page.getByRole('button', { name: /导入/ })).toHaveCount(0)
  shouldFail = false
  await page.getByRole('button', { name: /重\s*试/ }).click()
  await expect(page.getByText('预览商品')).toBeVisible()
})

test('购物车预览网络异常时给出网络状态，网络恢复后自动重试', async ({ page }) => {
  let healthy = false
  await page.route('**/api/cart-previews/cart_demo', async (route) => {
    if (!healthy) {
      await route.abort('failed')
      return
    }
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'ok', data: preview }) })
  })

  await page.goto('/cart/cart_demo')
  await expect(page.getByRole('alert').filter({ hasText: '网络异常，未能读取购物车预览，请检查网络连接。' })).toBeVisible()

  healthy = true
  await page.evaluate(() => window.dispatchEvent(new Event('online')))
  await expect(page.getByText('预览商品')).toBeVisible()
})

test('导入失败后展示服务端原因，重试沿用同一幂等键不重复导入', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('customer_token', 'buyer-token'))
  await page.route('**/api/cart-previews/cart_demo', (route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'ok', data: preview }) }))
  const keys: string[] = []
  let refuse = true
  await page.route('**/api/cart-previews/cart_demo/import', async (route) => {
    keys.push(route.request().headers()['idempotency-key'] ?? '')
    if (refuse) {
      await route.fulfill({
        status: 409, contentType: 'application/json',
        body: JSON.stringify({ code: 40901, message: '购物车当前状态不可导入', data: null }),
      })
      return
    }
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: '已导入 Web 购物车', data: { items: [] } }) })
  })
  await page.route('**/api/me/cart', (route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'ok', data: { items: [] } }) }))

  await page.goto('/cart/cart_demo')
  await page.getByRole('button', { name: '导入到我的 Web 购物车' }).click()
  await expect(page.getByRole('alert').filter({ hasText: '购物车当前状态不可导入' })).toBeVisible()
  await expect(page.getByText('再次导入会沿用同一个幂等键，服务端只接受一次，不会重复加入购物车。')).toBeVisible()

  refuse = false
  await page.getByRole('button', { name: '导入到我的 Web 购物车' }).click()
  await page.waitForURL('**/me/cart')
  expect(keys.length).toBe(2)
  expect(keys[0]).toBeTruthy()
  expect(keys[1]).toBe(keys[0])
})

test('登录后只将 ACP Cart 导入当前买家的 Web 购物车', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('customer_token', 'buyer-token'))
  await page.route('**/api/cart-previews/cart_demo', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ code: 0, message: 'ok', data: preview }),
    })
  })
  let importAuthorization = ''
  await page.route('**/api/cart-previews/cart_demo/import', async (route) => {
    importAuthorization = route.request().headers()['authorization'] ?? ''
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ code: 0, message: '已导入 Web 购物车', data: { items: [] } }),
    })
  })
  await page.route('**/api/me/cart', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ code: 0, message: 'ok', data: { items: [] } }),
    })
  })

  await page.goto('/cart/cart_demo')
  await page.getByRole('button', { name: '导入到我的 Web 购物车' }).click()
  await page.waitForURL('**/me/cart')
  expect(importAuthorization).toBe('Bearer buyer-token')
})

test('未登录点击导入时登录回跳保留导入意图', async ({ page }) => {
  await page.route('**/api/cart-previews/cart_demo', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ code: 0, message: 'ok', data: preview }),
    })
  })

  await page.goto('/cart/cart_demo')
  await page.getByRole('button', { name: '登录并导入' }).click()
  await page.waitForURL('**/login?returnTo=*')
  const returnTo = new URL(page.url()).searchParams.get('returnTo')
  expect(returnTo).toBe('/cart/cart_demo?import=1')
})

test('别人发来的带 import=1 链接不会自动导入，必须自己点按钮', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('customer_token', 'buyer-token'))
  await page.route('**/api/cart-previews/cart_demo', async (route) => {
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'ok', data: preview }) })
  })
  let imports = 0
  await page.route('**/api/cart-previews/cart_demo/import', async (route) => {
    imports += 1
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'ok', data: { items: [] } }) })
  })

  await page.goto('/cart/cart_demo?import=1')
  await expect(page.getByRole('button', { name: '导入到我的 Web 购物车' })).toBeVisible()
  await page.waitForTimeout(500)
  expect(imports).toBe(0)
})

test('自己点了登录并导入，登录回来后自动导入一次', async ({ page }) => {
  await page.route('**/api/cart-previews/cart_demo', async (route) => {
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'ok', data: preview }) })
  })
  let imports = 0
  await page.route('**/api/cart-previews/cart_demo/import', async (route) => {
    imports += 1
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'ok', data: { items: [] } }) })
  })
  await page.route('**/api/me/cart', async (route) => {
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'ok', data: { items: [] } }) })
  })

  await page.goto('/cart/cart_demo')
  await page.getByRole('button', { name: '登录并导入' }).click()
  await page.waitForURL('**/login?returnTo=*')
  const returnTo = new URL(page.url()).searchParams.get('returnTo')!
  await page.evaluate(() => localStorage.setItem('customer_token', 'buyer-token')) // signed in
  await page.goto(returnTo)
  await page.waitForURL('**/me/cart')
  expect(imports).toBe(1)
})
