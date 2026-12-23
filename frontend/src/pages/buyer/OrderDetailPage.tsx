import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Form, Input, Modal, Space, Spin, Table, Tag, Typography, message } from 'antd'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { ApiError } from '../../api/request'
import { ORDER_ACCESS_DENIED_MESSAGE, orderDetailErrorMessage } from '../../guards'
import { cancelMyOrder, getMyOrder, supplyMyAgentOrderAddress } from '../../api/orders'
import { confirmMyOrderReceipt, getMyAfterSale, getMyLogistics } from '../../api/challengeC'
import type { AfterSale, ChallengeCOrder, ChallengeCOrderItem, Logistics } from '../../types/challengeC'
import AfterSaleForm from '../../components/order/AfterSaleForm'
import AfterSaleDetailContent from '../../components/order/AfterSaleDetailContent'
import {
  formatDate,
  logisticsStatusLabels,
  paymentMethodLabels,
  statusColor,
  statusLabels,
} from '../../components/order/orderPresentation'

export default function OrderDetailPage() {
  const { orderId = '' } = useParams()
  const navigate = useNavigate()
  const [order, setOrder] = useState<ChallengeCOrder>()
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState('')
  const [retryCount, setRetryCount] = useState(0)
  const [addressOpen, setAddressOpen] = useState(false)
  const [addressError, setAddressError] = useState('')
  const [saving, setSaving] = useState(false)
  const [cancelOpen, setCancelOpen] = useState(false)
  const [cancelReason, setCancelReason] = useState('')
  const [cancelSubmitting, setCancelSubmitting] = useState(false)
  const [receiptOpen, setReceiptOpen] = useState(false)
  const [receiptSubmitting, setReceiptSubmitting] = useState(false)
  const [logistics, setLogistics] = useState<Logistics>()
  const [logisticsLoading, setLogisticsLoading] = useState(false)
  const [afterSaleTarget, setAfterSaleTarget] = useState<ChallengeCOrderItem>()
  const [afterSaleDetail, setAfterSaleDetail] = useState<AfterSale>()
  const [afterSaleDetailLoading, setAfterSaleDetailLoading] = useState(false)
  const [form] = Form.useForm()

  const load = useCallback(async () => {
    if (!orderId) {
      setOrder(undefined)
      setLoadError(ORDER_ACCESS_DENIED_MESSAGE)
      setLoading(false)
      return
    }
    setLoading(true)
    setLoadError('')
    try {
      setOrder(await getMyOrder(orderId))
    } catch (error) {
      // 不是本人或订单不存在时不能保留任何上一份订单快照（手机号、收货地址）。
      setOrder(undefined)
      setLoadError(orderDetailErrorMessage(error))
      console.error('获取订单详情失败:', error)
    } finally {
      setLoading(false)
    }
  }, [orderId])

  useEffect(() => { void load() }, [load, retryCount])
  useEffect(() => { setLogistics(undefined) }, [orderId])

  const canSupplyAddress = order?.contractVersion === 'A'
    && !order.deliveryAddress
    && !['SHIPPED', 'COMPLETED', 'CANCELLED'].includes(order.status)

  const supplyAddress = async () => {
    try {
      const values = await form.validateFields()
      setSaving(true)
      setAddressError('')
      const result = await supplyMyAgentOrderAddress(orderId, {
        recipient: values.recipient.trim(),
        phone: values.phone.trim(),
        region: values.region?.trim() || undefined,
        detail: values.detail.trim(),
      })
      setOrder(result.data)
      setAddressOpen(false)
      message.success(result.message || '收货地址已补充')
    } catch (error) {
      if (typeof error === 'object' && error !== null && 'errorFields' in error) return
      console.error('补充收货地址失败:', error)
      // 服务端原因直接展示，不能吞掉；订单被发货、取消、已有地址或不再属于本人时页面快照已过期，重新拉取。
      if (error instanceof ApiError) {
        setAddressError(error.message)
        // 40911：订单恰好超时，被这次请求取消
        const staleSnapshot = error.code === 40901 || error.code === 40911 || error.code === 40302
          || (error.code !== undefined && error.code >= 40400 && error.code < 40500)
        if (staleSnapshot) {
          setAddressOpen(false)
          await load()
        }
      } else {
        setAddressError('补充收货地址失败，请稍后重试。')
      }
    } finally {
      setSaving(false)
    }
  }

  const loadLogistics = async () => {
    if (!order) return
    setLogisticsLoading(true)
    try {
      setLogistics(await getMyLogistics(order.orderId))
    } catch (error) {
      console.error('获取物流信息失败:', error)
    } finally {
      setLogisticsLoading(false)
    }
  }

  const performCancel = async () => {
    if (!order) return
    setCancelSubmitting(true)
    try {
      const response = await cancelMyOrder(order.orderId, order.status, cancelReason)
      message.success(response.message || '订单已取消')
      setCancelOpen(false)
      setCancelReason('')
      await load()
    } catch (error) {
      console.error('取消订单失败:', error)
      if (error instanceof ApiError && [40904, 40911].includes(error.code ?? 0)) {
        setCancelOpen(false)
        await load()
      }
    } finally {
      setCancelSubmitting(false)
    }
  }

  const confirmReceipt = async () => {
    if (!order) return
    setReceiptSubmitting(true)
    try {
      const response = await confirmMyOrderReceipt(order.orderId)
      message.success(response.message || '已确认收货')
      setReceiptOpen(false)
      await load()
    } catch (error) {
      console.error('确认收货失败:', error)
    } finally {
      setReceiptSubmitting(false)
    }
  }

  const openAfterSaleDetail = async (afterSaleId: string) => {
    setAfterSaleDetail(undefined)
    setAfterSaleDetailLoading(true)
    try {
      setAfterSaleDetail(await getMyAfterSale(afterSaleId))
    } catch (error) {
      console.error('获取售后详情失败:', error)
    } finally {
      setAfterSaleDetailLoading(false)
    }
  }

  const delivery = order?.deliveryAddress
  const logisticsCard = logisticsLoading ? (
    <Card size="small" title="物流信息"><Spin /></Card>
  ) : logistics ? (
    <Card size="small" title="物流信息">
      <Descriptions column={1} size="small">
        <Descriptions.Item label="物流服务商">{logistics.carrierName}</Descriptions.Item>
        <Descriptions.Item label="运单号">{logistics.trackingNo}</Descriptions.Item>
        <Descriptions.Item label="物流状态">
          {logistics.status ? logisticsStatusLabels[logistics.status] : '暂无物流跟踪信息'}
        </Descriptions.Item>
        <Descriptions.Item label="状态时间">{logistics.statusTime ? formatDate(logistics.statusTime) : '—'}</Descriptions.Item>
        {logistics.exceptionMessage && (
          <Descriptions.Item label="配送异常">配送异常，请等待商家处理</Descriptions.Item>
        )}
      </Descriptions>
    </Card>
  ) : null

  return (
    <main style={{ maxWidth: 960, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <div>
          <Typography.Title level={2} style={{ margin: 0 }}>订单详情</Typography.Title>
          <Link to="/me/order-history">返回订单历史</Link>
        </div>

        {loading ? (
          <Card><div style={{ padding: 48, textAlign: 'center' }}><Spin /></div></Card>
        ) : loadError ? (
          <Alert
            type="error"
            showIcon
            message={loadError}
            action={loadError === ORDER_ACCESS_DENIED_MESSAGE
              ? undefined
              : <Button onClick={() => setRetryCount((count) => count + 1)}>重试</Button>}
          />
        ) : order ? (
          <>
            <Card>
              <Descriptions column={2} bordered size="small">
                <Descriptions.Item label="订单号">{order.orderNo}</Descriptions.Item>
                <Descriptions.Item label="订单状态">
                  <Tag color={statusColor(order.status)}>{statusLabels[order.status]}</Tag>
                </Descriptions.Item>
                <Descriptions.Item label="下单时间">{formatDate(order.createdAt)}</Descriptions.Item>
                <Descriptions.Item label="订单总额">
                  <Typography.Text strong>¥{order.totalAmount}</Typography.Text>
                </Descriptions.Item>
                <Descriptions.Item label="支付状态">
                  {order.payment?.status === 'PAID' ? '已支付' : order.payment?.status === 'UNPAID' ? '待支付' : '—'}
                </Descriptions.Item>
                <Descriptions.Item label="支付方式">
                  {order.payment?.method ? paymentMethodLabels[order.payment.method] : '—'}
                </Descriptions.Item>
                <Descriptions.Item label="收货人">{delivery?.recipient ?? '—'}</Descriptions.Item>
                <Descriptions.Item label="联系电话">{delivery?.phone ?? '—'}</Descriptions.Item>
                <Descriptions.Item label="配送地址" span={2}>
                  {delivery
                    ? `${delivery.region || ''} ${delivery.detail}`.trim()
                    : <Typography.Text type="warning">待补充收货地址</Typography.Text>}
                </Descriptions.Item>
                {order.status === 'CANCELLED' && (
                  <>
                    <Descriptions.Item label="取消发起方">
                      {order.cancelledBy === 'CUSTOMER' ? '客户' : order.cancelledBy === 'SELLER' ? '商家' : '—'}
                    </Descriptions.Item>
                    <Descriptions.Item label="取消时间">
                      {order.cancelledAt ? formatDate(order.cancelledAt) : '—'}
                    </Descriptions.Item>
                    <Descriptions.Item label="取消原因" span={2}>{order.cancelReason || '—'}</Descriptions.Item>
                  </>
                )}
              </Descriptions>

              {order.refunds?.length ? (
                <Card size="small" title="退款记录" style={{ marginTop: 16 }}>
                  {order.refunds.map((refund) => (
                    <Typography.Paragraph key={refund.refundId} style={{ marginBottom: 4 }}>
                      已退款 ¥{refund.amount}（{refund.description}，{formatDate(refund.refundedAt)}）
                    </Typography.Paragraph>
                  ))}
                </Card>
              ) : null}

              <Space style={{ marginTop: 16 }} wrap>
                {order.allowedActions.includes('PAY') && (
                  <Button
                    type="primary"
                    onClick={() => navigate(`/me/orders/${encodeURIComponent(order.orderId)}/pay`)}
                  >
                    去支付
                  </Button>
                )}
                {canSupplyAddress && <Button onClick={() => { setAddressError(''); setAddressOpen(true) }}>补充收货地址</Button>}
                {order.allowedActions.includes('VIEW_LOGISTICS') && (
                  <Button loading={logisticsLoading} onClick={() => void loadLogistics()}>查看物流</Button>
                )}
                {order.allowedActions.includes('CONFIRM_RECEIPT') && (
                  <Button onClick={() => setReceiptOpen(true)}>确认收货</Button>
                )}
                {order.allowedActions.includes('CANCEL') && (
                  <Button danger onClick={() => { setCancelReason(''); setCancelOpen(true) }}>取消订单</Button>
                )}
              </Space>

              {canSupplyAddress && (
                <Alert
                  style={{ marginTop: 16 }}
                  type="warning"
                  showIcon
                  message="发货前必须补齐有效收货地址"
                  description="待支付和已支付订单均可补充；已发货或已取消后不能再补。"
                />
              )}

              {addressError && !addressOpen && (
                <Alert
                  style={{ marginTop: 16 }}
                  type="error"
                  showIcon
                  role="alert"
                  message="补充收货地址未完成"
                  description={addressError}
                />
              )}
            </Card>

            {logisticsCard}

            <Card title="商品清单">
              <Table<ChallengeCOrderItem>
                rowKey={(item) => item.orderItemId ?? item.productId}
                pagination={false}
                dataSource={order.items}
                columns={[
                  { title: '商品快照', dataIndex: 'productName', key: 'productName' },
                  { title: '单价', dataIndex: 'unitPrice', key: 'unitPrice', render: (price: string) => `¥${price}` },
                  { title: '数量', dataIndex: 'quantity', key: 'quantity' },
                  { title: '小计', dataIndex: 'lineAmount', key: 'lineAmount', render: (amount: string) => `¥${amount}` },
                  {
                    title: '售后',
                    key: 'afterSale',
                    render: (_, item) => item.afterSaleId ? (
                      <Button type="link" onClick={() => void openAfterSaleDetail(item.afterSaleId!)}>查看申请</Button>
                    ) : order.allowedActions.includes('APPLY_AFTER_SALE') && item.orderItemId ? (
                      <Button type="link" onClick={() => setAfterSaleTarget(item)}>申请售后</Button>
                    ) : '—',
                  },
                ]}
              />
            </Card>
          </>
        ) : null}
      </Space>

      <Modal
        title="补充收货地址"
        open={addressOpen}
        onCancel={() => setAddressOpen(false)}
        onOk={() => void supplyAddress()}
        confirmLoading={saving}
        okText="保存"
        cancelText="取消"
        destroyOnClose
      >
        {addressError && (
          <Alert
            style={{ marginBottom: 16 }}
            type="error"
            showIcon
            role="alert"
            message="补充收货地址未完成"
            description={addressError}
          />
        )}
        <Form form={form} layout="vertical">
          <Form.Item name="recipient" label="收货人" rules={[{ required: true, whitespace: true, message: '请输入收货人' }]}>
            <Input autoFocus autoComplete="name" />
          </Form.Item>
          <Form.Item name="phone" label="收货电话" rules={[{ required: true, whitespace: true, message: '请输入收货电话' }, { pattern: /^1[3-9]\d{9}$/, message: '请输入有效的 11 位手机号' }]}>
            <Input maxLength={11} autoComplete="tel" />
          </Form.Item>
          <Form.Item name="region" label="省市区"><Input autoComplete="address-level1" /></Form.Item>
          <Form.Item name="detail" label="详细地址" rules={[{ required: true, whitespace: true, message: '请输入详细地址' }]}>
            <Input.TextArea rows={3} autoComplete="street-address" />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="取消整张订单"
        open={cancelOpen}
        onCancel={() => setCancelOpen(false)}
        onOk={() => void performCancel()}
        okText="确认取消"
        cancelText="返回"
        okButtonProps={{ danger: true }}
        confirmLoading={cancelSubmitting}
      >
        <Space direction="vertical" style={{ width: '100%' }}>
          <Typography.Text>
            确认取消订单 {order?.orderNo}？取消后不能恢复，不会把商品加回购物车。
          </Typography.Text>
          <Input.TextArea
            showCount
            value={cancelReason}
            onChange={(event) => setCancelReason(event.target.value)}
            placeholder="取消原因（选填）"
            rows={3}
          />
        </Space>
      </Modal>

      <Modal
        title="确认收货"
        open={receiptOpen}
        onCancel={() => setReceiptOpen(false)}
        onOk={() => void confirmReceipt()}
        okText="确认收货"
        cancelText="返回"
        confirmLoading={receiptSubmitting}
      >
        <Typography.Text>
          确认收到订单 {order?.orderNo} 的商品？确认后订单将进入交易完成。
        </Typography.Text>
      </Modal>

      {afterSaleTarget && order && (
        <AfterSaleForm
          key={`${order.orderId}:${afterSaleTarget.orderItemId}`}
          order={order}
          item={afterSaleTarget}
          onClose={() => setAfterSaleTarget(undefined)}
          onSubmitted={async () => {
            setAfterSaleTarget(undefined)
            await load()
          }}
        />
      )}

      <Modal
        title="售后申请详情"
        open={Boolean(afterSaleDetail) || afterSaleDetailLoading}
        footer={<Button onClick={() => setAfterSaleDetail(undefined)}>关闭</Button>}
        onCancel={() => setAfterSaleDetail(undefined)}
      >
        {afterSaleDetailLoading ? <Spin /> : afterSaleDetail && (
          <AfterSaleDetailContent afterSale={afterSaleDetail} />
        )}
      </Modal>
    </main>
  )
}
