import {
  expect,
  request as apiRequest,
  test,
  type APIRequestContext,
  type APIResponse,
  type Page,
} from '@playwright/test'
import { saveShot } from './evidence'

const apiBaseUrl = process.env.OXSTORE_C_API_BASE_URL || 'http://127.0.0.1:8080'
const adminPassword = process.env.OXSTORE_C_ADMIN_PASSWORD || ''
const buyerPassword = 'C045-Local-Test!2026'

interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
}

interface Category {
  id: number
  children: { id: number }[]
}

interface OrderItem {
  orderItemId: string
  productName: string
}

interface BuyerOrder {
  orderId: string
  status: string
  items: OrderItem[]
}

interface AfterSale {
  afterSaleId: string
  title: string
}

async function jsonData<T>(response: APIResponse) {
  expect(response.ok(), await response.text()).toBeTruthy()
  return (await response.json()) as ApiEnvelope<T>
}

async function signIn(page: Page, username: string) {
  await page.goto('/login')
  await page.getByLabel('用户名').fill(username)
  await page.getByLabel('密码').fill(buyerPassword)
  await page.getByRole('button', { name: /登\s*录/ }).click()
  await expect(page.getByRole('button', { name: /我的账户/ })).toBeVisible()
}

test('真实全栈：地址、下单支付、履约物流、收货与售后', async ({ page }) => {
  test.skip(process.env.OXSTORE_C_FULLSTACK !== '1', '需连接独立全栈自测环境，不运行 Mock 代替验收')
  test.skip(!adminPassword, '缺少隔离环境的初始卖家密码')
  test.setTimeout(180_000)

  const failures: string[] = []
  page.on('pageerror', (error) => failures.push(error.message))
  const api = await apiRequest.newContext({ baseURL: apiBaseUrl })

  try {
    const adminLogin = await api.post('/api/admin/auth/login', {
      data: { username: 'admin', password: adminPassword },
    })
    const adminBody = await jsonData<{ token: string }>(adminLogin)
    const adminHeaders = { Authorization: `Bearer ${adminBody.data.token}` }

    const categoriesResponse = await api.get('/api/categories/tree')
    const categories = await jsonData<Category[]>(categoriesResponse)
    const category2Id = categories.data[0]?.children[0]?.id
    expect(category2Id, 'fresh schema should include seeded child categories').toBeTruthy()

    const suffix = Date.now().toString(36)
    const username = `c045_${suffix}`
    const productName = `C045自测商品-${suffix}`
    const afterSaleTitle = `C045售后自测-${suffix}`

    const productResponse = await api.post('/api/admin/products', {
      headers: adminHeaders,
      multipart: {
        name: productName,
        price: '19.90',
        category2Id: String(category2Id),
        stock: '5',
        descriptionHtml: 'C-045 isolated full-stack self-test item',
      },
    })
    const product = await jsonData<{ id?: number; productId?: number }>(productResponse)
    const productId = product.data.productId ?? product.data.id
    expect(productId, 'product publish response should include its ID').toBeTruthy()

    await page.goto('/register')
    await page.getByLabel('用户名').fill(username)
    await page.getByLabel('密码').fill(buyerPassword)
    await page.getByLabel('手机号').fill('13800000000')
    await page.getByRole('button', { name: /注\s*册/ }).click()
    await expect(page).toHaveURL(/\/login$/)
    await signIn(page, username)

    await page.goto(`/products/${productId}`)
    await page.getByRole('button', { name: '加入购物车' }).click()
    await page.goto('/me/cart')
    await page.getByLabel(`选择${productName}`).check()
  await page.getByRole('button', { name: /下\s*单/ }).click()
    await expect(page).toHaveURL(/\/me\/addresses$/)
    await expect(page.getByText('请选择收货地址', { exact: true })).toBeVisible()
    await saveShot(page, 'c045', 'fixed-empty-address-prompt')

    await page.getByRole('button', { name: '新增地址' }).click()
    const addressDialog = page.getByRole('dialog', { name: '新增收货地址' })
    await addressDialog.getByLabel('收货人').fill('C045开发自测')
    await addressDialog.getByLabel('电话').fill('13800000000')
    await addressDialog.getByLabel('省市区').fill('浙江省 杭州市')
    await addressDialog.getByLabel('详细地址').fill('隔离自测环境')
    await addressDialog.getByRole('button', { name: /保\s*存/ }).click()
    await expect(page.getByText('C045开发自测', { exact: true })).toBeVisible()

    await page.goto('/me/cart')
    await page.getByLabel(`选择${productName}`).check()
  await page.getByRole('button', { name: /下\s*单/ }).click()
    const checkoutDialog = page.getByRole('dialog', { name: '确认下单' })
    await expect(checkoutDialog.getByText('C045开发自测')).toBeVisible()
    await checkoutDialog.getByRole('button', { name: '确认下单' }).click()
    const orderDialog = page.getByRole('dialog', { name: '下单成功' })
    await expect(orderDialog.getByText('下单成功').first()).toBeVisible()
    await orderDialog.getByRole('link', { name: '去支付' }).click()
    await expect(page.getByRole('heading', { name: '线上支付' })).toBeVisible()
    await page.getByRole('button', { name: '发起支付' }).click()
    if (process.env.OXSTORE_C_EXPECT_HTTPS === '1') {
      await expect(page.getByText('请通过HTTPS支付', { exact: true })).toBeVisible()
      await saveShot(page, 'c045', 'https-payment-fixed-prompt')
      expect(failures).toEqual([])
      return
    }
    await page.getByRole('button', { name: '模拟支付成功' }).click()
    await expect(page).toHaveURL(/\/me\/order-history$/)

    const buyerToken = await page.evaluate(() => localStorage.getItem('customer_token'))
    expect(buyerToken).toBeTruthy()
    const buyerHeaders = { Authorization: `Bearer ${buyerToken}` }
    const ordersResponse = await api.get('/api/me/orders?page=1&size=10', { headers: buyerHeaders })
    const orders = await jsonData<{ items: BuyerOrder[] }>(ordersResponse)
    const order = orders.data.items.find((candidate) =>
      candidate.items.some((item) => item.productName === productName))
    expect(order, 'submitted order should be visible to the buyer').toBeTruthy()
    expect(order?.status).toBe('PAID')
    const orderItem = order?.items.find((item) => item.productName === productName)
    expect(orderItem).toBeTruthy()

    for (const [action, expectedStatus, resultStatus, payload] of [
      ['CONFIRM', 'PAID', 'CONFIRMED', {}],
      ['PREPARE', 'CONFIRMED', 'PREPARED', {}],
      ['SHIP', 'PREPARED', 'SHIPPED', { carrierCode: 'SF', trackingNo: `C045${suffix}` }],
    ] as const) {
      const actionResponse = await api.post(`/api/admin/orders/${order?.orderId}/actions`, {
        headers: adminHeaders,
        data: { action, expectedStatus, ...payload },
      })
      const actionBody = await jsonData<{ status: string }>(actionResponse)
      expect(actionBody.data.status).toBe(resultStatus)
    }

    await page.reload()
    const orderRow = page.getByRole('row').filter({ hasText: productName })
    await orderRow.getByRole('button', { name: '查看物流' }).click()
    const detailDialog = page.getByRole('dialog', { name: '订单详情' })
    await expect(detailDialog.getByText(`C045${suffix}`, { exact: true })).toBeVisible()
    await saveShot(page, 'c045', 'real-order-logistics')
    await detailDialog.getByRole('button', { name: /关\s*闭/ }).click()

    await orderRow.getByRole('button', { name: '确认收货' }).click()
    const receiptDialog = page.getByRole('dialog', { name: '确认收货' })
    await receiptDialog.getByRole('button', { name: '确认收货' }).click()
    await expect(page.getByRole('row').filter({ hasText: productName }).getByText('已完成')).toBeVisible()

    const completedOrderRow = page.getByRole('row').filter({ hasText: productName })
    await completedOrderRow.getByRole('button', { name: /详\s*情/ }).click()
    const completedDetail = page.getByRole('dialog', { name: '订单详情' })
    await completedDetail.getByRole('button', { name: '申请售后' }).click()
    const afterSaleDialog = page.getByRole('dialog', { name: new RegExp(`申请售后：${productName}`) })
    await afterSaleDialog.getByLabel('售后数量').fill('1')
    await afterSaleDialog.getByLabel('标题（必填）').fill(afterSaleTitle)
    await afterSaleDialog.locator('textarea').fill('真实服务端链路自测')
    await afterSaleDialog.getByRole('button', { name: '提交申请' }).click()
    // 提交成功后弹窗关闭（成功灰条文案由后端 message 决定，这里只断言弹窗收起，随后用卖家接口核对申请已落库）
    await expect(afterSaleDialog).toBeHidden()

    const afterSalesResponse = await api.get('/api/admin/after-sales?page=1&size=10', {
      headers: adminHeaders,
    })
    const afterSales = await jsonData<{ items: AfterSale[] }>(afterSalesResponse)
    const afterSale = afterSales.data.items.find((item) => item.title === afterSaleTitle)
    expect(afterSale, 'created after-sale should be visible to the seller').toBeTruthy()

    const resultResponse = await api.post(`/api/admin/after-sales/${afterSale?.afterSaleId}/result`, {
      headers: adminHeaders,
      data: { result: 'EXCHANGE' },
    })
    const resultBody = await jsonData<{ status: string; result: string }>(resultResponse)
    expect(resultBody.data.status).toBe('PROCESSED')
    expect(resultBody.data.result).toBe('EXCHANGE')

    await page.reload()
    await page.getByRole('row').filter({ hasText: productName }).getByRole('button', { name: /详\s*情/ }).click()
    const finalDetail = page.getByRole('dialog', { name: '订单详情' })
    await finalDetail.getByRole('button', { name: '查看申请' }).click()
    const afterSaleDetail = page.getByRole('dialog', { name: '售后申请详情' })
    await expect(afterSaleDetail.getByText('已处理', { exact: true })).toBeVisible()
    await expect(afterSaleDetail.getByText('换货', { exact: true })).toBeVisible()
    await saveShot(page, 'c045', 'real-order-after-sale-result')
    expect(failures).toEqual([])
  } finally {
    await api.dispose()
  }
})
