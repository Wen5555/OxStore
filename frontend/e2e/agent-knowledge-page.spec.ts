import { expect, test, type Route } from '@playwright/test'

type Policy = {
  id: number
  category: string
  title: string
  content: string
  published: boolean
  version: number
  createdAt: string
  updatedAt: string
}

const ok = (data: unknown) => JSON.stringify({ code: 0, message: 'ok', data })

test('卖家可维护五类政策：列表、草稿、版本、新增、编辑、切换发布和删除', async ({ page }) => {
  const calls: { method: string; body?: Record<string, unknown> }[] = []
  let rows: Policy[] = [
    { id: 1, category: 'CUSTOMIZATION', title: '定制规则与工期说明', content: '激光刻字限12个字，增加3个工作日。',
      published: true, version: 2, createdAt: '2026-12-20T02:00:00Z', updatedAt: '2026-12-23T03:00:00Z' },
    { id: 2, category: 'AFTER_SALE', title: '未发布售后草稿', content: '内部草稿不可进入问答。',
      published: false, version: 1, createdAt: '2026-12-21T02:00:00Z', updatedAt: '2026-12-22T03:00:00Z' },
  ]
  await page.addInitScript(() => localStorage.setItem('seller_token', 'seller-token'))
  await page.route('**/api/admin/agent/knowledge**', async (route: Route) => {
    const request = route.request()
    const method = request.method()
    const body = method === 'GET' || method === 'DELETE' ? undefined : request.postDataJSON() as Record<string, unknown>
    calls.push({ method, body })
    if (method === 'GET') {
      await route.fulfill({ status: 200, contentType: 'application/json', body: ok(rows) })
      return
    }
    if (method === 'POST') {
      const next: Policy = {
        id: 3, category: String(body?.category), title: String(body?.title), content: String(body?.content),
        published: Boolean(body?.published), version: 0, createdAt: '2026-12-23T04:00:00Z', updatedAt: '2026-12-23T04:00:00Z',
      }
      rows = [...rows, next]
      await route.fulfill({ status: 200, contentType: 'application/json', body: ok(next) })
      return
    }
    if (method === 'PUT') {
      const id = Number(new URL(request.url()).pathname.split('/').pop())
      const existing = rows.find((row) => row.id === id)!
      const next: Policy = {
        ...existing, title: String(body?.title), content: String(body?.content),
        published: Boolean(body?.published), version: existing.version + 1, updatedAt: '2026-12-23T05:00:00Z',
      }
      rows = rows.map((row) => (row.id === id ? next : row))
      await route.fulfill({ status: 200, contentType: 'application/json', body: ok(next) })
      return
    }
    if (method === 'DELETE') {
      const id = Number(new URL(request.url()).pathname.split('/').pop())
      rows = rows.filter((row) => row.id !== id)
      await route.fulfill({ status: 200, contentType: 'application/json', body: ok({ id }) })
    }
  })

  await page.goto('/admin/agent-knowledge')
  await expect(page.getByRole('heading', { name: 'Agent 知识库' })).toBeVisible()
  await expect(page.getByText('定制规则与工期说明')).toBeVisible()
  await expect(page.getByText('未发布售后草稿')).toBeVisible()
  await expect(page.getByText('v2')).toBeVisible()
  await expect(page.getByRole('table').getByText('已发布', { exact: true })).toBeVisible()
  await expect(page.getByRole('table').getByText('草稿', { exact: true })).toBeVisible()

  await page.getByRole('button', { name: '新增政策' }).click()
  await page.getByLabel('政策分类').selectOption('MATERIAL_CRAFT')
  await page.getByLabel('政策标题').fill('材质与工艺说明')
  await page.getByLabel('政策正文').fill('景德镇高温白瓷，手工拉坯。')
  await page.getByRole('switch', { name: '发布状态' }).click()
  await page.getByRole('button', { name: '保存' }).click()
  await expect(page.getByText('材质与工艺说明')).toBeVisible()
  expect(calls.find((call) => call.method === 'POST')?.body).toMatchObject({
    category: 'MATERIAL_CRAFT', title: '材质与工艺说明', content: '景德镇高温白瓷，手工拉坯。', published: true,
  })

  const customRow = page.getByRole('row').filter({ hasText: '定制规则与工期说明' })
  await customRow.getByRole('button', { name: '编辑' }).click()
  await page.getByLabel('政策正文').fill('激光刻字限12个中文字符或20个英文字符，增加3个工作日。')
  await page.getByRole('button', { name: '保存' }).click()
  await expect(customRow.getByText('v3')).toBeVisible()
  expect(calls.filter((call) => call.method === 'PUT')[0].body).toMatchObject({
    title: '定制规则与工期说明',
    content: '激光刻字限12个中文字符或20个英文字符，增加3个工作日。',
    published: true,
  })

  await customRow.getByRole('button', { name: '下线' }).click()
  await expect(customRow.getByText('草稿', { exact: true })).toBeVisible()
  expect(calls.filter((call) => call.method === 'PUT')[1].body).toMatchObject({
    title: '定制规则与工期说明', published: false,
  })

  await page.getByRole('row').filter({ hasText: '材质与工艺说明' }).getByRole('button', { name: '删除' }).click()
  await page.getByRole('button', { name: '确定删除' }).click()
  await expect(page.getByText('材质与工艺说明')).toHaveCount(0)
  expect(calls.filter((call) => call.method === 'DELETE')).toHaveLength(1)
})
