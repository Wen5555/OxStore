import { useState } from 'react'
import { Button, Input, Modal, Space, Typography, Upload, message } from 'antd'
import type { UploadFile } from 'antd'
import { createIdempotencyKey } from '../../api/challengeB'
import { createMyAfterSale, uploadAfterSaleAttachment } from '../../api/challengeC'
import type { AfterSale, Attachment, ChallengeCOrder, ChallengeCOrderItem } from '../../types/challengeC'

export default function AfterSaleForm({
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
