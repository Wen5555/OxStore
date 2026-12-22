import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Empty, Input, InputNumber, message, Space, Spin, Table, Tag, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { Link, useNavigate, useParams } from 'react-router-dom'

type CheckoutStatus = 'in_progress' | 'completed' | 'canceled'

interface CheckoutLine {
  id: string
  name: string
  quantity: string
  unit_price: string
  line_total: string
}

interface CheckoutLink {
  rel: string
  href: string
}

interface MockCheckoutSession {
  id: string
  status: CheckoutStatus
  currency: string
  line_items: CheckoutLine[]
  totals: { label: string; amount: string }[]
  messages: unknown[]
  links: CheckoutLink[]
  order?: { id: string; checkout_session_id: string; permalink_url: string }
}

const STORAGE_PREFIX = 'agent_checkout_mock:'
const DEMO_PRODUCT = { id: '1001', name: '演示商品（Mock）', unitPrice: '12900' }

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object'
}

function isCheckoutLine(value: unknown): value is CheckoutLine {
  return isRecord(value)
    && typeof value.id === 'string'
    && typeof value.name === 'string'
    && typeof value.quantity === 'string'
    && typeof value.unit_price === 'string'
    && typeof value.line_total === 'string'
}

function isCheckoutTotal(value: unknown): value is { label: string; amount: string } {
  return isRecord(value) && typeof value.label === 'string' && typeof value.amount === 'string'
}

function isCheckoutLink(value: unknown): value is CheckoutLink {
  return isRecord(value) && typeof value.rel === 'string' && typeof value.href === 'string'
}

function isCheckoutStatus(value: unknown): value is CheckoutStatus {
  return value === 'in_progress' || value === 'completed' || value === 'canceled'
}

function formatCents(value: string) {
  if (!/^\d+$/.test(value)) return '金额格式无效'
  const cents = BigInt(value)
  return `¥${cents / 100n}.${String(cents % 100n).padStart(2, '0')}`
}

function makeSession(id: string, quantity = 1): MockCheckoutSession {
  const lineTotal = BigInt(DEMO_PRODUCT.unitPrice) * BigInt(quantity)
  const href = `/agent/checkout/${encodeURIComponent(id)}`
  return {
    id,
    status: 'in_progress',
    currency: 'CNY',
    line_items: [{
      id: DEMO_PRODUCT.id,
      name: DEMO_PRODUCT.name,
      quantity: String(quantity),
      unit_price: DEMO_PRODUCT.unitPrice,
      line_total: lineTotal.toString(),
    }],
    totals: [{ label: 'subtotal', amount: lineTotal.toString() }],
    messages: ['此为前端 Mock 展示数据，不代表真实商品或服务端状态。'],
    links: [
      { rel: 'self', href },
      { rel: 'complete', href: `/checkout_sessions/${encodeURIComponent(id)}/complete` },
      { rel: 'continue', href: '/agent' },
    ],
  }
}

function readStoredSession(id: string): MockCheckoutSession {
  const raw = sessionStorage.getItem(`${STORAGE_PREFIX}${id}`)
  if (!raw) throw new Error(`本地 Mock 会话 ${id} 不存在。可创建新的演示会话。`)

  const value: unknown = JSON.parse(raw)
  if (!isRecord(value)
    || value.id !== id
    || !isCheckoutStatus(value.status)
    || typeof value.currency !== 'string'
    || !Array.isArray(value.line_items) || !value.line_items.every(isCheckoutLine)
    || !Array.isArray(value.totals) || !value.totals.every(isCheckoutTotal)
    || !Array.isArray(value.messages)
    || !Array.isArray(value.links) || !value.links.every(isCheckoutLink)) {
    throw new Error('本地 Mock 会话数据格式无效。')
  }
  let order: MockCheckoutSession['order']
  if (value.order !== undefined) {
    if (!isRecord(value.order)
      || typeof value.order.id !== 'string'
      || typeof value.order.checkout_session_id !== 'string'
      || typeof value.order.permalink_url !== 'string') {
      throw new Error('本地 Mock 订单链接格式无效。')
    }
    order = {
      id: value.order.id,
      checkout_session_id: value.order.checkout_session_id,
      permalink_url: value.order.permalink_url,
    }
  }
  return {
    id: value.id,
    status: value.status,
    currency: value.currency,
    line_items: value.line_items,
    totals: value.totals,
    messages: value.messages,
    links: value.links,
    ...(order ? { order } : {}),
  }
}

function saveSession(session: MockCheckoutSession) {
  sessionStorage.setItem(`${STORAGE_PREFIX}${session.id}`, JSON.stringify(session))
  return session
}

