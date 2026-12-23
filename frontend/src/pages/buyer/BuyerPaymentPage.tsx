import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Radio, Space, Spin, Tag, Typography, message } from 'antd'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { createIdempotencyKey } from '../../api/challengeB'
import { getMyOrder } from '../../api/orders'
import { getMyPayment, simulateMyPaymentResult, startMyPayment } from '../../api/challengeC'
import type { ChallengeCOrder, PaymentInfo, PaymentMethod } from '../../types/challengeC'
import { ORDER_ACCESS_DENIED_MESSAGE, orderDetailErrorMessage } from '../../guards'

const paymentMethods: { value: PaymentMethod; label: string }[] = [
  { value: 'BANK_CARD', label: '银行卡' },
  { value: 'CREDIT_CARD', label: '信用卡' },
  { value: 'ALIPAY', label: '支付宝' },
  { value: 'WECHAT', label: '微信支付' },
]

const methodLabels: Record<PaymentMethod, string> = {
  BANK_CARD: '银行卡',
  CREDIT_CARD: '信用卡',
  ALIPAY: '支付宝',
  WECHAT: '微信支付',
}

export default function BuyerPaymentPage() {
  const { orderId = '' } = useParams()
  const navigate = useNavigate()
  const [order, setOrder] = useState<ChallengeCOrder>()
  const [payment, setPayment] = useState<PaymentInfo>()
  const [method, setMethod] = useState<PaymentMethod>('ALIPAY')
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState('')
  const [retryCount, setRetryCount] = useState(0)
  const [starting, setStarting] = useState(false)
  const [simulating, setSimulating] = useState(false)

  const load = useCallback(async () => {
    setLoading(true)
    setLoadError('')
    try {
      const [latestOrder, latestPayment] = await Promise.all([
        getMyOrder(orderId),
        getMyPayment(orderId),
      ])
      setOrder(latestOrder)
      setPayment(latestPayment)
      if (latestPayment.activeAttempt) setMethod(latestPayment.activeAttempt.method)
    } catch (error) {
      console.error('获取订单支付信息失败:', error)
      // 非本人或订单不存在时不能保留任何上一份订单快照（手机号、收货地址）。
      setOrder(undefined)
      setPayment(undefined)
      setLoadError(orderDetailErrorMessage(error, '订单支付信息加载失败。'))
    } finally {
      setLoading(false)
    }
  }, [orderId])

  useEffect(() => { void load() }, [load, retryCount])

  const startPayment = async () => {
    if (!order) return
    if (payment?.status === 'PAID') {
      message.info('订单已支付，请勿重复支付')
      return
    }
    if (payment?.activeAttempt?.status === 'PROCESSING' && payment.activeAttempt.method === method) {
      message.info('支付处理中')
      return
    }
    setStarting(true)
    try {
      const result = await startMyPayment(order.orderId, method, createIdempotencyKey())
      message.info(result.message || '支付处理中')
      await load()
    } catch (error) {
      console.error('发起支付失败:', error)
      await load()
    } finally {
      setStarting(false)
    }
  }

  const simulateResult = async (outcome: 'SUCCESS' | 'FAILURE' | 'ABANDON') => {
    const attempt = payment?.activeAttempt
    if (!attempt) return
    setSimulating(true)
    try {
      const response = await simulateMyPaymentResult(orderId, attempt.attemptId, outcome)
      if (response.message) message.success(response.message)
      await load()
      // an Agent order may still need its address, which only its own page can add
      if (outcome === 'SUCCESS') {
        navigate(order?.contractVersion === 'A' ? `/orders/${encodeURIComponent(orderId)}` : '/me/order-history')
      }
    } catch (error) {
      console.error('模拟支付结果提交失败:', error)
      await load()
    } finally {
      setSimulating(false)
    }
  }

  const canPay = order?.status === 'PENDING_PAYMENT' || order?.status === 'PLACED'
  const activeAttempt = payment?.activeAttempt

  return (
    <main style={{ maxWidth: 760, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <div>
          <Typography.Title level={2} style={{ margin: 0 }}>线上支付</Typography.Title>
          <Link to="/me/order-history">返回订单历史</Link>
        </div>
        {loading ? <Card><div style={{ padding: 48, textAlign: 'center' }}><Spin /></div></Card> :
          loadError ? <Alert
            type="error"
            showIcon
            message={loadError}
            action={loadError === ORDER_ACCESS_DENIED_MESSAGE
              ? undefined
              : <Button onClick={() => setRetryCount((count) => count + 1)}>重试</Button>}
          /> : order && payment && (
            <Card>
              <Space direction="vertical" size="large" style={{ width: '100%' }}>
                <Descriptions bordered column={1}>
                  <Descriptions.Item label="订单号">{order.orderNo}</Descriptions.Item>
                  <Descriptions.Item label="订单状态">
                    {payment.status === 'PAID' ? <Tag color="green">已支付</Tag> : <Tag>待支付</Tag>}
                  </Descriptions.Item>
                  <Descriptions.Item label="应付金额"><Typography.Text strong>¥{order.totalAmount}</Typography.Text></Descriptions.Item>
                </Descriptions>
                {payment.status === 'PAID' ? (
                  <Alert
                    type="success"
                    showIcon
                    message="订单已支付"
                    description={<Space direction="vertical">
                      <span>支付方式：{payment.method ? methodLabels[payment.method] : '—'}</span>
                      <span>支付时间：{payment.paidAt || '—'}</span>
                      <Link to={order.contractVersion === 'A'
                        ? `/orders/${encodeURIComponent(orderId)}`
                        : '/me/order-history'}>查看订单</Link>
                    </Space>}
                  />
                ) : canPay ? (
                  <>
                    <div>
                      <Typography.Text strong>选择支付方式</Typography.Text>
                      <Radio.Group
                        value={method}
                        onChange={(event) => setMethod(event.target.value)}
                        style={{ display: 'block', marginTop: 12 }}
                        disabled={starting || simulating}
                      >
                        <Space direction="vertical">
                          {paymentMethods.map((item) => <Radio key={item.value} value={item.value}>{item.label}</Radio>)}
                        </Space>
                      </Radio.Group>
                    </div>
                    <Alert type="info" showIcon message="模拟支付" description="本页面仅用于课程流程演示，不会收集银行卡号、有效期或安全码。" />
                    <Button type="primary" loading={starting} onClick={() => void startPayment()}>
                      {activeAttempt?.status === 'PROCESSING' && activeAttempt.method === method ? '支付处理中' : '发起支付'}
                    </Button>
                    {activeAttempt?.status === 'PROCESSING' && (
                      <Card size="small" title={`当前支付：${methodLabels[activeAttempt.method]}`}>
                        <Space wrap>
                          <Button type="primary" loading={simulating} onClick={() => void simulateResult('SUCCESS')}>模拟支付成功</Button>
                          <Button loading={simulating} onClick={() => void simulateResult('FAILURE')}>模拟支付失败</Button>
                          <Button loading={simulating} onClick={() => void simulateResult('ABANDON')}>放弃本次支付</Button>
                        </Space>
                      </Card>
                    )}
                  </>
                ) : (
                  <Alert
                    type="warning"
                    showIcon
                    message="该订单当前不可支付"
                    description={<Link to="/me/order-history">返回订单历史查看最新状态</Link>}
                  />
                )}
              </Space>
            </Card>
          )}
      </Space>
    </main>
  )
}
