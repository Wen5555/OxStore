import { useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Empty, Input, Modal, Pagination, Space, Spin, Table, Tag, Typography, Upload, message } from 'antd'
import type { UploadFile } from 'antd'
import { Link, useNavigate } from 'react-router-dom'
import { ApiError } from '../../api/request'
import { createIdempotencyKey } from '../../api/challengeB'
import { cancelMyOrder, getMyOrder, getMyOrders } from '../../api/orders'
import {
  confirmMyOrderReceipt,
  createMyAfterSale,
  getAfterSaleAttachment,
  getMyAfterSale,
  getMyLogistics,
  uploadAfterSaleAttachment,
} from '../../api/challengeC'
import type { Order, OrderStatus } from '../../types/challengeB'
import type { AfterSale, Attachment, ChallengeCOrder, ChallengeCOrderItem, ChallengeCOrderPage, Logistics, LogisticsStatus, PaymentMethod } from '../../types/challengeC'

const PAGE_SIZE = 10

const statusLabels: Record<OrderStatus, string> = {
  PLACED: '待支付',
  PENDING_PAYMENT: '待支付',
  PAID: '已支付',
  CONFIRMED: '商家确认',
  PREPARED: '备货完成',
  SHIPPED: '开始发货',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}

const paymentMethodLabels: Record<PaymentMethod, string> = {
  BANK_CARD: '银行卡',
  CREDIT_CARD: '信用卡',
  ALIPAY: '支付宝',
  WECHAT: '微信支付',
}

const logisticsStatusLabels: Record<LogisticsStatus, string> = {
  COLLECTED: '已揽收',
  IN_TRANSIT: '运输中',
  OUT_FOR_DELIVERY: '派送中',
  DELIVERED: '已签收',
}

