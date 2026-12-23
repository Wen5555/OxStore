import { useCallback, useEffect, useMemo, useState } from 'react'
import { Alert, Button, Card, Input, Modal, Popconfirm, Space, Switch, Table, Tag, Typography, message } from 'antd'
import { DeleteOutlined, EditOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import { createKnowledge, deleteKnowledge, listKnowledge, updateKnowledge } from '../../api/agentAdmin'
import {
  POLICY_CATEGORIES,
  POLICY_CATEGORY_LABELS,
  type KnowledgePolicy,
  type PolicyCategory,
} from '../../types/agentAdmin'

function errorText(error: unknown) {
  return error instanceof Error ? error.message : '未知错误'
}

function formatTime(value: string) {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  return date.toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
}

export default function AgentKnowledgePage() {
  const [rows, setRows] = useState<KnowledgePolicy[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string>()
  const [categoryFilter, setCategoryFilter] = useState<'ALL' | PolicyCategory>('ALL')
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'PUBLISHED' | 'DRAFT'>('ALL')
  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<KnowledgePolicy>()
  const [draftCategory, setDraftCategory] = useState<PolicyCategory>('CUSTOMIZATION')
  const [title, setTitle] = useState('')
  const [content, setContent] = useState('')
  const [published, setPublished] = useState(false)
  const [saving, setSaving] = useState(false)
  const [modalError, setModalError] = useState<string>()
  const [mutatingId, setMutatingId] = useState<number>()

  const load = useCallback(async () => {
    setLoading(true)
    setError(undefined)
    try {
      setRows(await listKnowledge())
    } catch (caught: unknown) {
      setError(errorText(caught))
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    void load()
  }, [load])

  const visibleRows = useMemo(() => rows.filter((row) => {
    if (categoryFilter !== 'ALL' && row.category !== categoryFilter) return false
    if (statusFilter === 'PUBLISHED' && !row.published) return false
    if (statusFilter === 'DRAFT' && row.published) return false
    return true
  }), [rows, categoryFilter, statusFilter])

  const clearDraft = () => {
    setEditing(undefined)
    setDraftCategory('CUSTOMIZATION')
    setTitle('')
    setContent('')
    setPublished(false)
    setModalError(undefined)
  }

  const openCreate = () => {
    clearDraft()
    setModalOpen(true)
  }

  const openEdit = (row: KnowledgePolicy) => {
    setEditing(row)
    setDraftCategory(row.category)
    setTitle(row.title)
    setContent(row.content)
    setPublished(row.published)
    setModalError(undefined)
    setModalOpen(true)
  }

  const closeModal = () => {
    if (saving) return
    setModalOpen(false)
    clearDraft()
  }

  const save = async () => {
    const cleanTitle = title.trim()
    const cleanContent = content.trim()
    if (!cleanTitle || !cleanContent) {
      setModalError('政策标题和政策正文不能为空')
      return
    }
    setSaving(true)
    setModalError(undefined)
    try {
      if (editing) {
        await updateKnowledge(editing.id, { title: cleanTitle, content: cleanContent, published })
      } else {
        await createKnowledge({ category: draftCategory, title: cleanTitle, content: cleanContent, published })
      }
      message.success(editing ? '政策已更新' : '政策已创建')
      setModalOpen(false)
      clearDraft()
      await load()
    } catch (caught: unknown) {
      setModalError(errorText(caught))
    } finally {
      setSaving(false)
    }
  }

  const togglePublished = async (row: KnowledgePolicy) => {
    setMutatingId(row.id)
    setError(undefined)
    try {
      await updateKnowledge(row.id, { title: row.title, content: row.content, published: !row.published })
      await load()
    } catch (caught: unknown) {
      setError(errorText(caught))
    } finally {
      setMutatingId(undefined)
    }
  }

  const remove = async (row: KnowledgePolicy) => {
    setMutatingId(row.id)
    setError(undefined)
    try {
      await deleteKnowledge(row.id)
      await load()
    } catch (caught: unknown) {
      setError(errorText(caught))
    } finally {
      setMutatingId(undefined)
    }
  }

  const columns = [
    {
      title: '分类', key: 'category', width: 120,
      render: (_: unknown, row: KnowledgePolicy) => <Tag color="blue">{POLICY_CATEGORY_LABELS[row.category]}</Tag>,
    },
    { title: '标题', dataIndex: 'title', key: 'title', width: 220 },
    {
      title: '正文', dataIndex: 'content', key: 'content',
      render: (value: string) => <Typography.Paragraph ellipsis={{ rows: 2 }} style={{ marginBottom: 0 }}>{value}</Typography.Paragraph>,
    },
    {
      title: '状态', key: 'published', width: 90,
      render: (_: unknown, row: KnowledgePolicy) => row.published
        ? <Tag color="green">已发布</Tag>
        : <Tag>草稿</Tag>,
    },
    { title: '版本', key: 'version', width: 70, render: (_: unknown, row: KnowledgePolicy) => `v${row.version}` },
    { title: '更新时间', key: 'updatedAt', width: 170, render: (_: unknown, row: KnowledgePolicy) => formatTime(row.updatedAt) },
    {
      title: '操作', key: 'actions', width: 230,
      render: (_: unknown, row: KnowledgePolicy) => (
        <Space size="small">
          <Button size="small" aria-label="编辑" icon={<EditOutlined />} onClick={() => openEdit(row)}>编辑</Button>
          <Button size="small" aria-label={row.published ? '下线' : '发布'} loading={mutatingId === row.id} onClick={() => void togglePublished(row)}>
            {row.published ? '下线' : '发布'}
          </Button>
          <Popconfirm
            title="删除后不可恢复，确定删除？"
            okText="确定删除"
            cancelText="取消"
            okButtonProps={{ 'aria-label': '确定删除' }}
            cancelButtonProps={{ 'aria-label': '取消删除' }}
            onConfirm={() => void remove(row)}
          >
            <Button size="small" danger aria-label="删除" icon={<DeleteOutlined />}>删除</Button>
          </Popconfirm>
        </Space>
      ),
    },
  ]

  return (
    <main className="agent-page" style={{ maxWidth: 1180 }} aria-labelledby="agent-knowledge-title">
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <header>
          <Typography.Title id="agent-knowledge-title" level={2} style={{ marginBottom: 4 }}>Agent 知识库</Typography.Title>
          <Typography.Text type="secondary">
            维护定制、材质工艺、配送、支付、售后五类公开政策。草稿只在这里可见，不会进入智能问答。
          </Typography.Text>
        </header>

        {error && <Alert type="error" showIcon message="政策操作未完成" description={error} />}

        <Card
          title={`知识条目（${visibleRows.length}）`}
          extra={(
            <Space wrap>
              <Button icon={<ReloadOutlined />} loading={loading} onClick={() => void load()}>刷新</Button>
              <Button type="primary" icon={<PlusOutlined />} onClick={openCreate}>新增政策</Button>
            </Space>
          )}
        >
          <Space wrap style={{ marginBottom: 16 }}>
            <label>
              <Typography.Text type="secondary">分类筛选 </Typography.Text>
              <select aria-label="分类筛选" value={categoryFilter} onChange={(event) => setCategoryFilter(event.target.value as 'ALL' | PolicyCategory)}>
                <option value="ALL">全部分类</option>
                {POLICY_CATEGORIES.map((category) => (
                  <option key={category} value={category}>{POLICY_CATEGORY_LABELS[category]}</option>
                ))}
              </select>
            </label>
            <label>
              <Typography.Text type="secondary">状态筛选 </Typography.Text>
              <select aria-label="状态筛选" value={statusFilter} onChange={(event) => setStatusFilter(event.target.value as 'ALL' | 'PUBLISHED' | 'DRAFT')}>
                <option value="ALL">全部状态</option>
                <option value="PUBLISHED">已发布</option>
                <option value="DRAFT">草稿</option>
              </select>
            </label>
          </Space>
          <Table<KnowledgePolicy>
            rowKey="id"
            loading={loading}
            columns={columns}
            dataSource={visibleRows}
            pagination={false}
            locale={{ emptyText: '暂无政策，请点击“新增政策”' }}
            scroll={{ x: 1050 }}
          />
        </Card>
      </Space>

      <Modal
        open={modalOpen}
        title={editing ? '编辑政策' : '新增政策'}
        okText="保存"
        cancelText="取消"
        okButtonProps={{ 'aria-label': '保存' }}
        cancelButtonProps={{ 'aria-label': '取消' }}
        confirmLoading={saving}
        onOk={() => void save()}
        onCancel={closeModal}
        destroyOnClose
      >
        <Space direction="vertical" size="middle" style={{ width: '100%' }}>
          {modalError && <Alert type="error" showIcon message="保存未完成" description={modalError} />}
          <div>
            <Typography.Text strong>政策分类</Typography.Text>
            <select
              aria-label="政策分类"
              disabled={Boolean(editing)}
              value={draftCategory}
              onChange={(event) => setDraftCategory(event.target.value as PolicyCategory)}
              style={{ display: 'block', width: '100%', marginTop: 6, padding: '6px 8px' }}
            >
              {POLICY_CATEGORIES.map((category) => (
                <option key={category} value={category}>{POLICY_CATEGORY_LABELS[category]}</option>
              ))}
            </select>
            {editing && <Typography.Text type="secondary">分类不可修改；换分类请新建条目。</Typography.Text>}
          </div>
          <div>
            <Typography.Text strong>政策标题</Typography.Text>
            <Input aria-label="政策标题" value={title} maxLength={200} onChange={(event) => setTitle(event.target.value)} />
          </div>
          <div>
            <Typography.Text strong>政策正文</Typography.Text>
            <Input.TextArea aria-label="政策正文" rows={6} value={content} maxLength={4000} showCount
              onChange={(event) => setContent(event.target.value)} />
          </div>
          <Space>
            <Switch aria-label="发布状态" checked={published} onChange={setPublished} />
            <Typography.Text>{published ? '发布后供智能问答实时检索' : '保存为草稿，不进入问答'}</Typography.Text>
          </Space>
        </Space>
      </Modal>
    </main>
  )
}