function createMockSession() {
  const id = `cs_mock_${globalThis.crypto?.randomUUID?.() ?? `${Date.now()}_${Math.random().toString(16).slice(2)}`}`
  return saveSession(makeSession(id))
}

function updateMockQuantity(session: MockCheckoutSession, quantity: number) {
  if (session.status !== 'in_progress') throw new Error('结算会话已结束，不能再更新。')
  if (!Number.isSafeInteger(quantity) || quantity <= 0) throw new Error('数量必须为正整数。')
  const lineTotal = BigInt(DEMO_PRODUCT.unitPrice) * BigInt(quantity)
  const updated = {
    ...session,
    line_items: [{
      ...session.line_items[0],
      quantity: String(quantity),
      line_total: lineTotal.toString(),
    }],
    totals: [{ label: 'subtotal', amount: lineTotal.toString() }],
  }
  return saveSession(updated)
}

function setMockTerminalStatus(session: MockCheckoutSession, status: 'completed' | 'canceled') {
  if (session.status !== 'in_progress') throw new Error('终态会话不可再次修改。')
  const updated = {
    ...session,
    status,
    links: session.links.filter((link) => link.rel !== 'complete'),
    ...(status === 'completed' ? {
      order: {
        id: `ORD-${session.id.slice(-8)}`,
        checkout_session_id: session.id,
        permalink_url: `/me/order-history`,
      },
    } : {}),
  }
  return saveSession(updated)
}

