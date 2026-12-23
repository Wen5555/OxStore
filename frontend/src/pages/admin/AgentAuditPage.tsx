import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, Input, Space, Table, Tag, Typography } from 'antd'
import { ReloadOutlined, SearchOutlined } from '@ant-design/icons'
import { listAgentAudits } from '../../api/agentAdmin'
import type { AgentAuditPage as AuditPage, AgentAuditQuery, AgentAuditRow, AuditSource } from '../../types/agentAdmin'

interface Filters {
  source: '' | AuditSource
  fallback: '' | 'true' | 'false'
  guard: '' | 'true' | 'false'
  session: string
}

const EMPTY_FILTERS: Filters = { source: '', fallback: '', guard: '', session: '' }

function errorText(error: unknown) {
  return error instanceof Error ? error.message : '未知错误'
}

function formatTime(value: string) {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  return date.toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
}

export default function AgentAuditPage() {
  const [source, setSource] = useState<Filters['source']>('')
  const [fallback, setFallback] = useState<Filters['fallback']>('')
  const [guard, setGuard] = useState<Filters['guard']>('')
  const [session, setSession] = useState('')
  const [data, setData] = useState<AuditPage>({ items: [], page: 1, size: 10, total: 0, pages: 0 })
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string>()

  const fetchPage = useCallback(async (targetPage: number, criteria: Filters) => {
    setLoading(true)
    setError(undefined)
    const query: AgentAuditQuery = { page: targetPage, size: 10 }
    if (criteria.source) query.source = criteria.source
    if (criteria.fallback) query.fallbackUsed = criteria.fallback === 'true'
    if (criteria.guard) query.guardBlocked = criteria.guard === 'true'
    if (criteria.session.trim()) query.sessionId = criteria.session.trim()
    try {
      setData(await listAgentAudits(query))
    } catch (caught: unknown) {
      setError(errorText(caught))
      setData({ items: [], page: targetPage, size: 10, total: 0, pages: 0 })
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    void fetchPage(1, EMPTY_FILTERS)
  }, [fetchPage])

  const applyFilters = () => void fetchPage(1, { source, fallback, guard, session })
  const reset = () => {
    setSource('')
    setFallback('')
    setGuard('')
    setSession('')
    void fetchPage(1, EMPTY_FILTERS)
  }
  const goTo = (target: number) => void fetchPage(target, { source, fallback, guard, session })

  const columns = [
    { title: '时间', key: 'createdAt', width: 170, render: (_: unknown, row: AgentAuditRow) => formatTime(row.createdAt) },
    {
      title: '来源', key: 'source', width: 80,
      render: (_: unknown, row: AgentAuditRow) => row.source === 'SANDBOX' ? <Tag color="purple">沙箱</Tag> : <Tag>平台</Tag>,
    },
    { title: '会话', dataIndex: 'sessionId', key: 'sessionId', width: 180 },
    {
      title: '模型', key: 'model', width: 180,
      render: (_: unknown, row: AgentAuditRow) => row.provider
        ? `${row.provider} / ${row.model ?? '—'}`
        : (row.model ?? '—'),
    },
    {
      title: '调用', key: 'called', width: 105,
      render: (_: unknown, row: AgentAuditRow) => row.modelCalled
        ? <Tag color="blue">已调用模型</Tag>
        : <Tag>未调用模型</Tag>,
    },
    { title: '耗时', key: 'latency', width: 85, render: (_: unknown, row: AgentAuditRow) => `${row.latencyMs} ms` },
    {
      title: 'Token 用量', key: 'tokens', width: 110,
      render: (_: unknown, row: AgentAuditRow) => row.modelCalled
        ? `${row.promptTokens ?? 0} / ${row.completionTokens ?? 0}`
        : '—',
    },
    { title: '上游请求 ID', key: 'requestId', width: 150, render: (_: unknown, row: AgentAuditRow) => row.upstreamRequestId ?? '—' },
    {
      title: '结果标志', key: 'flags', width: 250,
      render: (_: unknown, row: AgentAuditRow) => (
        <Space direction="vertical" size={2}>
          <Space size={4} wrap>
            <Tag color={row.guardBlocked ? 'red' : 'default'}>{row.guardBlocked ? '已拦截' : '未拦截'}</Tag>
            {row.guardBlocked && row.guardReason && <Typography.Text type="secondary">{row.guardReason}</Typography.Text>}
          </Space>
          <Space size={4} wrap>
            <Tag color={row.fallbackUsed ? 'orange' : 'green'}>{row.fallbackUsed ? '已降级' : '未降级'}</Tag>
            {row.fallbackUsed && row.fallbackReason && <Typography.Text type="secondary">{row.fallbackReason}</Typography.Text>}
          </Space>
          {row.faultInjected && <Tag color="purple">故障注入 {row.faultInjected}</Tag>}
        </Space>
      ),
    },
  ]

  return (
    <main className="agent-page" style={{ maxWidth: 1320 }} aria-labelledby="agent-audit-title">
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <header>
          <Typography.Title id="agent-audit-title" level={2} style={{ marginBottom: 4 }}>Agent 调用日志</Typography.Title>
          <Typography.Text type="secondary">
            只读展示脱敏标志、耗时和用量；不展示问题、回答、提示词、密钥或顾客隐私。
          </Typography.Text>
        </header>

        {error && <Alert type="error" showIcon message="调用日志读取失败" description={error} />}

        <Card
          title="筛选与分页"
          extra={<Button icon={<ReloadOutlined />} loading={loading} onClick={() => goTo(data.page)}>刷新</Button>}
        >
          <Space wrap>
            <label>
              <Typography.Text type="secondary">来源 </Typography.Text>
              <select aria-label="来源筛选" value={source} onChange={(event) => setSource(event.target.value as Filters['source'])}>
                <option value="">全部来源</option>
                <option value="PLATFORM">平台</option>
                <option value="SANDBOX">沙箱</option>
              </select>
            </label>
            <label>
              <Typography.Text type="secondary">降级 </Typography.Text>
              <select aria-label="降级筛选" value={fallback} onChange={(event) => setFallback(event.target.value as Filters['fallback'])}>
                <option value="">全部</option>
                <option value="true">已降级</option>
                <option value="false">未降级</option>
              </select>
            </label>
            <label>
              <Typography.Text type="secondary">拦截 </Typography.Text>
              <select aria-label="拦截筛选" value={guard} onChange={(event) => setGuard(event.target.value as Filters['guard'])}>
                <option value="">全部</option>
                <option value="true">已拦截</option>
                <option value="false">未拦截</option>
              </select>
            </label>
            <Input aria-label="会话ID筛选" placeholder="精确会话 ID" style={{ width: 220 }} value={session}
              onChange={(event) => setSession(event.target.value)} onPressEnter={applyFilters} />
            <Button type="primary" icon={<SearchOutlined />} loading={loading} onClick={applyFilters}>查询</Button>
            <Button onClick={reset}>重置</Button>
          </Space>
        </Card>

        <Card
          title={`审计记录 · 共 ${data.total} 条`}
          extra={(
            <Space>
              <Button aria-label="上一页" disabled={loading || data.page <= 1} onClick={() => goTo(data.page - 1)}>上一页</Button>
              <Typography.Text type="secondary">第 {data.page} / {Math.max(1, data.pages)} 页</Typography.Text>
              <Button aria-label="下一页" disabled={loading || data.page >= data.pages} onClick={() => goTo(data.page + 1)}>下一页</Button>
            </Space>
          )}
        >
          <Table<AgentAuditRow>
            rowKey="id"
            loading={loading}
            columns={columns}
            dataSource={data.items}
            pagination={false}
            locale={{ emptyText: '暂无调用日志' }}
            scroll={{ x: 1180 }}
          />
        </Card>
      </Space>
    </main>
  )
}
