// 阶段 3 买家链路的真实浏览器自测（不用 Mock）。需要 NODE_PATH=frontend/node_modules，以及环境变量 FRONT、API、SHOTS、
// PRODUCT、AGENT_MERCHANT_API_KEY、ADMIN_INITIAL_PASSWORD、SMS_OUTBOX_DIR；自签证书时另设 NODE_EXTRA_CA_CERTS。会写数据。
const { chromium } = require('@playwright/test')
const fs = require('fs')
const path = require('path')
const crypto = require('crypto')

const front = process.env.FRONT
const api = process.env.API
const shots = process.env.SHOTS
const key = process.env.AGENT_MERCHANT_API_KEY
const outbox = process.env.SMS_OUTBOX_DIR
const product = process.env.PRODUCT
const phone = '13804809771'
const results = []

async function call(method, url, body, headers = {}) {
  const response = await fetch(api + url, {
    method, headers: { 'Content-Type': 'application/json', ...headers },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  return { status: response.status, body: await response.json() }
}
const acp = (url, body) => call('POST', url, body, {
  Authorization: `Bearer ${key}`, 'API-Version': '2026-11-19', 'Idempotency-Key': crypto.randomUUID(),
})

async function step(name, page, work) {
  try {
    await work()
    if (page) await page.screenshot({ path: path.join(shots, `${String(results.length + 1).padStart(2, '0')}.png`), fullPage: true })
    results.push({ name, passed: true })
    console.log('PASS ' + name)
  } catch (error) {
    results.push({ name, passed: false })
    console.log('FAIL ' + name + ' :: ' + error.message.split('\n').slice(0, 6).join(' | '))
    if (page) await page.screenshot({ path: path.join(shots, `fail-${results.length}.png`), fullPage: true })
    throw error
  }
}

const visible = (locator) => locator.first().waitFor({ state: 'visible', timeout: 10000 })

;(async () => {
  const browser = await chromium.launch({ channel: 'chrome' })
  const page = await (await browser.newContext({ viewport: { width: 1280, height: 900 }, ignoreHTTPSErrors: true })).newPage()
  const errors = []
  page.on('pageerror', (error) => errors.push(error.message))
  try {
    const created = await acp('/checkout_sessions', { line_items: [{ id: String(product), quantity: 2 }] })
    const session = created.body.id

    await step('结算页显示服务端价格，无修改入口', page, async () => {
      await page.goto(`${front}/agent/checkout/${session}`)
      await visible(page.getByText('合计：¥25.00'))
      if (await page.getByRole('button', { name: /完成|取消订单|更新/ }).count()) throw new Error('出现修改按钮')
    })

    const done = await acp(`/checkout_sessions/${session}/complete`, { buyer: { phone } })
    const permalink = done.body.order.permalink_url
    const order = permalink.split('/').pop()

    await step('下单后结算页自动变为已下单', page, async () => {
      await visible(page.getByText('订单已生成'))
    })

    await step('未登录打开 permalink 跳到登录页', page, async () => {
      await page.goto(permalink)
      await page.waitForURL(/\/login/)
      await visible(page.getByRole('tab', { name: '手机号登录' }))
    })

    await step('验证码登录后回到该订单', page, async () => {
      await page.getByRole('tab', { name: '手机号登录' }).click()
      await page.getByRole('tabpanel').getByRole('textbox', { name: /手机号/ }).fill(phone)
      await page.getByRole('button', { name: '发送验证码' }).click()
      await visible(page.getByText('验证码已发送'))
      const code = fs.readFileSync(path.join(outbox, `${phone}.txt`), 'utf8').trim()
      await page.getByPlaceholder('6 位验证码').fill(code)
      await page.getByRole('button', { name: '登录并继续' }).click()
      await visible(page.getByText('设置登录密码（可选）'))
      await page.getByLabel('新密码').fill('Self-Test-2026')
      await page.getByLabel('确认密码').fill('Self-Test-2026')
      await page.getByRole('button', { name: '保存并继续' }).click()
      await page.waitForURL(new RegExp(`/orders/${order}$`))
      await visible(page.getByText('待补充收货地址'))
    })

    await step('用刚设置的密码可以登录', null, async () => {
      const login = await call('POST', '/api/auth/login', { username: phone, password: 'Self-Test-2026' })
      if (login.status !== 200) throw new Error(JSON.stringify(login.body))
    })

    await step('缺地址订单可以支付，支付后停在订单页', page, async () => {
      await page.getByRole('button', { name: '去支付' }).click()
      await page.getByRole('button', { name: /发起|支付/ }).first().click()
      await page.getByRole('button', { name: '模拟支付成功' }).click()
      await page.waitForURL(new RegExp(`/orders/${order}$`))
      await visible(page.getByText('已支付'))
      await visible(page.getByText('待补充收货地址'))
    })

    const seller = (await call('POST', '/api/admin/auth/login',
      { username: 'admin', password: process.env.ADMIN_INITIAL_PASSWORD })).body.data.token
    const act = (body) => call('POST', `/api/admin/orders/${order}/actions`, body, { Authorization: `Bearer ${seller}` })
    const ship = () => act({ action: 'SHIP', expectedStatus: 'PREPARED', carrierCode: 'SF', trackingNo: 'SF20261223' })

    await step('缺地址发货被拒绝 ADDRESS_REQUIRED', null, async () => {
      await act({ action: 'CONFIRM', expectedStatus: 'PAID' })
      await act({ action: 'PREPARE', expectedStatus: 'CONFIRMED' })
      const refused = await ship()
      if (refused.status !== 409 || refused.body.data?.reason !== 'ADDRESS_REQUIRED') {
        throw new Error(JSON.stringify(refused))
      }
    })

    await step('买家在订单页补充地址', page, async () => {
      await page.reload()
      await page.getByRole('button', { name: '补充收货地址' }).click()
      await page.getByLabel('收货人').fill('张三')
      await page.getByLabel('收货电话').fill('13800000000')
      await page.getByLabel('详细地址').fill('学正街 18 号')
      await page.getByRole('button', { name: /保\s?存/ }).click()
      await visible(page.getByText('学正街 18 号'))
      await page.getByRole('button', { name: '补充收货地址' }).waitFor({ state: 'detached', timeout: 10000 })
    })

    await step('补址后发货成功，订单页可看物流', page, async () => {
      const shipped = await ship()
      if (shipped.status !== 200) throw new Error(JSON.stringify(shipped.body))
      await page.reload()
      await page.getByRole('button', { name: '查看物流' }).click()
      await visible(page.getByText('SF20261223'))
    })

    await step('订单历史能进入订单页', page, async () => {
      await page.goto(`${front}/me/order-history`)
      await page.getByRole('button', { name: '订单页' }).first().click()
      await page.waitForURL(new RegExp(`/orders/${order}$`))
      await visible(page.getByText('订单详情'))
    })

    await step('另一个买家看不到这张订单', page, async () => {
      await page.evaluate(() => localStorage.clear())
      const other = '13804809772'
      await call('POST', '/api/auth/phone/code', { phone: other })
      const code = fs.readFileSync(path.join(outbox, `${other}.txt`), 'utf8').trim()
      const login = await call('POST', '/api/auth/phone/login', { phone: other, code })
      await page.evaluate((token) => localStorage.setItem('customer_token', token), login.body.data.token)
      await page.goto(permalink)
      await visible(page.getByText('订单不存在或无权查看'))
      if (await page.getByText('学正街 18 号').count()) throw new Error('泄露了收货地址')
    })

    await step('页面无未捕获异常', null, async () => {
      if (errors.length) throw new Error(errors.join(' ; '))
    })
  } catch (error) {
    process.exitCode = 1
  } finally {
    console.log(`${results.filter((r) => r.passed).length}/${results.length} 步通过`)
    await browser.close()
  }
})()
