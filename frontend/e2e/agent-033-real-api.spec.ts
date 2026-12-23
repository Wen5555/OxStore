import { expect, test, type APIRequestContext, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

/**
 * AG-033：同一候选版本的真实 API 联调（Feed → Cart → Checkout → 订单 → 旧 Web 登录/订单页）。
 * 需要真实后端 + MySQL + Vite 代理；Mock 套件不跑本文件（见 playwright.config.ts 的 testIgnore）。
 */

const UI_BASE = (process.env.OXSTORE_FULLSTACK_BASE_URL || 'http://127.0.0.1:4174').replace(/\/$/, '')
const BACKEND = (process.env.OXSTORE_BACKEND_URL || 'http://127.0.0.1:8080').replace(/\/$/, '')
const MERCHANT_KEY = process.env.AGENT_MERCHANT_API_KEY || ''
const ADMIN_INITIAL_PASSWORD = process.env.ADMIN_INITIAL_PASSWORD || ''
const SMS_OUTBOX_DIR = process.env.SMS_OUTBOX_DIR || ''

const EVIDENCE_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../docs/iteration-agent/evidence/buyer/ag-033')
const SCREENSHOT_DIR = path.join(EVIDENCE_ROOT, 'screenshots')
const NETWORK_DIR = path.join(EVIDENCE_ROOT, 'network')

const BUYER_A_PHONE = '13800000001'
const BUYER_B_PHONE = '13800000002'
const BUYER_PASSWORD = 'Buyer-Passw0rd'

test.skip(
  !MERCHANT_KEY || !ADMIN_INITIAL_PASSWORD,
  '需要真实后端环境：OXSTORE_BACKEND_URL、AGENT_MERCHANT_API_KEY、ADMIN_INITIAL_PASSWORD（见 ag-033/README.md）',
)

test.describe.configure({ mode: 'serial' })

interface ApiBody {
  code: number
  message: string
  data: unknown
}

interface AcpCart {
  id: string
  continue_url: string
  expires_at?: string
}

interface AcpSession {
  id: string
  status: string
  links: { rel: string; href: string }[]
}

interface AcpComplete {
  order: { id: string; checkout_session_id: string; permalink_url: string }
}

interface CreatedProduct {
  productId: string | number
  name: string
  price: number
  stock: number
}

// 1x1 PNG，用于真实上传后验证 Feed 图片地址
const PNG_1X1 = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=',
  'base64',
)

const acpHeaders = () => ({
  Authorization: `Bearer ${MERCHANT_KEY}`,
  'API-Version': '2026-11-19',
  'Idempotency-Key': randomUUID(),
  'Content-Type': 'application/json',
})

const errorText = (prefix: string, response: { status: () => number; text: () => Promise<string> }) =>
  response.text().then((text) => `${prefix} (HTTP ${response.status()}): ${text}`)

async function loginSeller(request: APIRequestContext) {
  const response = await request.post(`${BACKEND}/api/admin/auth/login`, {
    data: { username: 'admin', password: ADMIN_INITIAL_PASSWORD },
  })
  expect(response.ok(), await errorText('卖家登录失败', response)).toBeTruthy()
  const body = (await response.json()) as ApiBody
  expect(body.code).toBe(0)
  return (body.data as { token: string }).token
}

async function createFixedPriceProduct(request: APIRequestContext, sellerToken: string): Promise<CreatedProduct> {
  const treeResponse = await request.get(`${BACKEND}/api/categories/tree`)
  const tree = (await treeResponse.json()) as ApiBody
  const category2Id = (tree.data as { children?: { id: number }[] }[])[0]?.children?.[0]?.id
  expect(category2Id, '需要至少一个二级类目').toBeTruthy()

  const response = await request.post(`${BACKEND}/api/admin/products`, {
    headers: { Authorization: `Bearer ${sellerToken}` },
    multipart: {
      name: `AG033 联调商品 ${Date.now()}`,
      price: '99.00',
      stock: '20',
      category2Id: String(category2Id),
      description: 'AG-033 真实后端联调用固定价商品',
    },
  })
  expect(response.ok(), await errorText('发布商品失败', response)).toBeTruthy()
  return ((await response.json()) as ApiBody).data as CreatedProduct
}

