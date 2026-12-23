import { expect, test, type Page } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

/**
 * AG-035：买家端每个 PB-AG04～09 的失败态页面证据（Mock 路由，用于展示异常提示与不泄露口径）。
 * 成功态与真实后端证据见 docs/iteration-agent/evidence/buyer/ag-033 与 ag-032，Mock/真实严格分开。
 */

// 默认写到不入库的 test-results/；要更新已提交的截图时设置 AG035_EVIDENCE_DIR
const EVIDENCE_DIR = process.env.AG035_EVIDENCE_DIR
  ?? path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../test-results/ag-035')
const SCREENSHOT_DIR = path.join(EVIDENCE_DIR, 'screenshots')

const apiOk = (data: unknown, message = 'ok') => ({
  status: 200,
  contentType: 'application/json',
  body: JSON.stringify({ code: 0, message, data }),
})

const apiError = (status: number, code: number, message: string) => ({
  status,
  contentType: 'application/json',
  body: JSON.stringify({ code, message, data: null }),
})

const cartPreview = {
  id: 'cart_demo',
  currency: 'CNY',
  line_items: [{
    id: 'line_1',
    item: { id: '1', name: 'AG035 演示商品', unit_amount: '1250' },
    quantity: '2',
    totals: [{ type: 'subtotal', amount: '2500' }],
  }],
  totals: [{ type: 'subtotal', amount: '2500' }, { type: 'total', amount: '2500' }],
  expires_at: '2026-12-24T08:00:00Z',
}

async function shot(page: Page, name: string) {
  fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, name), fullPage: true })
}

test('PB-AG04 失败：Feed 接口异常时展示错误与重试（Mock）', async ({ page }) => {
  await page.route('**/api/products/agent-feed*', (route) => route.fulfill(apiError(500, 50000, '服务暂时不可用')))

  await page.goto('/agent')

  await expect(page.getByText('商品 Feed 加载失败')).toBeVisible()
  await shot(page, 'pb-ag04-failure-feed-error.png')
})

test('PB-AG05 失败：购物车已取消或过期返回 404（Mock）', async ({ page }) => {
  await page.route('**/api/cart-previews/cart_demo', (route) =>
    route.fulfill(apiError(404, 40401, '购物车不存在、已取消或已过期')))

  await page.goto('/cart/cart_demo')

  await expect(page.getByText('购物车已失效')).toBeVisible()
  await shot(page, 'pb-ag05-failure-cart-gone.png')
})

test('PB-AG06 失败：未登录不能导入购物车，跳登录页（Mock）', async ({ page }) => {
  await page.route('**/api/cart-previews/cart_demo', (route) => route.fulfill(apiOk(cartPreview)))

  await page.goto('/cart/cart_demo')
  await expect(page.getByText('AG035 演示商品')).toBeVisible()
  await page.getByRole('button', { name: '登录并导入' }).click()

  await expect(page).toHaveURL(/\/login\?returnTo=%2Fcart%2Fcart_demo%3Fimport%3D1$/)
  await expect(page.getByText('顾客登录')).toBeVisible()
  await shot(page, 'pb-ag06-failure-import-requires-login.png')
})

test('PB-AG07 失败：结算会话不存在时展示读取失败（Mock）', async ({ page }) => {
  await page.route('**/api/checkout-previews/cs_demo', (route) =>
    route.fulfill(apiError(404, 40404, '结算会话不存在或已失效')))

  await page.goto('/agent/checkout/cs_demo')

  await expect(page.getByText('结算会话读取失败')).toBeVisible()
  await shot(page, 'pb-ag07-failure-checkout-missing.png')
})

test('PB-AG09 失败：手机号验证码错误时保持未登录（Mock）', async ({ page }) => {
  await page.route('**/api/auth/phone/code', (route) => route.fulfill(apiOk(null, '验证码已发送')))
  await page.route('**/api/auth/phone/login', (route) => route.fulfill(apiError(401, 40103, '验证码错误或已过期')))

  await page.goto('/login')
  await page.getByRole('tab', { name: '手机号登录' }).click()
  await page.getByRole('tabpanel').getByRole('textbox', { name: /手机号/ }).fill('13800000000')
  await page.getByRole('button', { name: '发送验证码' }).click()
  await page.getByPlaceholder('6 位验证码').fill('000000')
  await page.getByRole('button', { name: '登录并继续' }).click()

  await expect(page.locator('.ant-message-notice').filter({ hasText: '验证码错误或已过期' })).toBeVisible()
  expect(await page.evaluate(() => localStorage.getItem('customer_token'))).toBeNull()
  await shot(page, 'pb-ag09-failure-otp-rejected.png')
})
