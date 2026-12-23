import { useEffect, useState } from 'react'
import { Typography } from 'antd'
import { getAfterSaleAttachment } from '../../api/challengeC'
import type { Attachment } from '../../types/challengeC'

export default function AttachmentLink({ attachment }: { attachment: Attachment }) {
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
