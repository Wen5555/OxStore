import { useCallback, useEffect, useRef, useState } from 'react'
import { Alert, AutoComplete, Button, Card, Input, Popconfirm, Space, Table, Tag, Typography } from 'antd'
import { DeleteOutlined, PlusOutlined } from '@ant-design/icons'
import { useSearchParams } from 'react-router-dom'
import {
  cancelSellerAgentCart, createSellerAgentCart, getSellerAgentCart, isCartDraft, replaceSellerAgentCart,
  type CartLineDraft, type SellerAgentCart, type SellerAgentCartLine,
} from '../../api/agentCart'

interface FeedProduct {
  id: string
  name: string
}

const emptyLine = (): CartLineDraft => ({ id: '', quantity: '1' })
const toDraft = (cart: SellerAgentCart): CartLineDraft[] =>
  cart.line_items.map((line) => ({ id: line.item.id, quantity: line.quantity }))

function formatCents(value?: string) {
  if (value === undefined || !/^\d+$/.test(value)) return '—'
  const cents = BigInt(value)
  return `¥${cents / 100n}.${String(cents % 100n).padStart(2, '0')}`
}

function formatTime(value?: string) {
  if (!value) return '不过期'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '时间格式无效' : date.toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
}

const amountOf = (totals: { type: string; amount: string }[], type: string) => totals.find((t) => t.type === type)?.amount

function LineEditor({ name, lines, products, disabled, onChange }: {
  name: string
  lines: CartLineDraft[]
  products: FeedProduct[]
  disabled: boolean
  onChange: (lines: CartLineDraft[]) => void
}) {
  const update = (index: number, patch: Partial<CartLineDraft>) =>
    onChange(lines.map((line, i) => (i === index ? { ...line, ...patch } : line)))
  const options = products.map((product) => ({ value: product.id, label: `${product.id} · ${product.name}` }))

  return (
    <Space direction="vertical" style={{ width: '100%' }}>
      {lines.map((line, index) => (
        <Space key={index} wrap>
          <AutoComplete
            aria-label={`${name}商品ID ${index + 1}`}
            style={{ width: 260 }}
            placeholder="商品 ID（可从列表选）"
            options={options}
            value={line.id}
            disabled={disabled}
            onChange={(value: string) => update(index, { id: value.trim() })}
          />
          <Input
            aria-label={`${name}数量 ${index + 1}`}
            style={{ width: 180 }}
            inputMode="numeric"
            placeholder="数量"
            value={line.quantity}
            disabled={disabled}
            onChange={(event) => update(index, { quantity: event.target.value.trim() })}
          />
          <Button
            aria-label={`${name}删除行 ${index + 1}`}
            icon={<DeleteOutlined />}
            disabled={disabled}
            onClick={() => onChange(lines.filter((_, i) => i !== index))}
          />
        </Space>
      ))}
      <Button icon={<PlusOutlined />} disabled={disabled} onClick={() => onChange([...lines, emptyLine()])}>添加商品</Button>
    </Space>
  )
}

