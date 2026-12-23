import { expect, test, type Route } from '@playwright/test'

const huge = '123456789012345678901234567890'

function feed(products: unknown[], page = 1) {
  return JSON.stringify({ products, total: products.length, page, size: 50 })
}

const products = [
  {
    id: '7', sku: 'PHONE-RED', name: '红色手机', price: 199900, stock: 5, category: '手机',
    description: '好用', images: [], attributes: { color: '红' },
    created_at: '2026-12-01T00:30:00Z', updated_at: '2026-12-19T02:00:00Z',
  },
  {
    id: '8', sku: 'CUP-ENGRAVE', name: '刻字杯', price: 3990, stock: 'HUGE', category: '日用',
    description: '可刻字 需回 Web 端下单', images: [], attributes: {},
    created_at: '2026-12-02T00:30:00Z', updated_at: '2026-12-19T02:00:00Z',
  },
]

test('买家 Feed 页读公开预览接口，不带任何商户凭据', async ({ page }) => {
  const seen: { url: string; authorization?: string }[] = []
  page.on('request', (request) => {
    seen.push({ url: request.url(), authorization: request.headers()['authorization'] })
  })
  // Hand-written body so the stock keeps all 30 digits on the wire, as the backend sends it.
  await page.route('**/api/products/agent-feed*', async (route: Route) => {
    const body = feed(products).replace('"stock":"HUGE"', `"stock":${huge}`)
    await route.fulfill({ status: 200, contentType: 'application/json', body })
  })

  await page.goto('/agent')
  await expect(page.getByText('红色手机')).toBeVisible()
  await expect(page.getByText('¥1999.00')).toBeVisible()
  await expect(page.getByText('SKU：PHONE-RED')).toBeVisible()
  await expect(page.getByText('color：红')).toBeVisible()
  await expect(page.getByText('刻字杯')).toBeVisible()
  await expect(page.getByText('¥39.90')).toBeVisible()
  await expect(page.getByText(`库存：${huge}`)).toBeVisible()
  await expect(page.getByText('需回 Web 端下单').first()).toBeVisible()

  const feedCalls = seen.filter((entry) => entry.url.includes('agent-feed'))
  expect(feedCalls.length).toBeGreaterThan(0)
  expect(seen.filter((entry) => entry.url.includes('/api/agent/'))).toEqual([])
  expect(seen.filter((entry) => entry.authorization)).toEqual([])
})

test('买家 Feed 页展示后端错误并可重试', async ({ page }) => {
  // The dev server runs React StrictMode, which fires the load effect twice: fail by state, not by call count.
  let failing = true
  await page.route('**/api/products/agent-feed*', async (route: Route) => {
    if (failing) {
      await route.fulfill({
        status: 400, contentType: 'application/json',
        body: JSON.stringify({ code: 40001, message: 'size 须为 1..100 的整数' }),
      })
      return
    }
    await route.fulfill({ status: 200, contentType: 'application/json', body: feed([]) })
  })

  await page.goto('/agent')
  await expect(page.getByText('商品 Feed 加载失败')).toBeVisible()
  await expect(page.getByText('size 须为 1..100 的整数')).toBeVisible()
  failing = false
  await page.getByRole('button', { name: /重\s*试/ }).click()
  await expect(page.getByText('当前页暂无在售商品')).toBeVisible()
})

test('买家 Feed 页网络异常时给出网络状态，网络恢复后自动重试', async ({ page }) => {
  let healthy = false
  await page.route('**/api/products/agent-feed*', async (route: Route) => {
    if (!healthy) {
      await route.abort('failed')
      return
    }
    await route.fulfill({ status: 200, contentType: 'application/json', body: feed(products) })
  })

  await page.goto('/agent')
  await expect(page.getByRole('alert').filter({ hasText: '网络异常，未能读取商品 Feed，请检查网络连接。' })).toBeVisible()

  healthy = true
  await page.evaluate(() => window.dispatchEvent(new Event('online')))
  await expect(page.getByText('红色手机')).toBeVisible()
})

test('买家 Feed 页可用键盘聚焦详情入口并回车跳转', async ({ page }) => {
  await page.route('**/api/products/agent-feed*', (route: Route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: feed(products) }))

  await page.goto('/agent')
  const detail = page.getByRole('link', { name: '查看商品详情' }).first()
  await detail.focus()
  await expect(detail).toBeFocused()
  await page.keyboard.press('Enter')
  await page.waitForURL('**/products/7')
})
