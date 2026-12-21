import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Space, Spin, Tag, Typography } from 'antd'
import { ReloadOutlined } from '@ant-design/icons'
import { getAdminAgentStatus, getAgentFeedPreview, type AdminAgentStatus } from '../../api/admin'

const DISCOVERY_PATH = '/.well-known/acp.json'
const SENSITIVE_FIELD = /(?:key|token|secret|password|credential|authorization)/i

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function getDiscoveryEndpoint(discovery: unknown, name: string): string | undefined {
  if (!isRecord(discovery) || !isRecord(discovery.endpoints)) return undefined
  const endpoint = discovery.endpoints[name]
  return typeof endpoint === 'string' && endpoint.trim() ? endpoint : undefined
}

function redactSensitive(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(redactSensitive)
  if (!isRecord(value)) return value

  return Object.fromEntries(
    Object.entries(value).map(([key, child]) => [
      key,
      SENSITIVE_FIELD.test(key) && child != null ? '[已隐藏]' : redactSensitive(child),
    ]),
  )
}

function formatJson(value: unknown) {
  return JSON.stringify(redactSensitive(value), null, 2)
}

function errorText(error: unknown) {
  return error instanceof Error ? error.message : '未知错误'
}

export default function AgentConfigPage() {
  const [status, setStatus] = useState<AdminAgentStatus>()
  const [loadingStatus, setLoadingStatus] = useState(true)
  const [statusError, setStatusError] = useState<string>()
  const [feed, setFeed] = useState<unknown>()
  const [loadingFeed, setLoadingFeed] = useState(true)
  const [feedError, setFeedError] = useState<string>()

  const loadStatus = useCallback(async () => {
    setLoadingStatus(true)
    setStatusError(undefined)
    setStatus(undefined)
    try {
      setStatus(await getAdminAgentStatus())
    } catch (error) {
      setStatusError(errorText(error))
    } finally {
      setLoadingStatus(false)
    }
  }, [])

  const loadFeed = useCallback(async () => {
    setLoadingFeed(true)
    setFeedError(undefined)
    setFeed(undefined)
    try {
      setFeed(await getAgentFeedPreview())
    } catch (error) {
      setFeedError(errorText(error))
    } finally {
      setLoadingFeed(false)
    }
  }, [])

  const reload = () => {
    void loadStatus()
    void loadFeed()
  }

  useEffect(() => {
    reload()
  }, [loadFeed, loadStatus])

  const discoveredFeedEndpoint = getDiscoveryEndpoint(status?.discovery, 'product_feed')
  const discoveryUrl = status?.publicBaseUrl
    ? `${status.publicBaseUrl.replace(/\/+$/, '')}${DISCOVERY_PATH}`
    : undefined

  return (
    <main style={{ maxWidth: 960, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <div>
          <Typography.Title level={3}>Agent+ 接入配置</Typography.Title>
          <Typography.Paragraph type="secondary">
            查看服务端发现文档、接入配置和最近探测结果。商户密钥不会发送到浏览器或显示在页面上。
          </Typography.Paragraph>
        </div>

        <Card
          title="发现文档与探测状态"
          extra={(
            <Button icon={<ReloadOutlined />} onClick={reload} loading={loadingStatus || loadingFeed}>
              刷新状态
            </Button>
          )}
        >
          {statusError && (
            <Alert
              style={{ marginBottom: 16 }}
              type="error"
              showIcon
              message="后台状态读取失败"
              description={`管理员状态接口请求失败：${statusError}`}
            />
          )}
          {loadingStatus ? <Spin /> : status && (
            <>
              <Descriptions column={1} bordered size="small">
                <Descriptions.Item label="发现地址">
                  {discoveryUrl ?? <Typography.Text type="secondary">服务端未配置公网基础地址</Typography.Text>}
                </Descriptions.Item>
                <Descriptions.Item label="Feed 地址">
                  {discoveredFeedEndpoint ?? <Typography.Text type="secondary">发现文档未返回 product_feed 地址</Typography.Text>}
                </Descriptions.Item>
                <Descriptions.Item label="发布阶段">
                  {status.releaseStage ?? <Typography.Text type="secondary">未提供</Typography.Text>}
                </Descriptions.Item>
                <Descriptions.Item label="商户凭据配置">
                  {status.merchantKeyConfigured === true
                    ? <Tag color="green">已配置（密钥隐藏）</Tag>
                    : status.merchantKeyConfigured === false
                      ? <Tag color="red">未配置</Tag>
                      : <Tag>状态未知</Tag>}
                </Descriptions.Item>
                <Descriptions.Item label="最近探测结果">
                  {status.lastProbe === undefined
                    ? <Typography.Text type="secondary">服务端未返回探测记录</Typography.Text>
                    : <pre style={{ margin: 0, whiteSpace: 'pre-wrap' }}>{formatJson(status.lastProbe)}</pre>}
                </Descriptions.Item>
              </Descriptions>
              {status.discovery !== undefined && (
                <Card size="small" title="发现文档内容" style={{ marginTop: 16 }}>
                  <pre style={{ margin: 0, overflow: 'auto', whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>
                    {formatJson(status.discovery)}
                  </pre>
                </Card>
              )}
              {status.selfCheck !== undefined && (
                <Card size="small" title="服务端自检" style={{ marginTop: 16 }}>
                  <pre style={{ margin: 0, overflow: 'auto', whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>
                    {formatJson(status.selfCheck)}
                  </pre>
                </Card>
              )}
            </>
          )}
        </Card>

        <Card title="Feed JSON 预览">
          {feedError && (
            <Alert
              type="error"
              showIcon
              message="Feed 预览读取失败"
              description={`Feed 只读接口请求失败：${feedError}`}
            />
          )}
          {loadingFeed ? <Spin /> : feed !== undefined && (
            <pre style={{ margin: 0, padding: 16, overflow: 'auto', background: '#f5f5f5', whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>
              {formatJson(feed)}
            </pre>
          )}
        </Card>
      </Space>
    </main>
  )
}