export default function AgentCartConsolePage() {
  const [params, setParams] = useSearchParams()
  const [products, setProducts] = useState<FeedProduct[]>([])
  const [newLines, setNewLines] = useState<CartLineDraft[]>([emptyLine()])
  const [lookup, setLookup] = useState(params.get('cart') ?? '')
  const [cart, setCart] = useState<SellerAgentCart>()
  const [draft, setDraft] = useState<CartLineDraft[]>([])
  const [canceled, setCanceled] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [status, setStatus] = useState('')
  const restored = useRef(false)
  const inFlight = useRef(false)

  const show = useCallback((next: SellerAgentCart, isCanceled = false) => {
    setCart(next)
    setDraft(toDraft(next))
    setCanceled(isCanceled)
    setLookup(next.id)
    setParams({ cart: next.id }, { replace: true })
  }, [setParams])

  /**
   * A refused request leaves what is on screen untouched; only the message changes.
   * A second click while a request is still in flight is ignored so the same cart is never created twice.
   */
  const run = useCallback(async (action: () => Promise<void>) => {
    if (inFlight.current) return
    inFlight.current = true
    setBusy(true)
    setError('')
    try {
      await action()
      setStatus('请求已完成')
    } catch (caught: unknown) {
      const text = caught instanceof Error ? caught.message : '请求没有完成'
      setError(/网络错误|network/i.test(text) ? '网络异常，请检查网络连接后重试；当前展示保持不变。' : text)
      setStatus('请求未完成，原有购物车展示保持不变')
    } finally {
      inFlight.current = false
      setBusy(false)
    }
  }, [])

  useEffect(() => {
    let active = true
    fetch('/api/products/agent-feed?page=1&size=100', { headers: { Accept: 'application/json' } })
      .then((response) => (response.ok ? response.json() : { products: [] }))
      .then((body: { products?: FeedProduct[] }) => {
        if (active) setProducts((body.products ?? []).map((p) => ({ id: String(p.id), name: p.name })))
      })
      .catch(() => undefined) // the picker is a convenience: an id can still be typed
    return () => { active = false }
  }, [])

  useEffect(() => {
    const id = params.get('cart')
    if (!id || restored.current) return
    restored.current = true
    void run(async () => show(await getSellerAgentCart(id)))
  }, [params, run, show])

  const load = () => run(async () => {
    const id = lookup.trim()
    const next = await getSellerAgentCart(id)
    show(next)
  })

  const columns = [
    { title: '商品', key: 'name', render: (_: unknown, line: SellerAgentCartLine) => `${line.item.name}（${line.item.id}）` },
    { title: '单价', key: 'price', render: (_: unknown, line: SellerAgentCartLine) => formatCents(line.item.unit_amount) },
    { title: '数量', dataIndex: 'quantity', key: 'quantity' },
    { title: '小计', key: 'subtotal', render: (_: unknown, line: SellerAgentCartLine) => formatCents(amountOf(line.totals, 'subtotal')) },
  ]

  return (
    <main className="agent-page" style={{ maxWidth: 1000 }} aria-labelledby="agent-cart-console-title" aria-busy={busy}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <header>
          <Typography.Title id="agent-cart-console-title" level={2} style={{ marginBottom: 4 }}>Agent 购物车</Typography.Title>
          <Typography.Text type="secondary">
            以卖家身份演示平台购物车：实时估价，不扣库存、不建订单。商户密钥只保存在服务器上。
          </Typography.Text>
        </header>

        <Typography.Text className="agent-visually-hidden" role="status" aria-live="polite">
          {busy ? '正在提交请求' : status}
        </Typography.Text>

        {error && <Alert type="error" showIcon role="alert" message="请求没有完成" description={error} />}

        <Card title="新建购物车">
          <Space direction="vertical" style={{ width: '100%' }}>
            <LineEditor name="新建" lines={newLines} products={products} disabled={busy} onChange={setNewLines} />
            <Button
              type="primary"
              loading={busy}
              disabled={busy || newLines.length === 0 || !isCartDraft(newLines)}
              onClick={() => run(async () => {
                show(await createSellerAgentCart(newLines))
                setNewLines([emptyLine()])
              })}
            >
              创建购物车
            </Button>
            <Typography.Text type="secondary" className="agent-hint">
              提交中重复点击会被忽略，不会重复创建购物车。
            </Typography.Text>
          </Space>
        </Card>

        <Card title="按编号查询">
          <Space wrap>
            <Input aria-label="购物车编号" style={{ width: 360 }} placeholder="cart_..." value={lookup}
              onChange={(event) => setLookup(event.target.value)} />
            <Button disabled={busy || !lookup.trim()} onClick={load}>查询 / 刷新估价</Button>
          </Space>
        </Card>

        {cart && (
          <Card
            title={<Space>{`购物车 ${cart.id}`}{canceled ? <Tag color="red">已取消</Tag> : <Tag color="green">进行中</Tag>}</Space>}
          >
            <Space direction="vertical" size="middle" style={{ width: '100%' }}>
              {!canceled && <Typography.Text>有效期至：{formatTime(cart.expires_at)}（保存修改后续期 24 小时）</Typography.Text>}
              {canceled && <Alert type="info" showIcon message="下面是取消时的最终快照，该购物车不能再访问或修改。" />}
              <Table rowKey="id" columns={columns} dataSource={cart.line_items} pagination={false} scroll={{ x: 600 }} />
              <Typography.Title level={4} style={{ margin: 0, textAlign: 'right' }}>
                合计：{formatCents(amountOf(cart.totals, 'total'))} {cart.currency}
              </Typography.Title>
              {!canceled && (
                <>
                  <Typography.Paragraph style={{ marginBottom: 0 }}>
                    买家接续链接：<Typography.Text copyable>{cart.continue_url}</Typography.Text>
                  </Typography.Paragraph>
                  <Typography.Title level={5} style={{ margin: 0 }}>修改商品（整车替换）</Typography.Title>
                  <LineEditor name="修改" lines={draft} products={products} disabled={busy} onChange={setDraft} />
                  <Space wrap>
                    <Button type="primary" disabled={busy || !isCartDraft(draft)}
                      onClick={() => run(async () => show(await replaceSellerAgentCart(cart.id, draft)))}>
                      保存修改
                    </Button>
                    <Button disabled={busy} onClick={() => run(async () => show(await replaceSellerAgentCart(cart.id, [])))}>
                      清空购物车
                    </Button>
                    <Popconfirm title="取消后不能恢复，确定取消？" okText="确定取消" cancelText="先不取消"
                      onConfirm={() => run(async () => show(await cancelSellerAgentCart(cart.id), true))}>
                      <Button danger disabled={busy}>取消购物车</Button>
                    </Popconfirm>
                  </Space>
                </>
              )}
            </Space>
          </Card>
        )}
      </Space>
    </main>
  )
}