async function createProductWithImage(request: APIRequestContext, sellerToken: string): Promise<CreatedProduct> {
  const treeResponse = await request.get(`${BACKEND}/api/categories/tree`)
  const tree = (await treeResponse.json()) as ApiBody
  const category2Id = (tree.data as { children?: { id: number }[] }[])[0]?.children?.[0]?.id
  expect(category2Id, '需要至少一个二级类目').toBeTruthy()

  const response = await request.post(`${BACKEND}/api/admin/products`, {
    headers: { Authorization: `Bearer ${sellerToken}` },
    multipart: {
      name: `AG033 图片商品 ${Date.now()}`,
      price: '19.90',
      stock: '5',
      category2Id: String(category2Id),
      description: 'AG-033 真实图片地址用例',
      images: { name: 'ag033.png', mimeType: 'image/png', buffer: PNG_1X1 },
    },
  })
  expect(response.ok(), await errorText('发布图片商品失败', response)).toBeTruthy()
  return ((await response.json()) as ApiBody).data as CreatedProduct
}

async function ensureBuyer(request: APIRequestContext, username: string, phone: string) {  const response = await request.post(`${BACKEND}/api/auth/register`, {
    data: { username, password: BUYER_PASSWORD, phone },
  })
  // 409 表示测试账号已存在，可直接复用
  expect([200, 201, 409], await errorText('注册买家失败', response)).toContain(response.status())
}

async function publicStock(request: APIRequestContext, productId: string | number) {
  const response = await request.get(`${BACKEND}/api/products/${productId}`)
  const body = (await response.json()) as ApiBody
  return String((body.data as { stock: unknown }).stock)
}

async function waitForSmsCode(phone: string, timeoutMs = 15_000) {
  if (!SMS_OUTBOX_DIR) throw new Error('需要 SMS_OUTBOX_DIR 才能读取手机号登录验证码')
  const file = path.join(SMS_OUTBOX_DIR, `${phone}.txt`)
  const deadline = Date.now() + timeoutMs
  while (Date.now() < deadline) {
    if (fs.existsSync(file)) {
      const match = fs.readFileSync(file, 'utf8').match(/\d{6}/)
      if (match) return match[0]
    }
    await new Promise((resolve) => setTimeout(resolve, 300))
  }
  throw new Error(`在 ${file} 未找到验证码，请确认后端已启用 SMS_OUTBOX_DIR`)
}

function writeEvidence(name: string, payload: unknown) {
  fs.mkdirSync(EVIDENCE_ROOT, { recursive: true })
  fs.writeFileSync(path.join(EVIDENCE_ROOT, name), `${JSON.stringify(payload, null, 2)}\n`, 'utf8')
}

function recordNetwork(page: Page) {
  const records: { url: string; status: number; body?: string }[] = []
  page.on('response', async (response) => {
    const url = response.url()
    if (!url.includes('/api/')) return
    const record: { url: string; status: number; body?: string } = { url, status: response.status() }
    if ((response.headers()['content-type'] || '').includes('json')) {
      // 证据会入库：登录响应里的令牌不落盘
      record.body = (await response.text().catch(() => '')).replace(/eyJ[\w-]+\.[\w-]+\.[\w-]+/g, '<redacted-jwt>')
    }
    records.push(record)
  })
  return records
}

async function loginByPhone(page: Page, phone: string) {
  await page.getByRole('tabpanel').getByRole('textbox', { name: /手机号/ }).fill(phone)
  const sentToast = page.locator('.ant-message-notice').filter({ hasText: '验证码已发送' })
  const sendButton = page.getByRole('button', { name: '发送验证码' })
  for (let attempt = 0; attempt < 3; attempt += 1) {
    await sendButton.click({ timeout: 10_000 }).catch(() => undefined)
    const outcome = await Promise.race([
      sentToast.waitFor({ state: 'visible', timeout: 5000 }).then(() => 'sent').catch(() => 'timeout'),
      page.locator('.ant-message-notice').filter({ hasText: '60' }).waitFor({ state: 'visible', timeout: 5000 })
        .then(() => 'cooldown').catch(() => 'timeout'),
    ])
    if (outcome === 'sent') break
    // 验证码 60 秒重发限制（42901）：等冷却结束再发
    await page.waitForTimeout(61_000)
  }
  await expect(sentToast).toBeVisible()
  await page.getByPlaceholder('6 位验证码').fill(await waitForSmsCode(phone))
  await page.getByRole('button', { name: '登录并继续' }).click()
  const skipPassword = page.getByRole('button', { name: '暂不设置' })
  try {
    await skipPassword.waitFor({ state: 'visible', timeout: 3000 })
    await skipPassword.click()
  } catch {
    // 已引导过设置密码的账号不会弹窗
  }
}