export default function AgentCheckoutPage() {
  const { sessionId } = useParams()
  const navigate = useNavigate()
  const [session, setSession] = useState<MockCheckoutSession>()
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [retryCount, setRetryCount] = useState(0)
  const [quantity, setQuantity] = useState<number>(1)
  const [lookupId, setLookupId] = useState(sessionId ?? '')

  const loadSession = useCallback(() => {
    if (!sessionId) {
      setSession(undefined)
      setError('')
      setLoading(false)
      return
    }

    setLoading(true)
    setError('')
    try {
      const loaded = readStoredSession(sessionId)
      setSession(loaded)
      setQuantity(Number(loaded.line_items[0]?.quantity ?? 1))
    } catch (caught: unknown) {
      setError(caught instanceof Error ? caught.message : '结算会话加载失败')
    } finally {
      setLoading(false)
    }
  }, [sessionId])

  useEffect(() => {
    setLookupId(sessionId ?? '')
    loadSession()
  }, [loadSession, retryCount, sessionId])

  useEffect(() => {
    if (!sessionId) return
    const timer = window.setInterval(loadSession, 5000)
    return () => window.clearInterval(timer)
  }, [loadSession, sessionId])

  const openSession = () => {
    const id = lookupId.trim()
    if (id) navigate(`/agent/checkout/${encodeURIComponent(id)}`)
  }

  const updateQuantity = () => {
    if (!session) return
    try {
      setSession(updateMockQuantity(session, quantity))
      message.success('Mock 会话已全量更新；未调用服务端，也未改变库存。')
    } catch (caught: unknown) {
      setError(caught instanceof Error ? caught.message : '会话更新失败')
    }
  }

  const setTerminal = (status: 'completed' | 'canceled') => {
    if (!session) return
    try {
      setSession(setMockTerminalStatus(session, status))
      message.success(`已模拟会话终态：${status}`)
    } catch (caught: unknown) {
      setError(caught instanceof Error ? caught.message : '会话状态更新失败')
    }
  }

  const columns: ColumnsType<CheckoutLine> = [
    { title: '商品', dataIndex: 'name', key: 'name' },
    { title: '商品 ID', dataIndex: 'id', key: 'id' },
    { title: '数量', dataIndex: 'quantity', key: 'quantity' },
    { title: '权威单价', dataIndex: 'unit_price', key: 'unit_price', render: (value: string) => formatCents(value) },
    { title: '行金额', dataIndex: 'line_total', key: 'line_total', render: (value: string) => formatCents(value) },
  ]

  const total = session?.totals.find((item) => item.label === 'subtotal')

  return (
    <main style={{ maxWidth: 1000, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <header>
          <Typography.Title level={2} style={{ marginBottom: 4 }}>Agent 结算会话</Typography.Title>
          <Typography.Text type="secondary">AG-028 前端契约演示：权威快照、状态查询与商城接续链接。</Typography.Text>
        </header>

        <Alert
          type="warning"
          showIcon
          message="Mock 模式 — 不会调用真实 Checkout API"
          description="会话与金额保存在当前浏览器标签页的 sessionStorage。演示数据不是服务端权威价格，不创建订单、不扣减库存；商户 Bearer 密钥不会进入浏览器。"
        />

        <Card title="打开或创建会话">
          <Space wrap>
            <Input
              aria-label="结算会话 ID"
              placeholder="输入本地 Mock 会话 ID"
              value={lookupId}
              onChange={(event) => setLookupId(event.target.value)}
              onPressEnter={openSession}
              style={{ width: 300 }}
            />
            <Button onClick={openSession}>查看会话</Button>
            <Button type="primary" onClick={() => {
              const created = createMockSession()
              navigate(`/agent/checkout/${encodeURIComponent(created.id)}`)
            }}>
              创建演示会话
            </Button>
          </Space>
        </Card>

        {error && (
          <Alert
            type="error"
            showIcon
            message="会话操作失败"
            description={error}
            action={<Button onClick={() => setRetryCount((count) => count + 1)}>重试</Button>}
          />
        )}

        {loading ? (
          <div style={{ padding: 48, textAlign: 'center' }}><Spin size="large" /></div>
        ) : !sessionId ? (
          <Card><Empty description="创建演示会话，或输入会话 ID 查看已有 Mock 快照" /></Card>
        ) : !error && session ? (
          <>
            <Card title="结算权威快照（Mock）">
              <Space direction="vertical" size="middle" style={{ width: '100%' }}>
                <Descriptions column={1} size="small">
                  <Descriptions.Item label="会话 ID">{session.id}</Descriptions.Item>
                  <Descriptions.Item label="状态">
                    <Tag color={session.status === 'in_progress' ? 'processing' : 'default'}>{session.status}</Tag>
                  </Descriptions.Item>
                  <Descriptions.Item label="币种">{session.currency}</Descriptions.Item>
                </Descriptions>
                <Table
                  rowKey="id"
                  columns={columns}
                  dataSource={session.line_items}
                  pagination={false}
                  scroll={{ x: 650 }}
                />
                <Typography.Title level={4} style={{ margin: 0, textAlign: 'right' }}>
                  合计：{total ? formatCents(total.amount) : '—'} {session.currency}
                </Typography.Title>
                {session.messages.map((item, index) => (
                  <Alert
                    key={index}
                    type="info"
                    showIcon
                    message={typeof item === 'string' ? item : JSON.stringify(item)}
                  />
                ))}
                <Space wrap>
                  <InputNumber
                    aria-label="商品数量"
                    min={1}
                    precision={0}
                    disabled={session.status !== 'in_progress'}
                    value={quantity}
                    onChange={(value) => setQuantity(value ?? 1)}
                  />
                  <Button disabled={session.status !== 'in_progress'} onClick={updateQuantity}>
                    全量更新明细
                  </Button>
                  <Button onClick={() => setRetryCount((count) => count + 1)}>立即查询</Button>
                  <Button disabled={session.status !== 'in_progress'} onClick={() => setTerminal('completed')}>
                    模拟完成（Mock）
                  </Button>
                  <Button disabled={session.status !== 'in_progress'} onClick={() => setTerminal('canceled')}>
                    模拟取消（Mock）
                  </Button>
                </Space>
                <Typography.Text type="secondary">进行中会话每 5 秒自动查询一次本地 Mock 快照。更新、查询均不改变库存。</Typography.Text>
              </Space>
            </Card>

            <Card title="会话与商城接续链接">
              <Space direction="vertical" style={{ width: '100%' }}>
                {session.links.map((link) => (
                  <Typography.Text key={`${link.rel}:${link.href}`}>
                    <Typography.Text strong>{link.rel}：</Typography.Text>
                    {link.rel === 'continue'
                      ? <Link to={link.href}>返回商品 Feed</Link>
                      : <Typography.Text code>{link.href}</Typography.Text>}
                  </Typography.Text>
                ))}
                {session.order && (
                  <Alert
                    type="success"
                    showIcon
                    message={`Mock 订单 ${session.order.id}`}
                    description={(
                      <Space direction="vertical">
                        <Typography.Text>permalink_url：<Link to={session.order.permalink_url}>回商城查看订单</Link></Typography.Text>
                        <Typography.Text type="secondary">真实订单链接只会由服务端 complete 响应提供；此链接为 Mock 示例。</Typography.Text>
                      </Space>
                    )}
                  />
                )}
              </Space>
            </Card>
          </>
        ) : null}

        <Link to="/agent">返回商品 Feed</Link>
      </Space>
    </main>
  )
}
