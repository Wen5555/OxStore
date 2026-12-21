import { useEffect, useState } from 'react'
import { Alert, Button, Card, Empty, Pagination, Space, Spin, Tag, Typography } from 'antd'
import { Link } from 'react-router-dom'
import type { AgentFeedProduct, AgentFeedResponse } from '../../types/agent'

const DEFAULT_PAGE_SIZE = 50
const CUSTOMIZATION_HINT = '需回 Web 端下单'

/**
 * Public, read-only preview of the Agent Feed. It has the same body as the keyed `/api/agent/feed`, but needs no
 * credential: the merchant API key is a server-side secret and must never be shipped to (or typed into) a browser.
 */
const FEED_PREVIEW_PATH = '/api/products/agent-feed'

async function loadFeedPreview(page: number, size: number): Promise<AgentFeedResponse<AgentFeedProduct>> {
  const response = await fetch(`${FEED_PREVIEW_PATH}?page=${page}&size=${size}`, {
    headers: { Accept: 'application/json' },
  })
  const raw = await response.text()
  if (!response.ok) {
    let reason = `HTTP ${response.status}`
    try {
      const body: unknown = JSON.parse(raw)
      if (body && typeof body === 'object' && 'message' in body && typeof body.message === 'string' && body.message) {
        reason = body.message
      }
    } catch { /* not JSON: keep the HTTP status */ }
    throw new Error(reason)
  }
  // Stock may exceed Number.MAX_SAFE_INTEGER; quote it before parsing so it keeps every digit.
  const parsed: unknown = JSON.parse(raw.replace(/("stock"\s*:\s*)(-?\d+)/g, '$1"$2"'))
  if (!parsed || typeof parsed !== 'object' || !Array.isArray((parsed as { products?: unknown }).products)) {
    throw new Error('商品 Feed 响应格式不正确')
  }
  return parsed as AgentFeedResponse<AgentFeedProduct>
}

function formatCents(cents: number) {
  const sign = cents < 0 ? '-' : ''
  const absolute = Math.abs(cents)
  return `${sign}¥${Math.floor(absolute / 100)}.${String(absolute % 100).padStart(2, '0')}`
}

function isCustomizationProduct(product: AgentFeedProduct) {
  return product.description.includes(CUSTOMIZATION_HINT)
}

export default function AgentFeedPage() {
  const [page, setPage] = useState(1)
  const [loading, setLoading] = useState(true)
  const [result, setResult] = useState<AgentFeedResponse<AgentFeedProduct>>()
  const [error, setError] = useState('')
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    setLoading(true)
    setError('')

    loadFeedPreview(page, DEFAULT_PAGE_SIZE).then((data) => {
      if (active) setResult(data)
    }).catch((caught) => {
      if (active) setError(caught instanceof Error ? caught.message : '商品 Feed 加载失败')
    }).finally(() => {
      if (active) setLoading(false)
    })

    return () => { active = false }
  }, [page, retryCount])

  return (
    <main style={{ maxWidth: 1200, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <header>
          <Typography.Title level={2} style={{ marginBottom: 4 }}>Agent 商品 Feed</Typography.Title>
          <Typography.Text type="secondary">平台同步商品，默认每页 50 项。</Typography.Text>
        </header>

        {error && (
          <Alert
            type="error"
            showIcon
            message="商品 Feed 加载失败"
            description={error}
            action={<Button onClick={() => setRetryCount((count) => count + 1)}>重试</Button>}
          />
        )}

        {loading ? (
          <div style={{ padding: 64, textAlign: 'center' }}><Spin size="large" /></div>
        ) : !error && (!result || result.products.length === 0) ? (
          <Card><Empty description="当前页暂无在售商品" /></Card>
        ) : !error && result ? (
          <>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(230px, 1fr))', gap: 16 }}>
              {result.products.map((product) => {
                const customization = isCustomizationProduct(product)
                const image = product.images.find((url) => /^https:\/\//.test(url)) || product.images[0]
                return (
                  <Card
                    key={product.id}
                    hoverable
                    cover={image ? (
                      <img src={image} alt={product.name} style={{ height: 200, objectFit: 'contain', background: '#fafafa' }} />
                    ) : undefined}
                    actions={[
                      <Link key="detail" to={`/products/${encodeURIComponent(product.id)}`}>查看商品详情</Link>,
                    ]}
                  >
                    <Card.Meta
                      title={product.name}
                      description={product.category || '未分类'}
                    />
                    <Space direction="vertical" size={6} style={{ marginTop: 12 }}>
                      <Typography.Title level={4} style={{ color: '#cf1322', margin: 0 }}>
                        {formatCents(product.price).trim()}
                      </Typography.Title>
                      <Typography.Text type="secondary">SKU：{product.sku}</Typography.Text>
                      {Object.entries(product.attributes ?? {}).length > 0 && (
                        <Space size={4} wrap>
                          {Object.entries(product.attributes).map(([name, value]) => (
                            <Tag key={name}>{name}：{value}</Tag>
                          ))}
                        </Space>
                      )}
                      <Typography.Text>库存：{String(product.stock)}</Typography.Text>
                      {customization && (
                        <Tag
                          color="gold"
                          style={{
                            boxSizing: 'border-box',
                            height: 'auto',
                            maxWidth: '100%',
                            overflowWrap: 'anywhere',
                            whiteSpace: 'normal',
                          }}
                        >
                          {CUSTOMIZATION_HINT}
                        </Tag>
                      )}
                    </Space>
                  </Card>
                )
              })}
            </div>
            <Pagination
              current={result.page || page}
              pageSize={result.size || DEFAULT_PAGE_SIZE}
              total={result.total}
              showSizeChanger={false}
              onChange={(nextPage) => setPage(nextPage)}
            />
          </>
        ) : null}
      </Space>
    </main>
  )
}
