import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Space, Spin, Tag, Typography } from 'antd'
import { ReloadOutlined } from '@ant-design/icons'
import { getAgentStatus } from '../../api/admin'
import type { AgentAdminStatus } from '../../types/agent'

const FEED_PREVIEW_PATH = '/api/products/agent-feed'
const FEED_PREVIEW_SIZE = 3
const SENSITIVE_FIELD = /(?:key|token|secret|password|credential)/i

function getDiscoveryEndpoint(discovery: Record<string, unknown>, name: string): string | undefined {
  const endpoints = discovery.endpoints
  if (typeof endpoints !== 'object' || endpoints === null || Array.isArray(endpoints)) return undefined
  const endpoint = (endpoints as Record<string, unknown>)[name]
  return typeof endpoint === 'string' && endpoint.trim() ? endpoint : undefined
}

function redactSensitive(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(redactSensitive)
  if (typeof value !== 'object' || value === null) return value

  return Object.fromEntries(
    Object.entries(value).map(([key, child]) => [
      key,
      SENSITIVE_FIELD.test(key) && child != null ? '********' : redactSensitive(child),
    ]),
  )
}

async function loadFeedPreview(): Promise<string> {
  const response = await fetch(`${FEED_PREVIEW_PATH}?page=1&size=${FEED_PREVIEW_SIZE}`, {
    headers: { Accept: 'application/json' },
  })
  const raw = await response.text()
  if (!response.ok) throw new Error(`HTTP ${response.status}`)
  // Stock can exceed Number.MAX_SAFE_INTEGER; quote it so the preview keeps every digit.
  const parsed: unknown = JSON.parse(raw.replace(/("stock"\s*:\s*)(-?\d+)/g, '$1"$2"'))
  return JSON.stringify(parsed, null, 2)
}

/** The server sends UTC; the business runs on Beijing time. */
function formatProbeTime(isoUtc: string) {
  const time = new Date(isoUtc)
  if (Number.isNaN(time.getTime())) return ''
  return time.toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
}

function errorText(error: unknown) {
  return error instanceof Error ? error.message : '未知错误'
}

