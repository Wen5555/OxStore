import { useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Empty, Modal, Pagination, Popconfirm, Space, Spin, Table, Tag, Typography, Input, Select, message } from 'antd'
import { ApiError } from '../../api/request'
import { advanceAdminOrder, cancelAdminOrder, getAdminOrder, getAdminOrders } from '../../api/orders'
import { correctAdminTrackingNumber, getAdminLogistics, getLogisticsCarriers } from '../../api/challengeC'
import type { Order, OrderAction, OrderAllowedAction, OrderPage, OrderStatus } from '../../types/challengeB'
import type { LogisticsCarrier, LogisticsStatus } from '../../types/challengeC'

const PAGE_SIZE = 10

const statusLabels: Record<OrderStatus, string> = {
  PLACED: '待确认',
  PENDING_PAYMENT: '待支付',
  PAID: '已支付',
  CONFIRMED: '待备货',
  PREPARED: '待发货',
  SHIPPED: '已开始发货',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}

const actionLabels: Partial<Record<OrderAllowedAction, string>> = {
  CONFIRM: '确认订单',
  PREPARE: '完成备货',
  SHIP: '开始发货',
  COMPLETE: '完成交易',
  CORRECT_TRACKING: '更正运单',
  VIEW_LOGISTICS: '查看物流',
}

const logisticsStatusLabels: Record<LogisticsStatus, string> = {
  COLLECTED: '已揽收',
  IN_TRANSIT: '运输中',
  OUT_FOR_DELIVERY: '派送中',
  DELIVERED: '已签收',
}

function formatDate(value: string) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN')
}

function statusColor(status: OrderStatus) {
  if (status === 'COMPLETED') return 'green'
  if (status === 'CANCELLED') return 'default'
  if (status === 'SHIPPED') return 'blue'
  return 'processing'
}

