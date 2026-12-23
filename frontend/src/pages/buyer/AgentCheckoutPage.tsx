import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Input, Space, Table, Tag, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { getCheckoutPreview, type CheckoutPreview, type CheckoutPreviewLine } from '../../api/checkoutPreview'
import { ApiError } from '../../api/request'
import { AgentEmpty, AgentError, AgentLoading, useRetryWhenOnline } from '../../components/agent/AgentPageState'

const POLL_MS = 5000

const statusText: Record<CheckoutPreview['status'], { label: string; color: string }> = {
  in_progress: { label: '进行中', color: 'processing' },
  completed: { label: '已下单', color: 'success' },
  canceled: { label: '已取消', color: 'default' },
}

function formatCents(cents: number) {
  return `¥${(cents / 100).toFixed(2)}`
}

export default function AgentCheckoutPage() {
  const { sessionId } = useParams()
  const navigate = useNavigate()
  const [session, setSession] = useState<CheckoutPreview>()
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [attempt, setAttempt] = useState(0)
  const [lookupId, setLookupId] = useState(sessionId ?? '')
  const retry = useCallback(() => setAttempt((count) => count + 1), [])
  useRetryWhenOnline(Boolean(error), retry)

  useEffect(() => {
    setLookupId(sessionId ?? '')
    setSession(undefined)
  }, [sessionId])

  useEffect(() => {
    setError('')
    if (!sessionId) return undefined
    let stopped = false
    let timer: number | undefined

    const load = async () => {
      try {
        const latest = await getCheckoutPreview(sessionId)
        if (stopped) return
        setSession(latest)
        // a finished session never changes again, so only a running one is asked about twice
        if (latest.status === 'in_progress') timer = window.setTimeout(load, POLL_MS)
      } catch (caught: unknown) {
        if (stopped) return
        // stop polling and let the buyer retry, instead of repeating the same error every few seconds
        setError(caught instanceof ApiError && caught.code !== undefined
          ? caught.message
          : '网络异常，未能读取结算会话')
      } finally {
        if (!stopped) setLoading(false)
      }
    }

    setLoading(true)
    void load()
    return () => {
      stopped = true
      window.clearTimeout(timer)
    }
  }, [sessionId, attempt])

  const openSession = useCallback(() => {
    const id = lookupId.trim()
    if (id) navigate(`/agent/checkout/${encodeURIComponent(id)}`)
  }, [lookupId, navigate])

  const columns: ColumnsType<CheckoutPreviewLine> = [
    { title: '商品', dataIndex: 'name', key: 'name' },
    { title: '商品 ID', dataIndex: 'id', key: 'id' },
    { title: '数量', dataIndex: 'quantity', key: 'quantity' },
    { title: '单价', dataIndex: 'unit_price', key: 'unit_price', render: formatCents },
    { title: '小计', dataIndex: 'line_total', key: 'line_total', render: formatCents },
  ]

  const total = session?.totals.find((item) => item.label === 'subtotal')

  return (
    <main className="agent-page" style={{ maxWidth: 1000 }} aria-labelledby="agent-checkout-title">
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <header>
          <Typography.Title id="agent-checkout-title" level={2} style={{ marginBottom: 4 }}>Agent 结算会话</Typography.Title>
          <Typography.Text type="secondary">这里只能查看。修改、下单和取消请回到为你代购的智能体完成。</Typography.Text>
        </header>

        <Card title="打开会话">
          <Space wrap>
            <Input
              aria-label="结算会话 ID"
              placeholder="输入结算会话 ID"
              value={lookupId}
              onChange={(event) => setLookupId(event.target.value)}
              onPressEnter={openSession}
              style={{ width: 300 }}
            />
            <Button onClick={openSession}>查看会话</Button>
          </Space>
        </Card>

        {error && (
          <AgentError title="结算会话读取失败" description={error} onRetry={retry} />
        )}

        {!sessionId ? (
          <Card><AgentEmpty description="请从智能体给出的链接进入，或输入会话 ID" /></Card>
        ) : loading && !session ? (
          <AgentLoading label="正在读取结算会话" />
        ) : session ? (
          <Card
            title="结算明细"
            extra={<Button onClick={retry}>刷新</Button>}
          >
            <Space direction="vertical" size="middle" style={{ width: '100%' }}>
              <Descriptions column={1} size="small">
                <Descriptions.Item label="会话 ID">{session.id}</Descriptions.Item>
                <Descriptions.Item label="状态">
                  <span role="status" aria-live="polite">
                    <Tag color={statusText[session.status].color}>{statusText[session.status].label}</Tag>
                  </span>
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
                合计：{total ? formatCents(total.amount) : '—'}
              </Typography.Title>
              {session.status === 'in_progress' && (
                <Typography.Text type="secondary">每 5 秒自动刷新。价格与库存以下单时为准。</Typography.Text>
              )}
              {session.status === 'completed' && (
                <Alert
                  type="success"
                  showIcon
                  message="订单已生成"
                  description={(
                    <Space direction="vertical">
                      <Typography.Text>请用下单时的手机号登录，查看订单、支付或补充收货地址。</Typography.Text>
                      <Typography.Text type="secondary">
                        同一会话重复完成只会返回同一张订单，不会重复下单。
                      </Typography.Text>
                      <Link to="/me/order-history">查看我的订单</Link>
                    </Space>
                  )}
                />
              )}
              {session.status === 'canceled' && (
                <Alert type="info" showIcon message="该结算会话已取消，未生成订单。" />
              )}
            </Space>
          </Card>
        ) : null}

        <Link to="/agent">返回商品 Feed</Link>
      </Space>
    </main>
  )
}