export default function AgentConfigPage() {
  const [status, setStatus] = useState<AgentAdminStatus>()
  const [statusLoading, setStatusLoading] = useState(true)
  const [statusError, setStatusError] = useState<string>()
  const [feedPreview, setFeedPreview] = useState<string>()
  const [feedLoading, setFeedLoading] = useState(true)
  const [feedError, setFeedError] = useState<string>()

  const load = useCallback(async () => {
    setStatusLoading(true)
    setFeedLoading(true)
    setStatusError(undefined)
    setFeedError(undefined)
    setStatus(undefined)
    setFeedPreview(undefined)

    const [statusResult, feedResult] = await Promise.allSettled([getAgentStatus(), loadFeedPreview()])
    if (statusResult.status === 'fulfilled') setStatus(statusResult.value)
    else setStatusError(errorText(statusResult.reason))
    if (feedResult.status === 'fulfilled') setFeedPreview(feedResult.value)
    else setFeedError(errorText(feedResult.reason))
    setStatusLoading(false)
    setFeedLoading(false)
  }, [])

  useEffect(() => {
    void load()
  }, [load])

  const feedEndpoint = status ? getDiscoveryEndpoint(status.discovery, 'product_feed') : undefined
  const safeDiscovery = status ? redactSensitive(status.discovery) : undefined

  return (
    <main style={{ maxWidth: 960, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <div>
          <Typography.Title level={3}>Agent+ 接入配置</Typography.Title>
          <Typography.Paragraph type="secondary">
            只读视图，数据来自服务端。页面不会读取、保存或展示商户密钥。
          </Typography.Paragraph>
        </div>

        <Card
          title="发现文档"
          extra={(
            <Button icon={<ReloadOutlined />} onClick={() => void load()} loading={statusLoading || feedLoading}>
              刷新
            </Button>
          )}
        >
          <Descriptions column={1} bordered size="small">
            <Descriptions.Item label="发现地址">
              {status
                ? <Typography.Text copyable>{status.discoveryUrl}</Typography.Text>
                : <Typography.Text type="secondary">—</Typography.Text>}
            </Descriptions.Item>
            <Descriptions.Item label="Feed 地址">
              {feedEndpoint
                ? <Typography.Text copyable>{feedEndpoint}</Typography.Text>
                : <Typography.Text type="secondary">发现文档未提供 product_feed</Typography.Text>}
            </Descriptions.Item>
            <Descriptions.Item label="读取状态">
              {statusLoading ? <Spin size="small" /> : statusError
                ? <Tag color="red">失败</Tag>
                : <Tag color="green">已读取</Tag>}
            </Descriptions.Item>
          </Descriptions>
          {statusError && (
            <Alert
              style={{ marginTop: 16 }}
              type="error"
              showIcon
              message="Agent+ 状态读取失败"
              description={`请求 /api/admin/agent/status 失败：${statusError}`}
            />
          )}
          {safeDiscovery !== undefined && (
            <pre style={{ marginTop: 16, padding: 16, overflow: 'auto', background: '#f5f5f5' }}>
              {JSON.stringify(safeDiscovery, null, 2)}
            </pre>
          )}
        </Card>

        <Card title={`Feed JSON 预览（前 ${FEED_PREVIEW_SIZE} 个商品）`}>
          {feedLoading && <Spin size="small" />}
          {feedError && (
            <Alert
              type="error"
              showIcon
              message="Feed 预览读取失败"
              description={`请求 ${FEED_PREVIEW_PATH} 失败：${feedError}`}
            />
          )}
          {feedPreview !== undefined && (
            <pre style={{ margin: 0, padding: 16, overflow: 'auto', background: '#f5f5f5' }}>{feedPreview}</pre>
          )}
        </Card>

        <Card title="平台登记配置与服务端自检">
          {status && (
            <>
              <Descriptions column={1} bordered size="small">
                <Descriptions.Item label="公网基础地址">
                  {status.publicBaseUrl
                    ? <Typography.Text copyable>{status.publicBaseUrl}</Typography.Text>
                    : <Tag color="red">未配置</Tag>}
                </Descriptions.Item>
                <Descriptions.Item label="已开放阶段">阶段 {status.releaseStage}</Descriptions.Item>
                <Descriptions.Item label="商户标识">{status.merchantId}</Descriptions.Item>
                <Descriptions.Item label="商户密钥">
                  {status.merchantKeyConfigured
                    ? <Tag color="green">已配置</Tag>
                    : <Tag color="red">未配置</Tag>}
                  <Typography.Text type="secondary"> 密钥值不会显示</Typography.Text>
                </Descriptions.Item>
                {status.deepseek && (
                  <Descriptions.Item label="DeepSeek 模型">
                    {status.deepseek.configured
                      ? <Tag color="green">已配置</Tag>
                      : <Tag color="red">未配置</Tag>}
                    <Typography.Text type="secondary">
                      {' '}{status.deepseek.provider} / {status.deepseek.model} · 硬超时 {status.deepseek.timeoutMs} ms · 密钥值不会显示
                    </Typography.Text>
                  </Descriptions.Item>
                )}
                <Descriptions.Item label="自检结论">
                  {status.allChecksPassed ? <Tag color="green">全部通过</Tag> : <Tag color="red">有未通过项</Tag>}
                </Descriptions.Item>
                {status.lastProbe && (
                  <Descriptions.Item label="本机网关自检">
                    <Tag color={status.lastProbe.success ? 'green' : 'red'}>{status.lastProbe.success ? '通过' : '未通过'}</Tag>
                    {status.lastProbe.message}
                    <Typography.Text type="secondary">
                      {status.lastProbe.httpStatus === null ? '（无响应）' : `（HTTP ${status.lastProbe.httpStatus}）`}
                      {' '}{formatProbeTime(status.lastProbe.checkedAt)}
                    </Typography.Text>
                  </Descriptions.Item>
                )}
              </Descriptions>
              <Space direction="vertical" size={4} style={{ marginTop: 16 }}>
                {status.checks.map((check) => (
                  <div key={check.code}>
                    <Tag color={check.ok ? 'green' : 'red'}>{check.ok ? '通过' : '未通过'}</Tag>
                    {check.message}
                  </div>
                ))}
              </Space>
              <Typography.Paragraph type="secondary" style={{ marginTop: 16, marginBottom: 0 }}>
                这是服务端按当前配置的实时自检，不是课程平台的“测试连接”结果；平台登记与测试连接在课程平台
                merchant.html 完成。
              </Typography.Paragraph>
            </>
          )}
          {!status && !statusLoading && <Typography.Text type="secondary">状态读取失败，无法显示配置。</Typography.Text>}
          {statusLoading && <Spin size="small" />}
        </Card>
      </Space>
    </main>
  )
}