let sharedOrder: {
  id: string
  permalink_url: string
  orderNo: string
  cartId: string
  sessionId: string
  productId: string
  productName: string
} | undefined

test('真实后端全链路：Feed → Cart → Checkout → 订单 → 本人手机号登录查看', async ({ page, request }) => {
  fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
  fs.mkdirSync(NETWORK_DIR, { recursive: true })
  const network = recordNetwork(page)

  const sellerToken = await loginSeller(request)
  const product = await createFixedPriceProduct(request, sellerToken)
  const stockBefore = await publicStock(request, product.productId)
  await ensureBuyer(request, 'ag033_buyer_a', BUYER_A_PHONE)
  await ensureBuyer(request, 'ag033_buyer_b', BUYER_B_PHONE)

  // 阶段 2：ACP 创建购物车
  const cartResponse = await request.post(`${BACKEND}/carts`, {
    headers: acpHeaders(),
    data: { line_items: [{ id: String(product.productId), quantity: 2 }], buyer: { phone: BUYER_A_PHONE } },
  })
  expect(cartResponse.status(), await errorText('创建购物车失败', cartResponse)).toBe(201)
  const cart = (await cartResponse.json()) as AcpCart
  expect(cart.continue_url).toBe(`${UI_BASE}/cart/${cart.id}`)

  // 阶段 3：ACP 创建结算会话（此时只读商品，不扣库存）
  const sessionResponse = await request.post(`${BACKEND}/checkout_sessions`, {
    headers: acpHeaders(),
    data: { line_items: [{ id: String(product.productId), quantity: 2 }], buyer: { phone: BUYER_A_PHONE } },
  })
  expect(sessionResponse.status(), await errorText('创建结算会话失败', sessionResponse)).toBe(201)
  const session = (await sessionResponse.json()) as AcpSession
  expect(session.links.some((link) => link.rel === 'self')).toBeTruthy()
  expect(await publicStock(request, product.productId)).toBe(stockBefore)

  // 买家页面：Feed（公开只读预览）
  await page.goto('/agent')
  await expect(page.getByText(product.name)).toBeVisible()
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01-agent-feed.png'), fullPage: true })

  // 买家页面：购物车预览（公开只读预览）
  await page.goto(`/cart/${cart.id}`)
  await expect(page.getByText('Agent 购物车预览')).toBeVisible()
  await expect(page.getByText(product.name)).toBeVisible()
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '02-agent-cart.png'), fullPage: true })

  // 买家页面：结算会话预览
  await page.goto(`/agent/checkout/${session.id}`)
  await expect(page.getByText('Agent 结算会话')).toBeVisible()
  await expect(page.getByText(product.name)).toBeVisible()
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '03-agent-checkout-in-progress.png'), fullPage: true })

  // 阶段 3：ACP complete 生成订单
  const completeResponse = await request.post(`${BACKEND}/checkout_sessions/${session.id}/complete`, {
    headers: acpHeaders(),
    data: {
      buyer: { phone: BUYER_A_PHONE },
      shipping_address: { recipient: '张三', phone: '13900000001', address: '浙江省杭州市学正街 18 号' },
    },
  })
  expect(completeResponse.status(), await errorText('complete 失败', completeResponse)).toBe(200)
  const complete = (await completeResponse.json()) as AcpComplete
  const order = complete.order
  // order.id 是订单号（orderNo）；permalink_url 里的数字才是订单主键
  expect(order.permalink_url.startsWith(`${UI_BASE}/orders/`), order.permalink_url).toBeTruthy()
  const orderId = order.permalink_url.slice(`${UI_BASE}/orders/`.length)
  expect(orderId).toMatch(/^\d+$/)
  const stockAfter = await publicStock(request, product.productId)
  expect(Number(stockAfter)).toBe(Number(stockBefore) - 2)

  // 买家页面：会话终态
  await page.reload()
  await expect(page.getByText('订单已生成')).toBeVisible()
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '04-agent-checkout-completed.png'), fullPage: true })

  // 旧 Web：permalink 要求登录，手机号验证码登录后看到本人订单
  await page.goto(order.permalink_url)
  await expect(page).toHaveURL(/\/login$/)
  await loginByPhone(page, BUYER_A_PHONE)
  await expect(page).toHaveURL(new RegExp(`/orders/${orderId}$`))
  await expect(page.getByText('订单详情')).toBeVisible()
  await expect(page.getByText('张三')).toBeVisible()
  await expect(page.getByText('13900000001')).toBeVisible()
  await expect(page.getByText('浙江省杭州市学正街 18 号')).toBeVisible()
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '05-order-detail-owner.png'), fullPage: true })

  sharedOrder = {
    id: orderId,
    permalink_url: order.permalink_url,
    orderNo: order.id,
    cartId: cart.id,
    sessionId: session.id,
    productId: String(product.productId),
    productName: product.name,
  }

  writeEvidence('real-api-result.json', {
    checkedAt: new Date().toISOString(),
    uiBase: UI_BASE,
    backend: BACKEND,
    product: { id: String(product.productId), name: product.name, price: product.price },
    stock: { before: stockBefore, after: stockAfter },
    cart: { id: cart.id, continue_url: cart.continue_url, buyer_phone_redacted: '138****0001' },
    checkoutSession: { id: session.id, status: session.status, links: session.links },
    order: { id: orderId, orderNo: order.id, checkout_session_id: order.checkout_session_id, permalink_url: order.permalink_url },
    checks: {
      continueUrlMatchesPlatformBase: true,
      createSessionDoesNotTouchStock: true,
      completeDeductsStockBy: 2,
      permalinkRequiresLogin: true,
      ownerPhoneLoginLandsOnOrder: true,
      ownerSeesOwnPhoneAndAddress: true,
    },
  })
  writeEvidence('network/real-api-chain.json', network)
})

