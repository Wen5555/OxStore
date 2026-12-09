import { useEffect, useState } from 'react'
import { Alert, Button, Card, Descriptions, Empty, Modal, Pagination, Select, Space, Spin, Table, Tag, Typography, message } from 'antd'
import {
  getAdminAfterSale,
  getAdminAfterSales,
  getAfterSaleAttachment,
  registerAdminAfterSaleResult,
} from '../../api/challengeC'
import type { AfterSale, AfterSaleResult } from '../../types/challengeC'
import type { Page } from '../../types/common'

const PAGE_SIZE = 10

const resultLabels: Record<AfterSaleResult, string> = {
  RETURN: '退货',
  REFUND: '退款',
  RETURN_REFUND: '退货并退款',
  EXCHANGE: '换货',
}

function formatDate(value: string) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN')
}

export default function AdminAfterSalesPage() {
  const [data, setData] = useState<Page<AfterSale>>()
  const [page, setPage] = useState(1)
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState(false)
  const [retryCount, setRetryCount] = useState(0)
  const [detail, setDetail] = useState<AfterSale>()
  const [detailLoading, setDetailLoading] = useState(false)
  const [resultTarget, setResultTarget] = useState<AfterSale>()
  const [selectedResult, setSelectedResult] = useState<AfterSaleResult>('RETURN_REFUND')
  const [savingResult, setSavingResult] = useState(false)

  const load = async () => {
    setLoading(true)
    setLoadError(false)
    try {
      setData(await getAdminAfterSales(page, PAGE_SIZE))
    } catch (error) {
      console.error('获取售后申请列表失败:', error)
      setLoadError(true)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => { void load() }, [page, retryCount])

  const openDetail = async (afterSaleId: string) => {
    setDetail(undefined)
    setDetailLoading(true)
    try {
      setDetail(await getAdminAfterSale(afterSaleId))
    } catch (error) {
      console.error('获取售后申请详情失败:', error)
    } finally {
      setDetailLoading(false)
    }
  }

  const downloadAttachment = async (afterSale: AfterSale, attachmentId: string, fileName: string) => {
    try {
      const blob = await getAfterSaleAttachment(attachmentId, true)
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = fileName
      document.body.append(link)
      link.click()
      link.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 0)
    } catch (error) {
      console.error(`下载售后附件失败（${afterSale.afterSaleId}）:`, error)
    }
  }

  const submitResult = async () => {
    if (!resultTarget) return
    setSavingResult(true)
    try {
      const response = await registerAdminAfterSaleResult(resultTarget.afterSaleId, selectedResult)
      message.success(response.message || '售后结果已登记')
      const afterSaleId = resultTarget.afterSaleId
      setResultTarget(undefined)
      await load()
      if (detail?.afterSaleId === afterSaleId) await openDetail(afterSaleId)
    } catch (error) {
      console.error('登记售后结果失败:', error)
    } finally {
      setSavingResult(false)
    }
  }

  return (
    <main style={{ maxWidth: 1300, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <div>
          <Typography.Title level={2} style={{ margin: 0 }}>售后管理</Typography.Title>
          <Typography.Paragraph type="secondary" style={{ marginBottom: 0 }}>
            查看售后申请与附件，并为待处理申请登记结果。退款金额由订单明细快照计算。
          </Typography.Paragraph>
        </div>
        <Card>
          {loadError ? (
            <Alert
              type="error"
              showIcon
              message="售后申请列表加载失败。"
              action={<Button onClick={() => setRetryCount((count) => count + 1)}>重试</Button>}
            />
          ) : !loading && !data?.items.length ? (
            <Empty description="暂无售后申请" />
          ) : (
            <>
              <Table<AfterSale>
                rowKey="afterSaleId"
                loading={loading}
                dataSource={data?.items ?? []}
                pagination={false}
                scroll={{ x: 1100 }}
                columns={[
                  { title: '订单号', dataIndex: 'orderNo', key: 'orderNo' },
                  { title: '顾客', dataIndex: 'customerName', key: 'customerName' },
                  { title: '商品', dataIndex: 'productName', key: 'productName' },
                  { title: '数量', dataIndex: 'quantity', key: 'quantity' },
                  { title: '申请标题', dataIndex: 'title', key: 'title' },
                  { title: '提交时间', dataIndex: 'submittedAt', key: 'submittedAt', render: formatDate },
                  {
                    title: '状态',
                    dataIndex: 'status',
                    key: 'status',
                    render: (status: AfterSale['status']) => (
                      <Tag color={status === 'PENDING' ? 'processing' : 'success'}>
                        {status === 'PENDING' ? '待处理' : '已处理'}
                      </Tag>
                    ),
                  },
                  {
                    title: '操作',
                    key: 'actions',
                    render: (_, afterSale) => (
                      <Space>
                        <Button type="link" onClick={() => void openDetail(afterSale.afterSaleId)}>详情</Button>
                        {afterSale.status === 'PENDING' && (
                          <Button type="link" onClick={() => {
                            setSelectedResult('RETURN_REFUND')
                            setResultTarget(afterSale)
                          }}>
                            登记结果
                          </Button>
                        )}
                      </Space>
                    ),
                  },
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
        title="售后申请详情"
        open={Boolean(detail) || detailLoading}
        footer={<Button onClick={() => setDetail(undefined)}>关闭</Button>}
        onCancel={() => setDetail(undefined)}
        width={760}
      >
        {detailLoading ? <div style={{ padding: 32, textAlign: 'center' }}><Spin /></div> : detail && (
          <Space direction="vertical" size="middle" style={{ width: '100%' }}>
            <Descriptions column={2} bordered size="small">
              <Descriptions.Item label="订单号">{detail.orderNo}</Descriptions.Item>
              <Descriptions.Item label="顾客">{detail.customerName}</Descriptions.Item>
              <Descriptions.Item label="商品">{detail.productName}</Descriptions.Item>
              <Descriptions.Item label="申请数量">{detail.quantity}</Descriptions.Item>
              <Descriptions.Item label="标题" span={2}>{detail.title}</Descriptions.Item>
              <Descriptions.Item label="描述" span={2}>{detail.description || '—'}</Descriptions.Item>
              <Descriptions.Item label="提交时间">{formatDate(detail.submittedAt)}</Descriptions.Item>
              <Descriptions.Item label="状态">{detail.status === 'PENDING' ? '待处理' : '已处理'}</Descriptions.Item>
              <Descriptions.Item label="处理结果">
                {detail.result ? resultLabels[detail.result] : '—'}
              </Descriptions.Item>
              <Descriptions.Item label="处理时间">
                {detail.processedAt ? formatDate(detail.processedAt) : '—'}
              </Descriptions.Item>
              {detail.refund && (
                <Descriptions.Item label="退款记录" span={2}>
                  ¥{detail.refund.amount}（{detail.refund.description}）
                </Descriptions.Item>
              )}
              <Descriptions.Item label="附件" span={2}>
                {detail.images.length ? (
                  <Space direction="vertical">
                    {detail.images.map((attachment) => (
                      <Button
                        key={attachment.attachmentId}
                        type="link"
                        onClick={() => void downloadAttachment(detail, attachment.attachmentId, attachment.originalName)}
                      >
                        下载：{attachment.originalName}
                      </Button>
                    ))}
                  </Space>
                ) : '无'}
              </Descriptions.Item>
            </Descriptions>
            {detail.status === 'PENDING' && (
              <Button onClick={() => {
                setSelectedResult('RETURN_REFUND')
                setResultTarget(detail)
              }}>
                登记处理结果
              </Button>
            )}
          </Space>
        )}
      </Modal>

      <Modal
        title="登记售后结果"
        open={Boolean(resultTarget)}
        onCancel={() => setResultTarget(undefined)}
        onOk={() => void submitResult()}
        okText="确认登记"
        cancelText="返回"
        confirmLoading={savingResult}
      >
        <Space direction="vertical" style={{ width: '100%' }}>
          <Typography.Text>订单：{resultTarget?.orderNo}　商品：{resultTarget?.productName}</Typography.Text>
          <Select<AfterSaleResult>
            aria-label="售后结果"
            value={selectedResult}
            onChange={setSelectedResult}
            options={Object.entries(resultLabels).map(([value, label]) => ({ value, label }))}
            style={{ width: '100%' }}
          />
        </Space>
      </Modal>
    </main>
  )
}