export default function AdminOrdersPage() {
  const [data, setData] = useState<OrderPage>()
  const [page, setPage] = useState(1)
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState(false)
  const [retryCount, setRetryCount] = useState(0)
  const [busyAction, setBusyAction] = useState<string>()
  const [detail, setDetail] = useState<Order>()
  const [detailLoading, setDetailLoading] = useState(false)
  const [cancelTarget, setCancelTarget] = useState<Order>()
  const [cancelReason, setCancelReason] = useState('')
  const [shipmentTarget, setShipmentTarget] = useState<Order>()
  const [carriers, setCarriers] = useState<LogisticsCarrier[]>([])
  const [carriersLoading, setCarriersLoading] = useState(false)
  const [carrierCode, setCarrierCode] = useState<string>()
  const [trackingNo, setTrackingNo] = useState('')
  const [trackingTarget, setTrackingTarget] = useState<Order>()
  const [trackingCorrection, setTrackingCorrection] = useState('')

  const load = async () => {
    setLoading(true)
    setLoadError(false)
    try {
      setData(await getAdminOrders(page, PAGE_SIZE))
    } catch (error) {
      console.error('获取订单管理列表失败:', error)
      setLoadError(true)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => { void load() }, [page, retryCount])

  const openDetail = async (orderId: string) => {
    setDetailLoading(true)
    setDetail(undefined)
    try {
      const order = await getAdminOrder(orderId)
      if (order.allowedActions.includes('VIEW_LOGISTICS')) {
        try {
          const logistics = await getAdminLogistics(orderId)
          setDetail({ ...order, logistics })
        } catch (error) {
          console.error('获取订单物流失败:', error)
          setDetail(order)
        }
      } else {
        setDetail(order)
      }
    } catch (error) {
      console.error('获取订单详情失败:', error)
    } finally {
      setDetailLoading(false)
    }
  }

  const performAction = async (order: Order, action: OrderAction) => {
    if (action === 'SHIP') {
      setShipmentTarget(order)
      setCarrierCode(undefined)
      setTrackingNo('')
      setCarriersLoading(true)
      try {
        setCarriers(await getLogisticsCarriers())
      } catch (error) {
        console.error('获取物流服务商失败:', error)
      } finally {
        setCarriersLoading(false)
      }
      return
    }
    const key = `${order.orderId}:${action}`
    setBusyAction(key)
    try {
      await advanceAdminOrder(order.orderId, action, order.status)
      message.success(action === 'COMPLETE' ? '订单已完成' : '订单状态已更新')
      await load()
      if (detail?.orderId === order.orderId) await openDetail(order.orderId)
    } catch (error) {
      console.error('更新订单状态失败:', error)
      if (error instanceof ApiError && [40904, 40911].includes(error.code ?? 0)) {
        await load()
        if (detail?.orderId === order.orderId) await openDetail(order.orderId)
      }
    } finally {
      setBusyAction(undefined)
    }
  }

  const submitShipment = async () => {
    if (!shipmentTarget) return
    if (!carrierCode || !trackingNo.trim()) {
      message.error('请选择物流服务商并填写运单号')
      return
    }
    const order = shipmentTarget
    setBusyAction(`${order.orderId}:SHIP`)
    try {
      await advanceAdminOrder(order.orderId, 'SHIP', order.status, {
        carrierCode,
        trackingNo: trackingNo.trim(),
      })
      message.success('订单已发货')
      setShipmentTarget(undefined)
      await load()
      if (detail?.orderId === order.orderId) await openDetail(order.orderId)
    } catch (error) {
      console.error('订单发货失败:', error)
      if (error instanceof ApiError && [40904, 40911].includes(error.code ?? 0)) {
        await load()
        if (detail?.orderId === order.orderId) await openDetail(order.orderId)
      }
    } finally {
      setBusyAction(undefined)
    }
  }

  const openTrackingCorrection = async (order: Order) => {
    try {
      const logistics = await getAdminLogistics(order.orderId)
      setTrackingCorrection(logistics.trackingNo)
      setTrackingTarget(order)
    } catch (error) {
      console.error('获取物流运单失败:', error)
    }
  }

  const submitTrackingCorrection = async () => {
    if (!trackingTarget) return
    if (!trackingCorrection.trim()) {
      message.error('请填写运单号')
      return
    }
    const order = trackingTarget
    setBusyAction(`${order.orderId}:CORRECT_TRACKING`)
    try {
      await correctAdminTrackingNumber(order.orderId, trackingCorrection.trim())
      message.success('运单号已更正')
      setTrackingTarget(undefined)
      await load()
      if (detail?.orderId === order.orderId) await openDetail(order.orderId)
    } catch (error) {
      console.error('更正运单号失败:', error)
    } finally {
      setBusyAction(undefined)
    }
  }

  const performCancellation = async () => {
    if (!cancelTarget) return
    const order = cancelTarget
    setBusyAction(`${order.orderId}:CANCEL`)
    try {
      const result = await cancelAdminOrder(order.orderId, order.status, cancelReason)
      message.success(result.message)
      setCancelTarget(undefined)
      setCancelReason('')
      await load()
      if (detail?.orderId === order.orderId) await openDetail(order.orderId)
    } catch (error) {
      console.error('取消订单失败:', error)
      if (error instanceof ApiError && [40904, 40911].includes(error.code ?? 0)) {
        await load()
        if (detail?.orderId === order.orderId) await openDetail(order.orderId)
        setCancelTarget(undefined)
        setCancelReason('')
      }
    } finally {
      setBusyAction(undefined)
    }
  }

  const actionButtons = (order: Order) => (
    <Space wrap>
      <Button type="link" onClick={() => void openDetail(order.orderId)}>详情</Button>
      {order.allowedActions.map((action) => {
        if (action === 'CANCEL') return null
        if (action === 'VIEW_LOGISTICS') {
          return <Button key={action} type="link" onClick={() => void openDetail(order.orderId)}>查看物流</Button>
        }
        if (action === 'CORRECT_TRACKING') {
          return (
            <Button key={action} type="link" onClick={() => void openTrackingCorrection(order)}>
              更正运单
            </Button>
          )
        }
        if (action === 'SHIP') {
          return (
            <Button key={action} type="link" onClick={() => void performAction(order, 'SHIP')}>
              开始发货
            </Button>
          )
        }
        if (action === 'CONFIRM' || action === 'PREPARE') {
          return (
            <Popconfirm
              key={action}
              title={`确认${actionLabels[action]}？`}
              onConfirm={() => void performAction(order, action)}
              okText="确认"
              cancelText="返回"
            >
              <Button type="link" loading={busyAction === `${order.orderId}:${action}`}>
                {actionLabels[action]}
              </Button>
            </Popconfirm>
          )
        }
        return null
      })}
      {order.allowedActions.includes('CANCEL') && (
        <Button danger type="link" onClick={() => {
          setCancelReason('')
          setCancelTarget(order)
        }}>
          取消订单
        </Button>
      )}
    </Space>
  )

  return (
    <main style={{ maxWidth: 1300, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <div>
          <Typography.Title level={2} style={{ margin: 0 }}>订单履约与物流</Typography.Title>
          <Typography.Paragraph type="secondary" style={{ marginBottom: 0 }}>
            按订单状态确认、备货与发货，并查看或更正已发货订单的运单信息。
          </Typography.Paragraph>
        </div>
        <Card>
          {loadError ? (
            <Alert type="error" showIcon message="订单列表加载失败。" action={
              <Button onClick={() => setRetryCount((count) => count + 1)}>重试</Button>
            } />
          ) : !loading && !data?.items.length ? (
            <Empty description="暂无订单" />
          ) : (
            <>
              <Table<Order>
                rowKey="orderId"
                loading={loading}
                dataSource={data?.items ?? []}
                pagination={false}
                scroll={{ x: 1250 }}
                columns={[
                  { title: '订单号', dataIndex: 'orderNo', key: 'orderNo' },
                  { title: '顾客编号', dataIndex: 'customerId', key: 'customerId' },
                  {
                    title: '商品摘要',
                    key: 'items',
                    render: (_, order) => order.items.map((item) => `${item.productName} × ${item.quantity}`).join('、'),
                  },
                  { title: '总金额', dataIndex: 'totalAmount', key: 'totalAmount', render: (amount: string) => `¥${amount}` },
                  {
                    title: '状态',
                    dataIndex: 'status',
                    key: 'status',
                    render: (status: OrderStatus) => <Tag color={statusColor(status)}>{statusLabels[status]}</Tag>,
                  },
                  {
                    title: '物流',
                    key: 'logistics',
                    render: (_, order) => order.allowedActions.includes('VIEW_LOGISTICS')
                      ? <Button type="link" onClick={() => void openDetail(order.orderId)}>查看运单</Button>
                      : '—',
                  },
                  { title: '创建时间', dataIndex: 'createdAt', key: 'createdAt', render: formatDate },
                  { title: '操作', key: 'actions', render: (_, order) => actionButtons(order) },
                ]}
              />
              {Boolean(data?.total) && (
                <Pagination
                  style={{ marginTop: 20 }}
                  current={page}
                  pageSize={PAGE_SIZE}
                  total={data?.total}
                  onChange={setPage}
                />
              )}
            </>
          )}
        </Card>
      </Space>

      <Modal
        title="订单详情"
        open={Boolean(detail) || detailLoading}
        footer={<Button onClick={() => setDetail(undefined)}>关闭</Button>}
        onCancel={() => setDetail(undefined)}
        confirmLoading={detailLoading}
        width={760}
      >
        {detailLoading ? <div style={{ padding: 32, textAlign: 'center' }}><Spin /></div> : detail && (
          <Space direction="vertical" size="middle" style={{ width: '100%' }}>
            <Descriptions column={2} bordered size="small">
              <Descriptions.Item label="订单号">{detail.orderNo}</Descriptions.Item>
              <Descriptions.Item label="订单状态">
                <Tag color={statusColor(detail.status)}>{statusLabels[detail.status]}</Tag>
              </Descriptions.Item>
              <Descriptions.Item label="顾客编号">{detail.customerId}</Descriptions.Item>
              <Descriptions.Item label="创建时间">{formatDate(detail.createdAt)}</Descriptions.Item>
              <Descriptions.Item label="订单总额">¥{detail.totalAmount}</Descriptions.Item>
              <Descriptions.Item label="支付状态">
                {detail.payment?.status === 'PAID' ? '已支付' : detail.payment?.status === 'UNPAID' ? '待支付' : '—'}
              </Descriptions.Item>
              <Descriptions.Item label="支付方式">{detail.payment?.method ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="收货人">{detail.deliveryAddress?.recipient ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="联系电话">{detail.deliveryAddress?.phone ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="配送地址" span={2}>
                {detail.deliveryAddress
                  ? [detail.deliveryAddress.region, detail.deliveryAddress.detail].filter(Boolean).join(' ')
                  : '—'}
              </Descriptions.Item>
              <Descriptions.Item label="取消发起方">{detail.cancelledBy ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="取消时间">{detail.cancelledAt ? formatDate(detail.cancelledAt) : '—'}</Descriptions.Item>
              <Descriptions.Item label="取消原因" span={2}>{detail.cancelReason || '—'}</Descriptions.Item>
            </Descriptions>
            {detail.logistics && (
              <Card size="small" title="物流信息">
                <Descriptions column={1} size="small">
                  <Descriptions.Item label="物流服务商">{detail.logistics.carrierName}</Descriptions.Item>
                  <Descriptions.Item label="运单号">{detail.logistics.trackingNo}</Descriptions.Item>
                  <Descriptions.Item label="物流状态">
                    {detail.logistics.status
                      ? logisticsStatusLabels[detail.logistics.status]
                      : '暂无物流跟踪信息'}
                  </Descriptions.Item>
                  <Descriptions.Item label="状态时间">
                    {detail.logistics.statusTime ? formatDate(detail.logistics.statusTime) : '—'}
                  </Descriptions.Item>
                  {detail.logistics.exceptionMessage && (
                    <Descriptions.Item label="配送异常">配送异常，请等待商家处理</Descriptions.Item>
                  )}
                </Descriptions>
              </Card>
            )}
            <Table
              rowKey={(item) => item.orderItemId ?? item.productId}
              size="small"
              pagination={false}
              dataSource={detail.items}
              columns={[
                { title: '商品快照', dataIndex: 'productName', key: 'productName' },
                { title: '单价', dataIndex: 'unitPrice', key: 'unitPrice', render: (price: string) => `¥${price}` },
                { title: '数量', dataIndex: 'quantity', key: 'quantity' },
                { title: '小计', dataIndex: 'lineAmount', key: 'lineAmount', render: (amount: string) => `¥${amount}` },
                { title: '售后申请', dataIndex: 'afterSaleId', key: 'afterSaleId', render: (id?: string | null) => id ?? '—' },
              ]}
            />
          </Space>
        )}
      </Modal>

      <Modal
        title={`发货：${shipmentTarget?.orderNo ?? ''}`}
        open={Boolean(shipmentTarget)}
        onCancel={() => setShipmentTarget(undefined)}
        onOk={() => void submitShipment()}
        okText="确认发货"
        cancelText="返回"
        confirmLoading={busyAction === `${shipmentTarget?.orderId}:SHIP`}
      >
        <Space direction="vertical" style={{ width: '100%' }}>
          <Typography.Text>请选择承运商并填写运单号。</Typography.Text>
          <Select
            aria-label="物流服务商"
            placeholder="选择物流服务商"
            value={carrierCode}
            loading={carriersLoading}
            onChange={setCarrierCode}
            options={carriers.map((carrier) => ({ value: carrier.code, label: carrier.name }))}
            style={{ width: '100%' }}
          />
          <Input
            aria-label="运单号"
            value={trackingNo}
            onChange={(event) => setTrackingNo(event.target.value)}
            placeholder="运单号"
          />
        </Space>
      </Modal>

      <Modal
        title={`更正运单：${trackingTarget?.orderNo ?? ''}`}
        open={Boolean(trackingTarget)}
        onCancel={() => setTrackingTarget(undefined)}
        onOk={() => void submitTrackingCorrection()}
        okText="保存"
        cancelText="返回"
        confirmLoading={busyAction === `${trackingTarget?.orderId}:CORRECT_TRACKING`}
      >
        <Input
          aria-label="更正后的运单号"
          value={trackingCorrection}
          onChange={(event) => setTrackingCorrection(event.target.value)}
          placeholder="运单号"
        />
      </Modal>

      <Modal
        title="取消整张订单"
        open={Boolean(cancelTarget)}
        onCancel={() => setCancelTarget(undefined)}
        onOk={() => void performCancellation()}
        okText="确认取消"
        cancelText="返回"
        okButtonProps={{ danger: true }}
        confirmLoading={busyAction === `${cancelTarget?.orderId}:CANCEL`}
      >
        <Space direction="vertical" style={{ width: '100%' }}>
          <Typography.Text>
            确认取消订单 {cancelTarget?.orderNo}？取消将按订单快照回补库存，不能部分取消。
          </Typography.Text>
          <Input.TextArea
            maxLength={500}
            showCount
            value={cancelReason}
            onChange={(event) => setCancelReason(event.target.value)}
            placeholder="取消原因（选填）"
            rows={3}
          />
        </Space>
      </Modal>
    </main>
  )
}