test('非本人用手机号登录后打开 permalink，不泄露订单与收货信息（真实后端 403）', async ({ page, request }) => {
  test.skip(!sharedOrder, '依赖上一条全链路用例先创建订单')
  const network = recordNetwork(page)
  await ensureBuyer(request, 'ag033_buyer_b', BUYER_B_PHONE)

  await page.goto('/login')
  await page.getByRole('tab', { name: '手机号登录' }).click()
  await loginByPhone(page, BUYER_B_PHONE)

  await page.goto(sharedOrder!.permalink_url)
  await expect(page.getByText('订单不存在或无权查看')).toBeVisible()
  await expect(page.getByText('张三')).toHaveCount(0)
  await expect(page.getByText('13900000001')).toHaveCount(0)
  await expect(page.getByText('浙江省杭州市学正街 18 号')).toHaveCount(0)
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '06-order-detail-not-owner.png'), fullPage: true })

  writeEvidence('network/not-owner-order.json', network)
})

test('PB-AG06 真实导入：登录买家在 /cart/:id 点导入，写入本人 Web 购物车', async ({ page, request }) => {
  test.skip(!sharedOrder, '依赖全链路用例先创建数据')
  const network = recordNetwork(page)

  const cartResponse = await request.post(`${BACKEND}/carts`, {
    headers: acpHeaders(),
    data: { line_items: [{ id: sharedOrder!.productId, quantity: 1 }], buyer: { phone: BUYER_A_PHONE } },
  })
  expect(cartResponse.status(), await errorText('创建购物车失败', cartResponse)).toBe(201)
  const cart = (await cartResponse.json()) as AcpCart

  // 买家 A 在用例准备时用用户名密码注册过，这里走真实账号登录（避免与上一条用例的 60 秒验证码重发限制冲突）
  await page.goto('/login')
  await page.getByLabel('用户名').fill('ag033_buyer_a')
  await page.getByLabel('密码').fill(BUYER_PASSWORD)
  await page.getByRole('button', { name: /登\s*录/ }).click()
  await expect(page).toHaveURL(`${UI_BASE}/`)

  await page.goto(`/cart/${cart.id}`)
  await expect(page.getByText(sharedOrder!.productName)).toBeVisible()
  await page.getByRole('button', { name: '导入到我的 Web 购物车' }).click()

  await expect(page).toHaveURL(/\/me\/cart$/)
  await expect(page.getByText(sharedOrder!.productName)).toBeVisible()
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '07-cart-import-success.png'), fullPage: true })

  const importCalls = network.filter((entry) => entry.url.includes(`/api/cart-previews/${cart.id}/import`))
  expect(importCalls.length).toBeGreaterThan(0)
  expect(importCalls[0].status).toBe(200)
  expect(importCalls[0].body || '').toContain('"code":0')
  writeEvidence('network/cart-import.json', network)
})

