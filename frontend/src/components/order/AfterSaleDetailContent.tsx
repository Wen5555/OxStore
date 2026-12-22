import { Descriptions, Space } from 'antd'
import type { AfterSale } from '../../types/challengeC'
import AttachmentLink from './AttachmentLink'
import { afterSaleResultLabels, formatDate } from './orderPresentation'

export default function AfterSaleDetailContent({ afterSale }: { afterSale: AfterSale }) {
  return (
    <Space direction="vertical" style={{ width: '100%' }}>
      <Descriptions column={1} bordered size="small">
        <Descriptions.Item label="商品">{afterSale.productName}</Descriptions.Item>
        <Descriptions.Item label="标题">{afterSale.title}</Descriptions.Item>
        <Descriptions.Item label="描述">{afterSale.description || '—'}</Descriptions.Item>
        <Descriptions.Item label="数量">{afterSale.quantity}</Descriptions.Item>
        <Descriptions.Item label="状态">{afterSale.status === 'PENDING' ? '待处理' : '已处理'}</Descriptions.Item>
        <Descriptions.Item label="提交时间">{formatDate(afterSale.submittedAt)}</Descriptions.Item>
        <Descriptions.Item label="处理结果">{afterSale.result ? afterSaleResultLabels[afterSale.result] : '待商家登记'}</Descriptions.Item>
        <Descriptions.Item label="处理时间">{afterSale.processedAt ? formatDate(afterSale.processedAt) : '—'}</Descriptions.Item>
        {afterSale.refund && (
          <Descriptions.Item label="退款记录">已退款 ¥{afterSale.refund.amount}（{afterSale.refund.description}）</Descriptions.Item>
        )}
      </Descriptions>
      {afterSale.images.map((attachment) => (
        <AttachmentLink key={attachment.attachmentId} attachment={attachment} />
      ))}
    </Space>
  )
}