const afterSaleResultLabels: Record<NonNullable<AfterSale['result']>, string> = {
  RETURN: '退货',
  REFUND: '退款',
  RETURN_REFUND: '退货并退款',
  EXCHANGE: '换货',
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

function AttachmentLink({ attachment }: { attachment: Attachment }) {
  const [url, setUrl] = useState('')

  useEffect(() => {
    let objectUrl: string | undefined
    let active = true
    void getAfterSaleAttachment(attachment.attachmentId).then((blob) => {
      objectUrl = URL.createObjectURL(blob)
      if (active) setUrl(objectUrl)
    }).catch((error) => {
      console.error('读取售后附件失败:', error)
    })
    return () => {
      active = false
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    }
  }, [attachment.attachmentId])

  return url
    ? <a href={url} target="_blank" rel="noreferrer">{attachment.originalName}</a>
    : <Typography.Text type="secondary">{attachment.originalName}（加载中）</Typography.Text>
}

function AfterSaleForm({
  order,
  item,
  onClose,
  onSubmitted,
}: {
  order: ChallengeCOrder
  item: ChallengeCOrderItem
  onClose: () => void
  onSubmitted: (afterSale: AfterSale) => void
}) {
  const [quantity, setQuantity] = useState('1')
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [fileList, setFileList] = useState<UploadFile[]>([])
  const [uploaded, setUploaded] = useState<Record<string, Attachment>>({})
  const [submitting, setSubmitting] = useState(false)
  const [lastRequest, setLastRequest] = useState<{ signature: string; key: string }>()

  const submit = async () => {
    const trimmedTitle = title.trim()
    if (!trimmedTitle) {
      message.error('请填写标题')
      return
    }
    if (!/^[1-9]\d*$/.test(quantity) || BigInt(quantity) > BigInt(item.quantity)) {
      message.error(`售后数量须为 1 至 ${item.quantity} 的正整数`)
      return
    }
    setSubmitting(true)
    try {
      const currentUploads = { ...uploaded }
      for (const file of fileList) {
        if (currentUploads[file.uid] || !file.originFileObj) continue
        const result = await uploadAfterSaleAttachment(file.originFileObj)
        currentUploads[file.uid] = result.data
        setUploaded(currentUploads)
      }
      const attachmentIds = fileList
        .map((file) => currentUploads[file.uid]?.attachmentId)
        .filter((id): id is string => Boolean(id))
      const input = {
        quantity,
        title: trimmedTitle,
        ...(description.trim() ? { description: description.trim() } : {}),
        ...(attachmentIds.length ? { attachmentIds } : {}),
      }
      const signature = JSON.stringify(input)
      const key = lastRequest?.signature === signature ? lastRequest.key : createIdempotencyKey()
      setLastRequest({ signature, key })
      const response = await createMyAfterSale(order.orderId, item.orderItemId, input, key)
      message.success(response.message || '售后申请已提交')
      onSubmitted(response.data)
    } catch (error) {
      console.error('提交售后申请失败:', error)
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Modal
      title={`申请售后：${item.productName}`}
      open
      onCancel={onClose}
      onOk={() => void submit()}
      okText="提交申请"
      cancelText="取消"
      confirmLoading={submitting}
      destroyOnClose
    >
      <Space direction="vertical" style={{ width: '100%' }}>
        <Typography.Text>商品购买数量：{item.quantity}</Typography.Text>
        <label>
          售后数量
          <Input
            aria-label="售后数量"
            value={quantity}
            onChange={(event) => setQuantity(event.target.value)}
            inputMode="numeric"
          />
        </label>
        <label>
          标题（必填）
          <Input value={title} onChange={(event) => setTitle(event.target.value)} />
        </label>
        <label>
          描述（选填）
          <Input.TextArea rows={3} value={description} onChange={(event) => setDescription(event.target.value)} />
        </label>
        <div>
          <Typography.Text>图片（选填）</Typography.Text>
          <Upload
            multiple
            fileList={fileList}
            beforeUpload={() => false}
            onChange={({ fileList: nextFileList }) => setFileList(nextFileList)}
          >
            <Button>选择图片</Button>
          </Upload>
        </div>
      </Space>
    </Modal>
  )
}

export default function BuyerHistoryPage() {
  const navigate = useNavigate()
  const [result, setResult] = useState<ChallengeCOrderPage>()
  const [page, setPage] = useState(1)
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState(false)
  const [retryCount, setRetryCount] = useState(0)
  const [detail, setDetail] = useState<ChallengeCOrder>()
  const [detailLoading, setDetailLoading] = useState(false)
  const [cancelTarget, setCancelTarget] = useState<Order>()
  const [cancelReason, setCancelReason] = useState('')
  const [cancelSubmitting, setCancelSubmitting] = useState(false)
  const [receiptTarget, setReceiptTarget] = useState<ChallengeCOrder>()
  const [receiptSubmitting, setReceiptSubmitting] = useState(false)
  const [logistics, setLogistics] = useState<Logistics>()
  const [logisticsLoading, setLogisticsLoading] = useState(false)
  const [afterSaleTarget, setAfterSaleTarget] = useState<{ order: ChallengeCOrder; item: ChallengeCOrderItem }>()
  const [afterSaleDetail, setAfterSaleDetail] = useState<AfterSale>()
  const [afterSaleDetailLoading, setAfterSaleDetailLoading] = useState(false)

  const load = async () => {
    setLoading(true)
    setLoadError(false)
    try {
      setResult(await getMyOrders(page, PAGE_SIZE))
    } catch (error) {
      console.error('获取订单历史失败:', error)
      setLoadError(true)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => { void load() }, [page, retryCount])

  const openDetail = async (orderId: string) => {
    setDetailLoading(true)
    setDetail(undefined)
    setLogistics(undefined)
    try {
      setDetail(await getMyOrder(orderId))
    } catch (error) {
      console.error('获取订单详情失败:', error)
    } finally {
      setDetailLoading(false)
    }
  }

  const loadLogistics = async (orderId: string) => {
    setLogisticsLoading(true)
    try {
      setLogistics(await getMyLogistics(orderId))
    } catch (error) {
      console.error('获取物流信息失败:', error)
    } finally {
      setLogisticsLoading(false)
    }
  }

  const performCancel = async () => {
    if (!cancelTarget) return
    const order = cancelTarget
    setCancelSubmitting(true)
    try {
      const response = await cancelMyOrder(order.orderId, order.status, cancelReason)
      message.success(response.message)
      setCancelTarget(undefined)
      setCancelReason('')
      await load()
      if (detail?.orderId === order.orderId) await openDetail(order.orderId)
    } catch (error) {
      console.error('取消订单失败:', error)
      if (error instanceof ApiError && [40904, 40911].includes(error.code ?? 0)) {
        await load()
        setCancelTarget(undefined)
        setCancelReason('')
      }
    } finally {
      setCancelSubmitting(false)
    }
  }

  const confirmReceipt = async () => {
    if (!receiptTarget) return
    setReceiptSubmitting(true)
    try {
      const response = await confirmMyOrderReceipt(receiptTarget.orderId)
      message.success(response.message || '已确认收货')
      const orderId = receiptTarget.orderId
      setReceiptTarget(undefined)
      await load()
      if (detail?.orderId === orderId) await openDetail(orderId)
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

  const statusTag = (order: Order) => (
    <Space direction="vertical" size={2}>
      <Tag color={statusColor(order.status)}>{statusLabels[order.status]}</Tag>
      {order.payment?.status === 'PAID' && <Typography.Text type="secondary">支付状态：已支付</Typography.Text>}
    </Space>
  )

  return (
    <main style={{ maxWidth: 1100, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <div>
          <Typography.Title level={2} style={{ margin: 0 }}>订单历史</Typography.Title>
          <Link to="/me/account">返回买家账户</Link>
        </div>
        <Card>
          {loading ? <div style={{ padding: 48, textAlign: 'center' }}><Spin /></div> :
            loadError ? <Alert type="error" showIcon message="订单历史加载失败。" action={<Button onClick={() => setRetryCount((count) => count + 1)}>重试</Button>} /> :
            !result?.items.length ? <Empty description="暂无订单" /> : (
              <>
                <Table<ChallengeCOrder>
                  rowKey="orderId"
                  dataSource={result.items}
                  pagination={false}
                  scroll={{ x: 1000 }}
                  columns={[
                    { title: '订单号', dataIndex: 'orderNo', key: 'orderNo' },
                    {
                      title: '商品',
                      key: 'items',
                      render: (_, order) => order.items.map((item) => `${item.productName} × ${item.quantity}`).join('、'),
                    },
                    { title: '总金额', dataIndex: 'totalAmount', key: 'totalAmount', render: (amount: string) => `¥${amount}` },
                    { title: '状态', key: 'status', render: (_, order) => statusTag(order) },
                    { title: '下单时间', dataIndex: 'createdAt', key: 'createdAt', render: formatDate },
                    {
                      title: '操作',
                      key: 'actions',
                      render: (_, order) => (
                        <Space wrap>
                          <Button type="link" onClick={() => void openDetail(order.orderId)}>详情</Button>
                          {order.allowedActions.includes('PAY') && (
                            <Button type="link" onClick={() => navigate(`/me/orders/${encodeURIComponent(order.orderId)}/pay`)}>去支付</Button>
                          )}
                          {order.allowedActions.includes('VIEW_LOGISTICS') && (
                            <Button type="link" onClick={() => {
                              void openDetail(order.orderId)
                              void loadLogistics(order.orderId)
                            }}>查看物流</Button>
                          )}
                          {order.allowedActions.includes('CONFIRM_RECEIPT') && (
                            <Button type="link" onClick={() => setReceiptTarget(order)}>确认收货</Button>
                          )}
                          {order.allowedActions.includes('CANCEL') && (
                            <Button
                              danger
                              type="link"
                              onClick={() => {
                                setCancelReason('')
                                setCancelTarget(order)
                              }}
                            >
                              取消订单
                            </Button>
                          )}
                        </Space>
                      ),
                    },
                  ]}
                />
                <Pagination style={{ marginTop: 20 }} current={page} pageSize={PAGE_SIZE} total={result.total} onChange={setPage} />
              </>
            )}
        </Card>
      </Space>

      <Modal
        title="订单详情"
        open={Boolean(detail) || detailLoading}
        footer={<Button onClick={() => setDetail(undefined)}>关闭</Button>}
        onCancel={() => setDetail(undefined)}
        width={820}
      >
        {detailLoading ? <div style={{ padding: 32, textAlign: 'center' }}><Spin /></div> : detail && (
          <Space direction="vertical" size="middle" style={{ width: '100%' }}>
            <Descriptions column={2} bordered size="small">
              <Descriptions.Item label="订单号">{detail.orderNo}</Descriptions.Item>
              <Descriptions.Item label="状态">{statusTag(detail)}</Descriptions.Item>
              <Descriptions.Item label="下单时间">{formatDate(detail.createdAt)}</Descriptions.Item>
              <Descriptions.Item label="订单总额">¥{detail.totalAmount}</Descriptions.Item>
              <Descriptions.Item label="支付状态">{detail.payment?.status === 'PAID' ? '已支付' : detail.payment?.status === 'UNPAID' ? '待支付' : '—'}</Descriptions.Item>
              <Descriptions.Item label="支付方式">{detail.payment?.method ? paymentMethodLabels[detail.payment.method] : '—'}</Descriptions.Item>
              <Descriptions.Item label="收货人">{detail.deliveryAddress?.recipient ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="联系电话">{detail.deliveryAddress?.phone ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="配送地址" span={2}>
                {detail.deliveryAddress ? `${detail.deliveryAddress.region} ${detail.deliveryAddress.detail}` : '—'}
              </Descriptions.Item>
              <Descriptions.Item label="取消发起方">
                {detail.cancelledBy === 'CUSTOMER' ? '客户' : detail.cancelledBy === 'SELLER' ? '商家' : '—'}
              </Descriptions.Item>
              <Descriptions.Item label="取消时间">{detail.cancelledAt ? formatDate(detail.cancelledAt) : '—'}</Descriptions.Item>
              <Descriptions.Item label="取消原因" span={2}>{detail.cancelReason || '—'}</Descriptions.Item>
            </Descriptions>
            {detail.refunds?.length ? (
              <Card size="small" title="退款记录">
                {detail.refunds.map((refund) => (
                  <Typography.Paragraph key={refund.refundId} style={{ marginBottom: 4 }}>
                    已退款 ¥{refund.amount}（{refund.description}，{formatDate(refund.refundedAt)}）
                  </Typography.Paragraph>
                ))}
              </Card>
            ) : null}
            {logisticsLoading ? <Spin /> : logistics && (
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
                {
                  title: '售后',
                  key: 'afterSale',
                  render: (_, item: ChallengeCOrderItem) => item.afterSaleId ? (
                    <Button type="link" onClick={() => void openAfterSaleDetail(item.afterSaleId!)}>
                      查看申请
                    </Button>
                  ) : detail.allowedActions.includes('APPLY_AFTER_SALE') && item.orderItemId ? (
                    <Button type="link" onClick={() => setAfterSaleTarget({ order: detail, item })}>申请售后</Button>
                  ) : '—',
                },
              ]}
            />
          </Space>
        )}
      </Modal>

      <Modal
        title="取消整张订单"
        open={Boolean(cancelTarget)}
        onCancel={() => setCancelTarget(undefined)}
        onOk={() => void performCancel()}
        okText="确认取消"
        cancelText="返回"
        okButtonProps={{ danger: true }}
        confirmLoading={cancelSubmitting}
      >
        <Space direction="vertical" style={{ width: '100%' }}>
          <Typography.Text>
            确认取消订单 {cancelTarget?.orderNo}？取消后不能恢复，不会把商品加回购物车。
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
        open={Boolean(receiptTarget)}
        onCancel={() => setReceiptTarget(undefined)}
        onOk={() => void confirmReceipt()}
        okText="确认收货"
        cancelText="返回"
        confirmLoading={receiptSubmitting}
      >
        <Typography.Text>
          确认收到订单 {receiptTarget?.orderNo} 的商品？确认后订单将进入交易完成。
        </Typography.Text>
      </Modal>

      {afterSaleTarget && (
        <AfterSaleForm
          key={`${afterSaleTarget.order.orderId}:${afterSaleTarget.item.orderItemId}`}
          order={afterSaleTarget.order}
          item={afterSaleTarget.item}
          onClose={() => setAfterSaleTarget(undefined)}
          onSubmitted={async () => {
            const orderId = afterSaleTarget.order.orderId
            setAfterSaleTarget(undefined)
            await load()
            await openDetail(orderId)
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
          <Space direction="vertical" style={{ width: '100%' }}>
            <Descriptions column={1} bordered size="small">
              <Descriptions.Item label="商品">{afterSaleDetail.productName}</Descriptions.Item>
              <Descriptions.Item label="标题">{afterSaleDetail.title}</Descriptions.Item>
              <Descriptions.Item label="描述">{afterSaleDetail.description || '—'}</Descriptions.Item>
              <Descriptions.Item label="数量">{afterSaleDetail.quantity}</Descriptions.Item>
              <Descriptions.Item label="状态">{afterSaleDetail.status === 'PENDING' ? '待处理' : '已处理'}</Descriptions.Item>
              <Descriptions.Item label="提交时间">{formatDate(afterSaleDetail.submittedAt)}</Descriptions.Item>
              <Descriptions.Item label="处理结果">{afterSaleDetail.result ? afterSaleResultLabels[afterSaleDetail.result] : '待商家登记'}</Descriptions.Item>
              <Descriptions.Item label="处理时间">{afterSaleDetail.processedAt ? formatDate(afterSaleDetail.processedAt) : '—'}</Descriptions.Item>
              {afterSaleDetail.refund && (
                <Descriptions.Item label="退款记录">已退款 ¥{afterSaleDetail.refund.amount}（{afterSaleDetail.refund.description}）</Descriptions.Item>
              )}
            </Descriptions>
            {afterSaleDetail.images.map((attachment) => (
              <AttachmentLink key={attachment.attachmentId} attachment={attachment} />
            ))}
          </Space>
        )}
      </Modal>

    </main>
  )
}
