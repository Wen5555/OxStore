import { expect, test, type Page, type Route } from '@playwright/test'

const huge = '123456789012345678901234'

/** A tiny fake of the seller proxy: it echoes the requested lines so the page's requests can be checked. */
async function fakeProxy(page: Page) {
  const seen: { method: string; path: string; body: string; authorization?: string }[] = []
  const state = { fail: false, lines: [] as { id: string; quantity: string }[] }
  const cart = () => `{"code":0,"message":"ok","data":{"id":"cart_demo","currency":"CNY",
    "line_items":[${state.lines.map((l, i) => `{"id":"li_${i}","item":{"id":"${l.id}","name":"演示商品${l.id}","unit_amount":100},
    "quantity":${l.quantity},"totals":[{"type":"subtotal","amount":${BigInt(l.quantity) * 100n}}]}`).join(',')}],
    "totals":[{"type":"total","amount":${state.lines.reduce((sum, l) => sum + BigInt(l.quantity) * 100n, 0n)}}],
    "continue_url":"https://shop.example.com/cart/cart_demo","expires_at":"2026-12-23T08:00:00Z"}}`

  page.on('request', (request) => {
    const path = new URL(request.url()).pathname
    if (path.startsWith('/api/') || path.startsWith('/carts')) {
      seen.push({ method: request.method(), path, body: request.postData() ?? '', authorization: request.headers()['authorization'] })
    }
  })
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  await page.route('**/api/products/agent-feed*', (route: Route) => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ products: [{ id: '7', name: '刻字杯' }], total: 1, page: 1, size: 100 }) }))
  await page.route('**/api/admin/agent/carts**', async (route: Route) => {
    const request = route.request()
    if (state.fail) {
      await route.fulfill({ status: 409, contentType: 'application/json',
        body: JSON.stringify({ code: 40901, message: '商品 7 不可售或库存不足', data: { errorCode: 'STOCK_NOT_ENOUGH' } }) })
      return
    }
    const raw = request.postData()
    if (raw && (request.method() === 'PUT' || request.method() === 'POST')) {
      state.lines = [...raw.matchAll(/"id":"(\d+)","quantity":(\d+)/g)].map((m) => ({ id: m[1], quantity: m[2] }))
    }
    await route.fulfill({ status: 200, contentType: 'application/json', body: cart() })
  })
  return { seen, state }
}

test('卖家创建、改量、清空、取消 Agent 购物车，全程只用卖家令牌', async ({ page }) => {
  const { seen } = await fakeProxy(page)
  await page.goto('/admin/agent-cart')
  await page.getByRole('combobox', { name: '新建商品ID 1' }).fill('7')
  await page.getByLabel('新建数量 1').fill('2')
  await page.getByRole('button', { name: '创建购物车' }).click()
  await expect(page.getByText('合计：¥2.00 CNY')).toBeVisible()
  await expect(page.getByText('https://shop.example.com/cart/cart_demo')).toBeVisible()
  await expect(page).toHaveURL(/cart=cart_demo/)

  await page.getByLabel('修改数量 1').fill(huge)
  await page.getByRole('button', { name: '保存修改' }).click()
  await expect(page.getByRole('cell', { name: huge, exact: true })).toBeVisible()
  expect(seen.filter((r) => r.method === 'PUT').at(-1)?.body).toBe(`{"line_items":[{"id":"7","quantity":${huge}}]}`)

  await page.getByRole('button', { name: '清空购物车' }).click()
  await expect(page.getByText('合计：¥0.00 CNY')).toBeVisible()
  expect(seen.filter((r) => r.method === 'PUT').at(-1)?.body).toBe('{"line_items":[]}')

  await page.getByRole('button', { name: '取消购物车' }).click()
  await page.getByRole('button', { name: '确定取消' }).click()
  await expect(page.getByText('已取消', { exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: '保存修改' })).toHaveCount(0)

  expect(seen.filter((r) => r.path.startsWith('/carts'))).toEqual([])
  expect(seen.filter((r) => r.authorization && r.authorization !== 'Bearer seller-token')).toEqual([])
})

test('服务端拒绝时保留原来的展示并说明原因', async ({ page }) => {
  const { state } = await fakeProxy(page)
  await page.goto('/admin/agent-cart')
  await page.getByRole('combobox', { name: '新建商品ID 1' }).fill('7')
  await page.getByRole('button', { name: '创建购物车' }).click()
  await expect(page.getByText('合计：¥1.00 CNY')).toBeVisible()

  state.fail = true
  await page.getByLabel('修改数量 1').fill('99')
  await page.getByRole('button', { name: '保存修改' }).click()
  await expect(page.getByRole('alert').getByText('商品 7 不可售或库存不足')).toBeVisible()
  await expect(page.getByText('合计：¥1.00 CNY')).toBeVisible()
})

test('提交中重复点击只发出一次请求，不会出现重复购物车', async ({ page }) => {
  const { seen, state } = await fakeProxy(page)
  let posts = 0
  await page.route('**/api/admin/agent/carts**', async (route: Route) => {
    if (route.request().method() === 'POST') posts += 1
    state.lines = [{ id: '7', quantity: '1' }]
    await new Promise((resolve) => setTimeout(resolve, 150))
    await route.fallback()
  })

  await page.goto('/admin/agent-cart')
  await page.getByRole('combobox', { name: '新建商品ID 1' }).fill('7')
  await page.getByRole('button', { name: '创建购物车' }).dblclick()
  await expect(page.getByText('合计：¥1.00 CNY')).toBeVisible()
  expect(posts).toBe(1)
  expect(seen.filter((r) => r.method === 'POST' && r.path === '/api/admin/agent/carts')).toHaveLength(1)
})

test('网络异常时保留原有购物车展示并说明原因', async ({ page }) => {
  const { state } = await fakeProxy(page)
  await page.goto('/admin/agent-cart')
  await page.getByRole('combobox', { name: '新建商品ID 1' }).fill('7')
  await page.getByRole('button', { name: '创建购物车' }).click()
  await expect(page.getByText('合计：¥1.00 CNY')).toBeVisible()

  state.fail = true
  await page.route('**/api/admin/agent/carts**', (route: Route) => route.abort('failed'))
  await page.getByLabel('修改数量 1').fill('9')
  await page.getByRole('button', { name: '保存修改' }).click()
  await expect(page.getByRole('alert').filter({ hasText: '网络异常，请检查网络连接后重试；当前展示保持不变。' })).toBeVisible()
  await expect(page.getByText('合计：¥1.00 CNY')).toBeVisible()
})

test('数量不是正整数或商品重复时不能提交', async ({ page }) => {
  await fakeProxy(page)
  await page.goto('/admin/agent-cart')
  const create = page.getByRole('button', { name: '创建购物车' })
  await expect(create).toBeDisabled()
  await page.getByRole('combobox', { name: '新建商品ID 1' }).fill('7')
  await page.getByLabel('新建数量 1').fill('1.5')
  await expect(create).toBeDisabled()
  await page.getByLabel('新建数量 1').fill('1')
  await expect(create).toBeEnabled()
  await page.getByRole('button', { name: '添加商品' }).click()
  await page.getByRole('combobox', { name: '新建商品ID 2' }).fill('7')
  await expect(create).toBeDisabled()
})
