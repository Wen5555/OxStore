import { expect, test } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

/**
 * AG-033/AG-034 真实令牌过期：后端以 --shop.jwt.expire-ms=3000 启动时运行，
 * 验证真实 JWT 过期后前端会话守卫本地清理并回登录页（不依赖 Mock）。
 */

const UI_BASE = (process.env.OXSTORE_FULLSTACK_BASE_URL || 'http://127.0.0.1:4174').replace(/\/$/, '')
const BACKEND = (process.env.OXSTORE_BACKEND_URL || 'http://127.0.0.1:8080').replace(/\/$/, '')
const SMS_OUTBOX_DIR = process.env.SMS_OUTBOX_DIR || ''
const BUYER_A_PHONE = '13800000001'

const EVIDENCE_ROOT = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  '../../docs/iteration-agent/evidence/buyer/ag-033',
)
const SCREENSHOT_DIR = path.join(EVIDENCE_ROOT, 'screenshots')

test.skip(
  process.env.OXSTORE_TOKEN_EXPIRY_SHORT !== '1',
  '需要后端以 --shop.jwt.expire-ms=3000 启动并设置 OXSTORE_TOKEN_EXPIRY_SHORT=1',
)

async function waitForSmsCode(phone: string, timeoutMs = 15_000) {
  if (!SMS_OUTBOX_DIR) throw new Error('需要 SMS_OUTBOX_DIR')
  const file = path.join(SMS_OUTBOX_DIR, `${phone}.txt`)
  const deadline = Date.now() + timeoutMs
  while (Date.now() < deadline) {
    if (fs.existsSync(file)) {
      const match = fs.readFileSync(file, 'utf8').match(/\d{6}/)
      if (match) return match[0]
    }
    await new Promise((resolve) => setTimeout(resolve, 200))
  }
  throw new Error(`未找到 ${file} 中的验证码`)
}

test('真实 JWT 过期后前端清理会话并回登录页', async ({ page, request }) => {
  const codeSend = await request.post(`${BACKEND}/api/auth/phone/code`, { data: { phone: BUYER_A_PHONE } })
  expect(codeSend.ok(), await codeSend.text()).toBeTruthy()
  const code = await waitForSmsCode(BUYER_A_PHONE)
  const loginResponse = await request.post(`${BACKEND}/api/auth/phone/login`, { data: { phone: BUYER_A_PHONE, code } })
  expect(loginResponse.ok(), await loginResponse.text()).toBeTruthy()
  const token = ((await loginResponse.json()) as { data: { token: string } }).data.token

  const payload = JSON.parse(Buffer.from(token.split('.')[1], 'base64url').toString('utf8')) as { exp: number }
  const ttlMs = payload.exp * 1000 - Date.now()
  expect(ttlMs, '后端应配置 --shop.jwt.expire-ms=3000').toBeLessThan(10_000)

  const ordersResponse = await request.get(`${BACKEND}/api/me/orders?page=1&size=5`, {
    headers: { Authorization: `Bearer ${token}` },
  })
  expect(ordersResponse.ok(), await ordersResponse.text()).toBeTruthy()
  const orders = ((await ordersResponse.json()) as { data: { items: { orderId: string | number }[] } }).data.items
  expect(orders.length, '买家 A 应至少有一个真实订单（先跑 agent-033-real-api.spec.ts）').toBeGreaterThan(0)
  const orderPath = `/orders/${orders[0].orderId}`

  await page.goto('/')
  await page.evaluate((value) => localStorage.setItem('customer_token', value), token)
  await page.waitForTimeout(Math.max(ttlMs, 0) + 1500)

  await page.goto(`${UI_BASE}${orderPath}`)

  await expect(page).toHaveURL(/\/login$/)
  await expect(page.getByText('登录状态已失效，请重新登录。')).toBeVisible()
  expect(await page.evaluate(() => localStorage.getItem('customer_token'))).toBeNull()
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '11-token-expired-redirect-login.png'), fullPage: true })

  fs.mkdirSync(EVIDENCE_ROOT, { recursive: true })
  fs.writeFileSync(path.join(EVIDENCE_ROOT, 'real-api-token-expiry.json'), `${JSON.stringify({
    checkedAt: new Date().toISOString(),
    backend: BACKEND,
    jwtExpiredAt: new Date(payload.exp * 1000).toISOString(),
    ttlMsAtLogin: ttlMs,
    orderPath,
    result: { redirectedToLogin: true, tokenCleared: true, messageShown: true },
  }, null, 2)}\n`, 'utf8')
})
