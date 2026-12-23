import fs from 'node:fs'
import path from 'node:path'
import { expect, test, type Page, type Route } from '@playwright/test'

/**
 * AG-032 证据：把页面 DoD 的状态跑出来并留截图，同时记录浏览器控制台和未捕获异常。
 * 默认写到不入库的 test-results/；要更新已提交的证据时，显式设置
 * AG032_EVIDENCE_DIR=../docs/iteration-agent/evidence/buyer/ag-032 再运行。
 */
// Playwright 每次运行会清空 test-results/，所以放在它旁边的子目录里也不会残留旧结果
const evidenceRoot = process.env.AG032_EVIDENCE_DIR
  ?? path.resolve(process.cwd(), 'test-results/ag-032')
const shotsDir = path.join(evidenceRoot, 'screenshots')
const consoleDir = path.join(evidenceRoot, 'console')
fs.mkdirSync(shotsDir, { recursive: true })
fs.mkdirSync(consoleDir, { recursive: true })

const pageErrors: string[] = []
const consoleErrors: string[] = []

function watchConsole(page: Page) {
  page.on('pageerror', (error) => { pageErrors.push(`${page.url()} :: ${error.message}`) })
  page.on('console', (message) => {
    if (message.type() === 'error') consoleErrors.push(`${page.url()} :: ${message.text()}`)
  })
}

async function shot(page: Page, name: string) {
  await page.screenshot({ path: path.join(shotsDir, `${name}.png`), fullPage: true })
}

/** 故意触发的 4xx 响应和断网会产生浏览器资源加载日志，这类不算阻断错误；其余控制台错误和未捕获异常必须为 0。 */
async function writeConsoleReport(name: string) {
  const expectedResource = /Failed to load resource|net::ERR_|ERR_FAILED/i
  const report = {
    pageErrors: [...pageErrors],
    consoleErrors: [...consoleErrors],
    expectedResourceErrors: consoleErrors.filter((text) => expectedResource.test(text)),
    unexpectedErrors: consoleErrors.filter((text) => !expectedResource.test(text)),
  }
  fs.writeFileSync(path.join(consoleDir, `${name}.json`), JSON.stringify(report, null, 2))
  expect(report.pageErrors, `未捕获异常（${name}）`).toEqual([])
  expect(report.unexpectedErrors, `阻断性控制台错误（${name}）`).toEqual([])
}

const feedEmpty = JSON.stringify({ products: [], total: 0, page: 1, size: 50 })
const feedProducts = JSON.stringify({
  products: [{
    id: '7', sku: 'PHONE-RED', name: '红色手机', price: 199900, stock: 5, category: '手机',
    description: '好用', images: [], attributes: { color: '红' },
    created_at: '2026-12-01T00:30:00Z', updated_at: '2026-12-19T02:00:00Z',
  }],
  total: 1, page: 1, size: 50,
})

const cartPreview = {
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

function checkoutPreview(status: string) {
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

test.beforeEach(async ({ page }) => {
  pageErrors.length = 0
  consoleErrors.length = 0
  watchConsole(page)
})

test('AG-032-01 Feed 加载中', async ({ page }) => {
  let release: (() => void) | undefined
  await page.route('**/api/products/agent-feed*', async (route: Route) => {
    await new Promise<void>((resolve) => { release = resolve })
    await route.fulfill({ status: 200, contentType: 'application/json', body: feedEmpty })
  })

  await page.goto('/agent')
  await expect(page.getByRole('status').filter({ hasText: '正在加载 Agent 商品 Feed' })).toBeVisible()
  await shot(page, '01-feed-loading')
  release?.()
  await expect(page.getByText('当前页暂无在售商品')).toBeVisible()
  await writeConsoleReport('01-feed-loading')
})

test('AG-032-02 Feed 空数据', async ({ page }) => {
  await page.route('**/api/products/agent-feed*', (route: Route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: feedEmpty }))

  await page.goto('/agent')
  await expect(page.getByText('当前页暂无在售商品')).toBeVisible()
  await shot(page, '02-feed-empty')
  await writeConsoleReport('02-feed-empty')
})

test('AG-032-03 Feed 服务端错误与重试', async ({ page }) => {
  await page.route('**/api/products/agent-feed*', (route: Route) =>
    route.fulfill({
      status: 400,
      contentType: 'application/json',
      body: JSON.stringify({ code: 40001, message: 'size 须为 1..100 的整数' }),
    }))

  await page.goto('/agent')
  await expect(page.getByRole('alert').filter({ hasText: 'size 须为 1..100 的整数' })).toBeVisible()
  await shot(page, '03-feed-error-retry')
  await writeConsoleReport('03-feed-error-retry')
})

test('AG-032-04 购物车已失效', async ({ page }) => {
  await page.route('**/api/cart-previews/cart_expired', (route: Route) =>
    route.fulfill({
      status: 404,
      contentType: 'application/json',
      body: JSON.stringify({
        type: 'invalid_request',
        code: 'CART_NOT_FOUND',
        message: '购物车不存在、已取消或已过期',
        param: 'cart_id',
      }),
    }))

  await page.goto('/cart/cart_expired')
  await expect(page.getByText('购物车已失效')).toBeVisible()
  await shot(page, '04-cart-expired')
  await writeConsoleReport('04-cart-expired')
})

test('AG-032-05 导入冲突与幂等重试提示', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('customer_token', 'buyer-token'))
  await page.route('**/api/cart-previews/cart_demo', (route: Route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'ok', data: cartPreview }) }))
  await page.route('**/api/cart-previews/cart_demo/import', (route: Route) =>
    route.fulfill({
      status: 409,
      contentType: 'application/json',
      body: JSON.stringify({ code: 40901, message: '购物车当前状态不可导入', data: null }),
    }))

  await page.goto('/cart/cart_demo')
  await page.getByRole('button', { name: '导入到我的 Web 购物车' }).click()
  await expect(page.getByRole('alert').filter({ hasText: '购物车当前状态不可导入' })).toBeVisible()
  await expect(page.getByText('再次导入会沿用同一个幂等键，服务端只接受一次，不会重复加入购物车。')).toBeVisible()
  await shot(page, '05-cart-import-replay-hint')
  await writeConsoleReport('05-cart-import-replay-hint')
})

