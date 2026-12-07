import { expect, test } from '@playwright/test'

const apiResponse = (data: unknown, message = 'ok') => ({
  status: 200,
  contentType: 'application/json',
  body: JSON.stringify({ code: 0, message, data }),
})

test('seller fulfillment requires shipment details and updates the order', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  const order = {
    orderId: '701',
    orderNo: 'OX-R4-701',
    customerId: '17',
    status: 'PREPARED',
    items: [{ productId: '42', productName: '履约测试商品', unitPrice: '88.00', quantity: '1', lineAmount: '88.00' }],
    totalAmount: '88.00',
    createdAt: '2026-12-07T09:00:00',
    cancelledBy: null,
    cancelledAt: null,
    cancelReason: null,
    allowedActions: ['SHIP'],
    logistics: null,
  }
  let actionRequest: Record<string, string> | undefined

  await page.route('**/api/admin/orders**', async (route) => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/actions')) {
      actionRequest = route.request().postDataJSON()
      order.status = 'SHIPPED'
      order.allowedActions = ['VIEW_LOGISTICS', 'CORRECT_TRACKING']
      order.logistics = {
        carrierCode: 'SF',
        carrierName: '顺丰速运',
        trackingNo: actionRequest.trackingNo,
        status: null,
        statusTime: null,
        exceptionMessage: null,
      }
    }
    await route.fulfill(apiResponse({
      items: [order],
      page: 1,
      size: 10,
      total: 1,
      pages: 1,
    }))
  })
  await page.route('**/api/logistics/carriers', (route) =>
    route.fulfill(apiResponse([{ code: 'SF', name: '顺丰速运' }])),
  )

  await page.goto('/admin/orders')
  const orderRow = page.getByRole('row').filter({ hasText: 'OX-R4-701' })
  await orderRow.getByRole('button', { name: '开始发货' }).click()
  await page.getByRole('button', { name: '确认发货' }).click()
  await expect(page.getByText('请选择物流服务商并填写运单号')).toBeVisible()

  await page.getByRole('combobox', { name: '物流服务商' }).click()
  await page.getByText('顺丰速运', { exact: true }).click()
  await page.getByLabel('运单号').fill('R4-TRACK-701')
  await page.getByRole('button', { name: '确认发货' }).click()

  await expect(orderRow.getByText('已开始发货')).toBeVisible()
  expect(actionRequest).toEqual({
    action: 'SHIP',
    expectedStatus: 'PREPARED',
    carrierCode: 'SF',
    trackingNo: 'R4-TRACK-701',
  })
})

test('seller reviews an after-sale and registers its result once', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  const afterSale = {
    afterSaleId: '901',
    orderId: '701',
    orderNo: 'OX-AF-701',
    orderItemId: '801',
    productId: '42',
    productName: '售后测试商品',
    customerId: '17',
    customerName: '买家17',
    quantity: '1',
    title: '包装损坏',
    description: '外包装破损',
    images: [{ attachmentId: 'att-1', url: '', originalName: 'proof.bin' }],
    status: 'PENDING',
    submittedAt: '2026-12-07T09:00:00',
    result: null as string | null,
    processedAt: null as string | null,
    refund: null,
  }
  let resultRequest: { result: string } | undefined

  await page.route('**/api/admin/after-sales**', async (route) => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/result')) {
      resultRequest = route.request().postDataJSON()
      afterSale.status = 'PROCESSED'
      afterSale.result = resultRequest.result
      afterSale.processedAt = '2026-12-07T10:00:00'
      await route.fulfill(apiResponse(afterSale, '售后结果已登记'))
      return
    }
    if (path.endsWith('/901')) {
      await route.fulfill(apiResponse(afterSale))
      return
    }
    await route.fulfill(apiResponse({
      items: [afterSale],
      page: 1,
      size: 10,
      total: 1,
      pages: 1,
    }))
  })
  await page.route('**/api/after-sale-attachments/att-1/content', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/octet-stream',
      body: 'test attachment',
    }),
  )

  await page.goto('/admin/after-sales')
  const afterSaleRow = page.getByRole('row').filter({ hasText: 'OX-AF-701' })
  await afterSaleRow.getByRole('button', { name: '详情' }).click()
  const detailDialog = page.getByRole('dialog').filter({ hasText: '售后申请详情' })
  await expect(detailDialog.getByText('包装损坏')).toBeVisible()
  const download = page.waitForEvent('download')
  await detailDialog.getByRole('button', { name: '下载：proof.bin' }).click()
  expect((await download).suggestedFilename()).toBe('proof.bin')
  await page.keyboard.press('Escape')
  await expect(detailDialog).toBeHidden()

  await afterSaleRow.getByRole('button', { name: '登记结果' }).click()
  await page.getByRole('button', { name: '确认登记' }).click()

  await expect(afterSaleRow.getByText('已处理')).toBeVisible()
  await expect(afterSaleRow.getByRole('button', { name: '登记结果' })).toHaveCount(0)
  expect(resultRequest).toEqual({ result: 'RETURN_REFUND' })
})
