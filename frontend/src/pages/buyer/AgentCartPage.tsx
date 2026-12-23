import { useCallback, useEffect, useRef, useState } from 'react'
import { Alert, Button, Card, message, Space, Table, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { createIdempotencyKey, importAgentCart } from '../../api/challengeB'
import { AgentEmpty, AgentError, AgentLoading, useRetryWhenOnline } from '../../components/agent/AgentPageState'

// Set only when the buyer clicks the button on this page while signed out. A link carrying ?import=1 sent by someone
// else must not put anything into a signed-in buyer's cart without a click.
const PENDING_IMPORT = 'agent_cart_pending_import'

interface AgentCartLineItem {
  id: string
  item: {
    id: string
    name: string
    unit_amount: string | number
  }
  quantity: string | number
  totals: { type: string; amount: string | number }[]
}

interface AgentCartPreview {
  id: string
  line_items: AgentCartLineItem[]
  currency: string
  totals: { type: string; amount: string | number }[]
  expires_at?: string
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object'
}

function isDecimalInteger(value: unknown): value is string | number {
  return (typeof value === 'string' && /^\d+$/.test(value))
    || (typeof value === 'number' && Number.isSafeInteger(value) && value >= 0)
}

function isTotals(value: unknown): value is AgentCartPreview['totals'] {
  return Array.isArray(value) && value.every((entry) =>
    isRecord(entry) && typeof entry.type === 'string' && isDecimalInteger(entry.amount))
}

function isCartLineItem(value: unknown): value is AgentCartLineItem {
  return isRecord(value)
    && typeof value.id === 'string'
    && isRecord(value.item)
    && typeof value.item.id === 'string'
    && typeof value.item.name === 'string'
    && isDecimalInteger(value.item.unit_amount)
    && isDecimalInteger(value.quantity)
    && isTotals(value.totals)
}

function isCartPreview(value: unknown): value is AgentCartPreview {
  return isRecord(value)
    && typeof value.id === 'string'
    && typeof value.currency === 'string'
    && Array.isArray(value.line_items)
    && value.line_items.every(isCartLineItem)
    && isTotals(value.totals)
    && (value.expires_at == null || typeof value.expires_at === 'string')
}

function decimalInteger(value: string | number): bigint {
  if (typeof value === 'number' && !Number.isSafeInteger(value)) {
    throw new Error('购物车金额或数量超出安全精度')
  }
  const text = String(value)
  if (!/^\d+$/.test(text)) throw new Error('购物车预览数据格式不正确')
  return BigInt(text)
}

function formatCents(value: string | number) {
  const cents = decimalInteger(value)
  return `¥${cents / 100n}.${String(cents % 100n).padStart(2, '0')}`
}

function formatExpiry(value?: string) {
  if (!value) return '未提供'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '时间格式无效' : date.toLocaleString('zh-CN')
}

const NETWORK_ERROR = '网络异常，未能读取购物车预览，请检查网络连接。'

async function loadCartPreview(cartId: string): Promise<AgentCartPreview> {
  let response: Response
  try {
    response = await fetch(`/api/cart-previews/${encodeURIComponent(cartId)}`, {
      headers: { Accept: 'application/json' },
      cache: 'no-store',
    })
  } catch {
    throw new Error(NETWORK_ERROR)
  }
  const raw = await response.text()
  let body: unknown
  try {
    body = JSON.parse(raw.replace(/("(?:quantity|amount|unit_amount)"\s*:\s*)(-?\d+)/g, '$1"$2"'))
  } catch {
    throw new Error(response.ok ? '购物车预览响应格式不正确' : `请求失败（HTTP ${response.status}）`)
  }

  if (!response.ok) {
    const message = body && typeof body === 'object' && 'message' in body
      && typeof body.message === 'string'
      ? body.message
      : `请求失败（HTTP ${response.status}）`
    throw new Error(message)
  }

  if (!isRecord(body)) throw new Error('购物车预览响应格式不正确')
  if (typeof body.code !== 'number') throw new Error('购物车预览响应格式不正确')
  if (body.code !== 0) {
    throw new Error(typeof body.message === 'string' ? body.message : '购物车预览请求失败')
  }
  if (!isCartPreview(body.data)) {
    throw new Error('购物车预览响应格式不正确')
  }
  return body.data
}

export default function AgentCartPage() {
  const { cartId = '' } = useParams()
  const location = useLocation()
  const navigate = useNavigate()
  const [cart, setCart] = useState<AgentCartPreview>()
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [importError, setImportError] = useState('')
  const [importing, setImporting] = useState(false)
  const [retryCount, setRetryCount] = useState(0)
  const importKey = useRef('')
  const importStarted = useRef(false)
  const retry = useCallback(() => setRetryCount((count) => count + 1), [])
  useRetryWhenOnline(Boolean(error), retry)

  useEffect(() => {
    let active = true
    setLoading(true)
    setError('')

    loadCartPreview(cartId).then((result) => {
      if (active) setCart(result)
    }).catch((caught: unknown) => {
      if (active) setError(caught instanceof Error ? caught.message : '购物车预览加载失败')
    }).finally(() => {
      if (active) setLoading(false)
    })

    return () => { active = false }
  }, [cartId, retryCount])

  const submitImport = async () => {
    if (importStarted.current) return
    importStarted.current = true
    setImporting(true)
    setImportError('')
    // 失败重试沿用同一幂等键：服务端不会把同一次导入重复写入本人 Web 购物车。
    if (!importKey.current) importKey.current = createIdempotencyKey()

    try {
      await importAgentCart(cartId, importKey.current)
      message.success('已导入你的 Web 购物车')
      navigate('/me/cart', { replace: true })
    } catch (caught: unknown) {
      setImportError(caught instanceof Error ? caught.message : '购物车导入请求失败')
      importStarted.current = false
      setImporting(false)
    }
  }

  const importRequested = new URLSearchParams(location.search).get('import') === '1'
  useEffect(() => {
    if (!importRequested || loading || error || !cart || importStarted.current) return
    if (!localStorage.getItem('customer_token') || sessionStorage.getItem(PENDING_IMPORT) !== cartId) return
    sessionStorage.removeItem(PENDING_IMPORT)
    void submitImport()
  }, [cart, cartId, error, importRequested, loading])

  const requestImport = () => {
    if (!localStorage.getItem('customer_token')) {
      sessionStorage.setItem(PENDING_IMPORT, cartId)
      const returnTo = `/cart/${encodeURIComponent(cartId)}?import=1`
      navigate(`/login?returnTo=${encodeURIComponent(returnTo)}`)
      return
    }
    void submitImport()
  }

  const columns: ColumnsType<AgentCartLineItem> = [
    {
      title: '商品',
      dataIndex: ['item', 'name'],
      key: 'name',
      render: (_name: string, line) => (
        <Space direction="vertical" size={0}>
          <Typography.Text>{line.item.name}</Typography.Text>
          <Typography.Text type="secondary">商品编号：{line.item.id}</Typography.Text>
        </Space>
      ),
    },
    {
      title: '单价',
      key: 'unit_amount',
      render: (_value, line) => formatCents(line.item.unit_amount),
    },
    {
      title: '数量',
      dataIndex: 'quantity',
      key: 'quantity',
      render: (value: string | number) => String(decimalInteger(value)),
    },
    {
      title: '小计',
      key: 'subtotal',
      render: (_value, line) => {
        const subtotal = line.totals.find((total) => total.type === 'subtotal')
        return subtotal ? formatCents(subtotal.amount) : '—'
      },
    },
  ]

  const total = cart?.totals.find((amount) => amount.type === 'total')
  const cartGone = /不存在|已取消|已过期|失效/.test(error)

  return (
    <main className="agent-page" style={{ maxWidth: 1000 }} aria-labelledby="agent-cart-preview-title">
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <header>
          <Typography.Title id="agent-cart-preview-title" level={2} style={{ marginBottom: 4 }}>Agent 购物车预览</Typography.Title>
          <Typography.Text type="secondary">预览仅只读；登录后可将商品导入自己的 Web 购物车。</Typography.Text>
        </header>

        {loading ? (
          <AgentLoading label="正在读取购物车预览" />
        ) : error ? (
          <AgentError
            title={cartGone ? '购物车已失效' : '购物车预览加载失败'}
            description={error}
            onRetry={retry}
          />
        ) : cart ? (
          <>
            <Card title={`购物车 ${cart.id}`}>
              <Space direction="vertical" size="middle" style={{ width: '100%' }}>
                <Typography.Text>有效期至：{formatExpiry(cart.expires_at)}</Typography.Text>
                {cart.line_items.length === 0 ? (
                  <AgentEmpty description="购物车中暂无商品" />
                ) : (
                  <Table
                    rowKey="id"
                    columns={columns}
                    dataSource={cart.line_items}
                    pagination={false}
                    scroll={{ x: 600 }}
                  />
                )}
                <Typography.Title level={4} style={{ margin: 0, textAlign: 'right' }}>
                  合计：{total ? formatCents(total.amount) : '—'} {cart.currency}
                </Typography.Title>
                {importError && (
                  <Alert type="error" showIcon role="alert" message="导入没有完成" description={importError} />
                )}
                {importError && (
                  <Typography.Text type="secondary" className="agent-hint" role="status">
                    再次导入会沿用同一个幂等键，服务端只接受一次，不会重复加入购物车。
                  </Typography.Text>
                )}
                {cart.line_items.length > 0 && (
                  <Button type="primary" loading={importing} onClick={requestImport}>
                    {localStorage.getItem('customer_token') ? '导入到我的 Web 购物车' : '登录并导入'}
                  </Button>
                )}
              </Space>
            </Card>
            <Link to="/agent">返回商品 Feed</Link>
          </>
        ) : null}
      </Space>
    </main>
  )
}