test('AG-032-06 结算会话进行中', async ({ page }) => {
  await page.route('**/api/checkout-previews/cs_demo', (route: Route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(checkoutPreview('in_progress')) }))

  await page.goto('/agent/checkout/cs_demo')
  await expect(page.getByText('红色手机')).toBeVisible()
  await shot(page, '06-checkout-in-progress')
  await writeConsoleReport('06-checkout-in-progress')
})

test('AG-032-07 结算已下单且不显示重复订单', async ({ page }) => {
  await page.route('**/api/checkout-previews/cs_demo', (route: Route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(checkoutPreview('completed')) }))

  await page.goto('/agent/checkout/cs_demo')
  await expect(page.getByText('订单已生成')).toBeVisible()
  await expect(page.getByText('同一会话重复完成只会返回同一张订单，不会重复下单。')).toBeVisible()
  await shot(page, '07-checkout-completed')
  await writeConsoleReport('07-checkout-completed')
})

test('AG-032-08 结算网络异常状态', async ({ page }) => {
  await page.route('**/api/checkout-previews/cs_demo', (route: Route) => route.abort('failed'))

  await page.goto('/agent/checkout/cs_demo')
  await expect(page.getByRole('alert').filter({ hasText: '网络异常，未能读取结算会话' })).toBeVisible()
  await shot(page, '08-checkout-network-error')
  await writeConsoleReport('08-checkout-network-error')
})

test('AG-032-09 卖家购物车控制台冲突保留原展示', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  let fail = false
  await page.route('**/api/products/agent-feed*', (route: Route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ products: [{ id: '7', name: '刻字杯' }], total: 1, page: 1, size: 100 }) }))
  await page.route('**/api/admin/agent/carts**', async (route: Route) => {
    if (fail) {
      await route.fulfill({
        status: 409,
        contentType: 'application/json',
        body: JSON.stringify({ code: 40901, message: '商品 7 不可售或库存不足', data: { errorCode: 'STOCK_NOT_ENOUGH' } }),
      })
      return
    }
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: 0,
        message: 'ok',
        data: {
          id: 'cart_demo',
          currency: 'CNY',
          line_items: [{
            id: 'li_0',
            item: { id: '7', name: '刻字杯', unit_amount: 100 },
            quantity: '1',
            totals: [{ type: 'subtotal', amount: '100' }],
          }],
          totals: [{ type: 'total', amount: '100' }],
          continue_url: 'https://shop.example.com/cart/cart_demo',
          expires_at: '2026-12-23T08:00:00Z',
        },
      }),
    })
  })

  await page.goto('/admin/agent-cart')
  await page.getByRole('combobox', { name: '新建商品ID 1' }).fill('7')
  await page.getByRole('button', { name: '创建购物车' }).click()
  await expect(page.getByText('合计：¥1.00 CNY')).toBeVisible()

  fail = true
  await page.getByLabel('修改数量 1').fill('99')
  await page.getByRole('button', { name: '保存修改' }).click()
  await expect(page.getByRole('alert').filter({ hasText: '商品 7 不可售或库存不足' })).toBeVisible()
  await expect(page.getByText('合计：¥1.00 CNY')).toBeVisible()
  await shot(page, '09-cart-console-conflict')
  await writeConsoleReport('09-cart-console-conflict')
})

test('AG-032-10 Feed 键盘焦点可见', async ({ page }) => {
  await page.route('**/api/products/agent-feed*', (route: Route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: feedProducts }))

  await page.goto('/agent')
  const detail = page.getByRole('link', { name: '查看商品详情' }).first()
  await detail.focus()
  await expect(detail).toBeFocused()
  await shot(page, '10-feed-keyboard-focus')
  await writeConsoleReport('10-feed-keyboard-focus')
})