test('PB-AG06 真实未登录：点“登录并导入”只跳登录页，不自动导入', async ({ page }) => {
  test.skip(!sharedOrder, '依赖全链路用例先创建数据')

  await page.goto(`/cart/${sharedOrder!.cartId}`)
  await expect(page.getByText(sharedOrder!.productName)).toBeVisible()
  await page.getByRole('button', { name: '登录并导入' }).click()

  expect(page.url()).toContain(`/login?returnTo=${encodeURIComponent(`/cart/${sharedOrder!.cartId}?import=1`)}`)
  await expect(page.getByText('顾客登录')).toBeVisible()
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '08-cart-import-requires-login.png'), fullPage: true })
})

test('真实后端返回令牌失效（40101）时清理令牌并回登录页', async ({ page }) => {
  test.skip(!sharedOrder, '依赖全链路用例先创建订单')
  const network = recordNetwork(page)

  await page.goto('/')
  await page.evaluate(() => localStorage.setItem('customer_token', 'stale-token'))
  await page.goto(sharedOrder!.permalink_url)

  await expect(page).toHaveURL(new RegExp(`/login\\?returnTo=%2Forders%2F${sharedOrder!.id}$`))
  await expect(page.getByText('请重新登录')).toBeVisible()
  expect(await page.evaluate(() => localStorage.getItem('customer_token'))).toBeNull()
  expect(network.some((entry) => entry.url.includes('/api/me/orders/') && entry.status === 401)).toBeTruthy()
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '09-token-invalid-redirect-login.png'), fullPage: true })
  writeEvidence('network/token-invalid-40101.json', network)
})

test('真实 Feed 的 HTTP 图片在买家页面被升级为 HTTPS', async ({ page, request }) => {
  const sellerToken = await loginSeller(request)
  const product = await createProductWithImage(request, sellerToken)

  const feedResponse = await request.get(`${BACKEND}/api/products/agent-feed?page=1&size=50`)
  const feed = (await feedResponse.json()) as { products: { id: string; images: string[] }[] }
  const entry = feed.products.find((item) => String(item.id) === String(product.productId))
  expect(entry, '新图片商品应出现在真实 Feed').toBeTruthy()
  expect(entry!.images[0]).toMatch(/^http:\/\/127\.0\.0\.1:4174\/api\/images\//)

  await page.goto('/agent')
  const image = page.locator(`img[alt="${product.name}"]`)
  await expect(image).toHaveAttribute('src', /^https:\/\//)
  await page.screenshot({ path: path.join(SCREENSHOT_DIR, '10-feed-https-image.png'), fullPage: true })

  writeEvidence('real-api-image-https.json', {
    checkedAt: new Date().toISOString(),
    productId: String(product.productId),
    productName: product.name,
    feedImageUrl: entry!.images[0],
    renderedImageSrc: await image.getAttribute('src'),
    note: '本地 PLATFORM_BASE_URL 为 http://127.0.0.1:4174，前端按 AG-034 要求升级为 https；本地无 TLS 证书，截图里该图可能裂图（生产 https 域名正常）。',
  })
})
