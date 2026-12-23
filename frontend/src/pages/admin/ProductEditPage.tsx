import { useEffect, useState } from 'react'
import { Alert, Button, Card, Cascader, Form, Input, Popconfirm, Space, Spin, Switch, Typography, message } from 'antd'
import { useNavigate, useParams } from 'react-router-dom'
import { getCategoryTree } from '../../api/catalog'
import { getAdminProduct, setProductOffline, setProductOnline, updateProduct } from '../../api/admin'
import type { CategoryTreeItem } from '../../types/common'
import type { Product } from '../../types/product'

interface EditValues {
  stock?: string
  category: number[]
  sku: string
  spuCode: string
  attributes: Array<{ key?: string; value?: string }>
  requiresCustomization: boolean
}

export default function ProductEditPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const [form] = Form.useForm<EditValues>()
  const [product, setProduct] = useState<Product>()
  const [categories, setCategories] = useState<CategoryTreeItem[]>([])
  const [loading, setLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const [loadError, setLoadError] = useState(false)
  const [previewValues, setPreviewValues] = useState<EditValues>()

  useEffect(() => {
    if (!id || !/^\d+$/.test(id)) {
      setLoading(false)
      return
    }
    Promise.all([getAdminProduct(id), getCategoryTree()])
      .then(([item, tree]) => {
        setProduct(item)
        setCategories(tree)
        const path = tree.flatMap((parent) =>
          (parent.children ?? []).filter((child) => child.id === item.category2Id).map((child) => [parent.id, child.id]),
        )[0]
        const values: EditValues = {
          stock: item.stock ?? '0',
          category: path,
          sku: item.sku,
          spuCode: item.spuCode,
          attributes: Object.entries(item.attributes).map(([key, value]) => ({ key, value })),
          requiresCustomization: item.requiresCustomization,
        }
        form.setFieldsValue(values)
        setPreviewValues(values)
      })
      .catch((error) => {
        console.error('获取商品信息失败:', error)
        setLoadError(true)
      })
      .finally(() => setLoading(false))
  }, [id, form])

  const save = async (values: EditValues) => {
    if (!product || values.category?.length !== 2) return
    const attributes: Record<string, string> = {}
    for (const attribute of values.attributes ?? []) {
      const key = attribute.key?.trim()
      if (!key) continue
      if (Object.prototype.hasOwnProperty.call(attributes, key)) {
        message.error(`商品属性名重复：${key}`)
        return
      }
      attributes[key] = attribute.value?.trim() ?? ''
    }

    try {
      setSaving(true)
      await updateProduct(product.id, {
        ...(product.sellingMode === 'FIXED_PRICE' ? { stock: values.stock } : {}),
        category2Id: values.category[1],
        sku: values.sku,
        spuCode: values.spuCode,
        attributes,
        requiresCustomization: values.requiresCustomization,
      })
      message.success('商品信息已更新')
      navigate('/admin/products')
    } catch (error) {
      console.error('更新商品失败:', error)
    } finally {
      setSaving(false)
    }
  }

  const changeListing = async (online: boolean) => {
    if (!product) return
    try {
      setSaving(true)
      if (online) await setProductOnline(product.id)
      else await setProductOffline(product.id)
      message.success(online ? '商品已上架' : '商品已下架')
      navigate('/admin/products')
    } catch (error) {
      console.error('更新商品状态失败:', error)
    } finally {
      setSaving(false)
    }
  }

  if (loading) return <div style={{ padding: 64, textAlign: 'center' }}><Spin size="large" /></div>
  if (!product) return <main style={{ maxWidth: 720, margin: '0 auto', padding: 24 }}><Card>{loadError ? <Alert type="error" showIcon message="商品信息加载失败，请刷新后重试。" /> : '商品不存在。'}</Card></main>

  const categoryOptions = categories.map((parent) => ({
    value: parent.id,
    label: parent.name,
    children: (parent.children ?? []).map((child) => ({ value: child.id, label: child.name })),
  }))
  const previewAttributes = Object.fromEntries(
    (previewValues?.attributes ?? [])
      .filter((attribute) => attribute.key?.trim())
      .map((attribute) => [attribute.key!.trim(), attribute.value ?? '']),
  )

  return (
    <main style={{ maxWidth: 720, margin: '0 auto', padding: 24 }}>
      <Card title={`维护商品：${product.name}`}>
        <Typography.Paragraph>
          {product.sellingMode === 'AUCTION'
            ? '拍卖商品不能修改库存或上下架。名称、价格、描述和图片不可原地修改。'
            : '名称、价格、描述和图片不可原地修改；需要变更时请下架后重新发布。'}
        </Typography.Paragraph>
        {product.sellingMode === 'FIXED_PRICE' && product.status === 'OFFLINE' && (
          <Typography.Paragraph type="secondary">
            库存恢复为正数不会自动上架；确认库存后请使用“手动上架”操作。
          </Typography.Paragraph>
        )}
        <Form
          form={form}
          layout="vertical"
          onFinish={save}
          onValuesChange={(_, values) => setPreviewValues(values)}
        >
          {product.sellingMode === 'FIXED_PRICE' && (
            <Form.Item label="库存数量" name="stock" rules={[{ required: true, message: '请输入库存' }, { pattern: /^(0|[1-9][0-9]*)$/, message: '库存不能为负数，请输入非负整数。' }]}>
              <Input inputMode="numeric" />
            </Form.Item>
          )}
          <Form.Item label="二级类目" name="category" rules={[{ required: true, message: '请选择二级类目' }]}>
            <Cascader options={categoryOptions} placeholder="请选择一级及二级类目" />
          </Form.Item>
          <Form.Item label="SKU" name="sku" rules={[{ required: true, whitespace: true, message: '请输入唯一 SKU' }, { max: 64, message: 'SKU 不能超过 64 个字符' }]}>
            <Input maxLength={64} />
          </Form.Item>
          <Form.Item label="SPU 编码" name="spuCode" rules={[{ required: true, whitespace: true, message: '请输入 SPU 编码' }, { max: 64, message: 'SPU 编码不能超过 64 个字符' }]}>
            <Input maxLength={64} />
          </Form.Item>
          <Form.List name="attributes">
            {(fields, { add, remove }) => (
              <Space direction="vertical" style={{ width: '100%' }}>
                <Typography.Text strong>单值商品属性</Typography.Text>
                {fields.map(({ key, name, ...restField }) => (
                  <Space key={key} align="start" wrap>
                    <Form.Item
                      {...restField}
                      name={[name, 'key']}
                      rules={[{ required: true, whitespace: true, message: '请输入属性名' }]}
                    >
                      <Input placeholder="属性名，如颜色" />
                    </Form.Item>
                    <Form.Item
                      {...restField}
                      name={[name, 'value']}
                      rules={[{ required: true, whitespace: true, message: '请输入属性值' }]}
                    >
                      <Input placeholder="属性值，如红色" />
                    </Form.Item>
                    <Button danger onClick={() => remove(name)}>删除</Button>
                  </Space>
                ))}
                <Button onClick={() => add({ key: '', value: '' })}>添加属性</Button>
              </Space>
            )}
          </Form.List>
          <Form.Item label="自由定制品" name="requiresCustomization" valuePropName="checked">
            <Switch checkedChildren="需回 Web 下单" unCheckedChildren="标准商品" />
          </Form.Item>
          <Space wrap>
            <Button type="primary" htmlType="submit" loading={saving}>保存商品信息</Button>
            {product.sellingMode === 'FIXED_PRICE' && product.status === 'ONLINE' && (
              <Popconfirm title="下架该商品？已下单订单仍可继续履约。" onConfirm={() => changeListing(false)} okText="下架" cancelText="取消">
                <Button danger loading={saving}>手动下架</Button>
              </Popconfirm>
            )}
            {product.sellingMode === 'FIXED_PRICE' && product.status === 'OFFLINE' && (
              <Space direction="vertical" size={4}>
                <Popconfirm
                  title="上架该商品？"
                  onConfirm={() => changeListing(true)}
                  okText="上架"
                  cancelText="取消"
                >
                  <Button disabled={product.stock === '0'} loading={saving}>
                    手动上架
                  </Button>
                </Popconfirm>
                {product.stock === '0' && (
                  <Typography.Text type="secondary">库存必须大于 0 才能上架。</Typography.Text>
                )}
              </Space>
            )}
          </Space>
        </Form>
      </Card>
      <Card title="Agent+ 目录预览" style={{ marginTop: 16 }}>
        <Typography.Paragraph type="secondary">
          每个商品行拥有独立 ID；同款变体可使用相同 SPU，并以不同 SKU 和单值属性区分。
        </Typography.Paragraph>
        <pre style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere', marginBottom: 0 }}>
          {JSON.stringify({
            id: product.id,
            sku: previewValues?.sku ?? product.sku,
            spu_code: previewValues?.spuCode ?? product.spuCode,
            attributes: previewAttributes,
            requires_customization: previewValues?.requiresCustomization ?? product.requiresCustomization,
          }, null, 2)}
        </pre>
      </Card>
    </main>
  )
}
