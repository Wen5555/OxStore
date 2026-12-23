import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Input, Space, Spin, Tag, Typography } from 'antd'
import { SendOutlined } from '@ant-design/icons'
import { getAgentStatus } from '../../api/admin'
import { runAgentSandbox } from '../../api/agentAdmin'
import { generateAgentIdempotencyKey } from '../../api/agent'
import type { AgentAdminStatus } from '../../types/agent'
import type { SandboxChatResponse, SandboxFaultOption } from '../../types/agentAdmin'

const FAULTS: { value: SandboxFaultOption; label: string }[] = [
  { value: 'NONE', label: '正常调用（不注入故障）' },
  { value: 'TIMEOUT', label: '上游超时 TIMEOUT' },
  { value: 'RATE_LIMITED', label: '上游限流 RATE_LIMITED（429）' },
  { value: 'UPSTREAM_ERROR', label: '上游服务故障 UPSTREAM_ERROR（5xx）' },
  { value: 'VERIFICATION_FAILED', label: '事实核验失败 VERIFICATION_FAILED' },
]

function errorText(error: unknown) {
  return error instanceof Error ? error.message : '未知错误'
}

export default function AgentSandboxPage() {
  const [status, setStatus] = useState<AgentAdminStatus>()
  const [statusError, setStatusError] = useState<string>()
  const [statusLoading, setStatusLoading] = useState(true)
  const [question, setQuestion] = useState('')
  const [productId, setProductId] = useState('')
  const [fault, setFault] = useState<SandboxFaultOption>('NONE')
  const [result, setResult] = useState<SandboxChatResponse>()
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)

  const loadStatus = useCallback(async () => {
    setStatusLoading(true)
    setStatusError(undefined)
    try {
      setStatus(await getAgentStatus())
    } catch (caught: unknown) {
      setStatusError(errorText(caught))
    } finally {
      setStatusLoading(false)
    }
  }, [])

  useEffect(() => {
    void loadStatus()
  }, [loadStatus])

  const faultEnabled = status?.sandboxFaultInjectionEnabled === true
  const model = status?.deepseek

  const submit = async () => {
    const cleanQuestion = question.trim()
    if (!cleanQuestion || busy) return
    setBusy(true)
    setError(undefined)
    const payload = {
      session_id: `sandbox-${generateAgentIdempotencyKey()}`,
      question: cleanQuestion,
      ...(productId.trim() ? { context: { product_id: productId.trim() } } : {}),
      ...(fault !== 'NONE' ? { fault } : {}),
    }
    try {
      setResult(await runAgentSandbox(payload))
    } catch (caught: unknown) {
      setError(errorText(caught))
    } finally {
      setBusy(false)
    }
  }

  return (
    <main className="agent-page" style={{ maxWidth: 1100 }} aria-labelledby="agent-sandbox-title">
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <header>
          <Typography.Title id="agent-sandbox-title" level={2} style={{ marginBottom: 4 }}>Agent 对话沙箱</Typography.Title>
          <Typography.Text type="secondary">
            以卖家身份演练同一套只读问答链路：每次请求写入 source=SANDBOX 的脱敏审计，不修改任何业务表。
          </Typography.Text>
        </header>

        <Card title="模型状态" extra={<Button loading={statusLoading} onClick={() => void loadStatus()}>刷新状态</Button>}>
          {statusLoading && <Spin size="small" />}
          {statusError && <Alert type="error" showIcon message="模型状态读取失败" description={statusError} />}
          {status && (
            <Descriptions column={1} bordered size="small">
              <Descriptions.Item label="提供方 / 模型">{model?.provider ?? 'deepseek'} / {model?.model ?? 'deepseek-chat'}</Descriptions.Item>
              <Descriptions.Item label="API 密钥">
                {model?.configured
                  ? <Tag color="green">已配置</Tag>
                  : <Tag color="red">未配置</Tag>}
                <Typography.Text type="secondary"> 密钥值不会显示，也不会进入浏览器</Typography.Text>
              </Descriptions.Item>
              <Descriptions.Item label="上游地址">{model?.baseUrlConfigured ? '已配置或使用默认地址' : '地址无效'}</Descriptions.Item>
              <Descriptions.Item label="硬超时">{model?.timeoutMs ?? 7000} ms</Descriptions.Item>
              <Descriptions.Item label="沙箱故障开关">
                {faultEnabled
                  ? <Tag color="orange">故障注入已开启</Tag>
                  : <Tag>故障注入未开启（仅测试环境可开启）</Tag>}
              </Descriptions.Item>
            </Descriptions>
          )}
        </Card>

        {error && <Alert type="error" showIcon message="沙箱请求未完成" description={error} />}

        <Card title="发起一次沙箱问询">
          <Space direction="vertical" size="middle" style={{ width: '100%' }}>
            <div>
              <Typography.Text strong>问题</Typography.Text>
              <Input.TextArea aria-label="沙箱问题" rows={4} maxLength={2000} showCount value={question}
                placeholder="例如：AG048标准保温杯现在多少钱？还有多少库存？"
                onChange={(event) => setQuestion(event.target.value)} />
            </div>
            <Space wrap>
              <Input aria-label="沙箱商品ID（可选）" style={{ width: 240 }} value={productId}
                placeholder="商品 ID（可选）" onChange={(event) => setProductId(event.target.value)} />
              <label>
                <Typography.Text type="secondary">故障演练 </Typography.Text>
                <select aria-label="故障注入" value={fault} disabled={!faultEnabled || busy}
                  onChange={(event) => setFault(event.target.value as SandboxFaultOption)}>
                  {FAULTS.map((item) => <option key={item.value} value={item.value}>{item.label}</option>)}
                </select>
              </label>
              <Button type="primary" icon={<SendOutlined />} loading={busy} disabled={!question.trim()} onClick={() => void submit()}>
                发送问询
              </Button>
            </Space>
            {!faultEnabled && (
              <Typography.Text type="secondary">
                当前环境未开启故障注入开关；可在测试环境设置 AGENT_SANDBOX_FAULT_INJECTION=true。
              </Typography.Text>
            )}
          </Space>
        </Card>

        {result && (
          <Card title="沙箱结果">
            <Space direction="vertical" size="middle" style={{ width: '100%' }}>
              <Typography.Paragraph style={{ fontSize: 16, marginBottom: 0 }}>{result.answer}</Typography.Paragraph>
              <div>
                <Typography.Text type="secondary">关联商品：</Typography.Text>
                {result.products.length === 0
                  ? <Tag>无</Tag>
                  : result.products.map((id) => <Tag key={id} color="blue">{id}</Tag>)}
              </div>
              <Descriptions column={1} bordered size="small">
                <Descriptions.Item label="模型调用">
                  {result.audit.modelCalled
                    ? <Tag color="green">已调用模型</Tag>
                    : <Tag>未调用模型</Tag>}
                </Descriptions.Item>
                <Descriptions.Item label="降级">
                  {result.audit.fallbackUsed
                    ? <Tag color="orange">已降级</Tag>
                    : <Tag color="green">未降级</Tag>}
                  {result.audit.fallbackReason && <Typography.Text code>{result.audit.fallbackReason}</Typography.Text>}
                </Descriptions.Item>
                <Descriptions.Item label="安全拦截">
                  {result.audit.guardBlocked
                    ? <Tag color="red">已拦截</Tag>
                    : <Tag color="green">未拦截</Tag>}
                  {result.audit.guardReason && <Typography.Text code>{result.audit.guardReason}</Typography.Text>}
                </Descriptions.Item>
                <Descriptions.Item label="调用耗时">{result.audit.latencyMs} ms</Descriptions.Item>
                <Descriptions.Item label="提供方 / 模型">
                  {result.audit.provider ?? '—'} / {result.audit.model ?? '—'}
                </Descriptions.Item>
                <Descriptions.Item label="Token 用量">
                  {result.audit.promptTokens ?? 0} / {result.audit.completionTokens ?? 0}
                </Descriptions.Item>
                <Descriptions.Item label="上游请求 ID">
                  {result.audit.upstreamRequestId ?? '—'}
                </Descriptions.Item>
                <Descriptions.Item label="注入故障">{result.audit.faultInjected ?? '无'}</Descriptions.Item>
                <Descriptions.Item label="来源">{result.audit.source}</Descriptions.Item>
              </Descriptions>
            </Space>
          </Card>
        )}
      </Space>
    </main>
  )
}
