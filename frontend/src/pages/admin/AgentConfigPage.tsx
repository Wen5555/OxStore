import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Space, Spin, Tag, Typography } from 'antd'
import { ReloadOutlined } from '@ant-design/icons'

const DISCOVERY_PATH = '/.well-known/acp.json'
const FEED_PATH = '/api/agent/feed'
const SENSITIVE_FIELD = /(?:key|token|secret|password|credential)/i

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function getDiscoveryEndpoint(discovery: unknown, name: string): string | undefined {
  if (!isRecord(discovery)) return undefined
  const endpoints = discovery.endpoints
  if (!isRecord(endpoints)) return undefined
  const endpoint = endpoints[name]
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

export default function AgentConfigPage() {
  const [discovery, setDiscovery] = useState<unknown>()
  const [loadingDiscovery, setLoadingDiscovery] = useState(true)
  const [discoveryError, setDiscoveryError] = useState<string>()

  const discoveryUrl = new URL(DISCOVERY_PATH, window.location.origin).toString()
  const discoveredFeedEndpoint = getDiscoveryEndpoint(discovery, 'product_feed')

  const loadDiscovery = useCallback(async () => {
    setLoadingDiscovery(true)
    setDiscoveryError(undefined)
    setDiscovery(undefined)
    try {
      const response = await fetch(DISCOVERY_PATH, {
        headers: { Accept: 'application/json' },
      })
      if (!response.ok) throw new Error(`HTTP ${response.status}`)

      const payload: unknown = await response.json()
      if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
        throw new Error('响应不是 JSON 对象')
      }
      setDiscovery(payload)
    } catch (error) {
      setDiscovery(undefined)
      setDiscoveryError(error instanceof Error ? error.message : '未知错误')
    } finally {
      setLoadingDiscovery(false)
    }
  }, [])

  useEffect(() => {
    void loadDiscovery()
  }, [loadDiscovery])

  const safeDiscovery = discovery === undefined
    ? undefined
    : redactSensitive(discovery)

  return (
    <main style={{ maxWidth: 960, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <div>
          <Typography.Title level={3}>Agent+ 接入配置</Typography.Title>
          <Typography.Paragraph type="secondary">
            查看发现文档与接入状态。页面不会保存或展示商户密钥。
          </Typography.Paragraph>
        </div>

        <Card
          title="发现文档"
          extra={(
            <Button icon={<ReloadOutlined />} onClick={() => void loadDiscovery()} loading={loadingDiscovery}>
              重新探测
            </Button>
          )}
        >
          <Descriptions column={1} bordered size="small">
            <Descriptions.Item label="发现地址">
              <Typography.Text copyable>{discoveryUrl}</Typography.Text>
            </Descriptions.Item>
            <Descriptions.Item label="Feed 地址">
              {discoveredFeedEndpoint
                ? <Typography.Text copyable>{discoveredFeedEndpoint}</Typography.Text>
                : <Typography.Text type="secondary">
                    发现文档未提供 product_feed（契约默认路径：{FEED_PATH}）
                  </Typography.Text>}
            </Descriptions.Item>
            <Descriptions.Item label="探测状态">
              {loadingDiscovery ? <Spin size="small" /> : discoveryError
                ? <Tag color="red">失败</Tag>
                : <Tag color="green">可读取</Tag>}
            </Descriptions.Item>
          </Descriptions>
          {discoveryError && (
            <Alert
              style={{ marginTop: 16 }}
              type="error"
              showIcon
              message="发现文档读取失败"
              description={`请求 ${discoveryUrl} 失败：${discoveryError}`}
            />
          )}
          {safeDiscovery !== undefined && (
            <pre style={{ marginTop: 16, padding: 16, overflow: 'auto', background: '#f5f5f5' }}>
              {JSON.stringify(safeDiscovery, null, 2)}
            </pre>
          )}
        </Card>

        <Card title="Feed JSON 预览">
          <Alert
            type="info"
            showIcon
            message="等待安全的服务端预览接口"
            description="Feed 使用环境注入的商户凭据鉴权。为避免将密钥暴露给浏览器，此页面暂不直接调用 Feed；待 AG-002/AG-020 服务端依赖合入后接入真实预览。"
          />
        </Card>

        <Card title="平台登记配置与最近探测">
          <Descriptions column={1} bordered size="small">
            <Descriptions.Item label="公网基础地址"><Tag>待 AG-020 状态接口</Tag></Descriptions.Item>
            <Descriptions.Item label="商户凭据">已隐藏；页面不读取密钥</Descriptions.Item>
            <Descriptions.Item label="最近探测结果"><Tag>待后端接口</Tag></Descriptions.Item>
          </Descriptions>
          <Typography.Paragraph type="secondary" style={{ marginTop: 16, marginBottom: 0 }}>
            此处不会用本地假数据代替运行时配置或探测结果。
          </Typography.Paragraph>
        </Card>
      </Space>
    </main>
  )
}
