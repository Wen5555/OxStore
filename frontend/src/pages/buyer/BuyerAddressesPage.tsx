import { useEffect, useState } from 'react'
import { Alert, Button, Card, Checkbox, Empty, Form, Input, Modal, Space, Spin, Tag, Typography, message } from 'antd'
import { Link } from 'react-router-dom'
import {
  createMyAddress,
  deleteMyAddress,
  getMyAddresses,
  setMyDefaultAddress,
  updateMyAddress,
} from '../../api/challengeC'
import type { Address, AddressInput } from '../../types/challengeC'

interface AddressFormValues {
  recipient: string
  phone: string
  region?: string
  detail: string
  isDefault?: boolean
}

export default function BuyerAddressesPage() {
  const [form] = Form.useForm<AddressFormValues>()
  const [addresses, setAddresses] = useState<Address[]>([])
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState(false)
  const [retryCount, setRetryCount] = useState(0)
  const [editing, setEditing] = useState<Address>()
  const [formOpen, setFormOpen] = useState(false)
  const [saving, setSaving] = useState(false)
  const [busyId, setBusyId] = useState<string>()

  const load = async () => {
    setLoading(true)
    setLoadError(false)
    try {
      setAddresses(await getMyAddresses())
    } catch (error) {
      console.error('获取收货地址失败:', error)
      setLoadError(true)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => { void load() }, [retryCount])

  const openNewAddress = () => {
    setEditing(undefined)
    form.resetFields()
    form.setFieldsValue({ isDefault: false })
    setFormOpen(true)
  }

  const openEditAddress = (address: Address) => {
    setEditing(address)
    form.setFieldsValue(address)
    setFormOpen(true)
  }

  const saveAddress = async () => {
    try {
      const values = await form.validateFields()
      const input: AddressInput = {
        recipient: values.recipient.trim(),
        phone: values.phone.trim(),
        region: values.region?.trim() ?? '',
        detail: values.detail.trim(),
        ...(!editing ? { isDefault: values.isDefault ?? false } : {}),
      }
      setSaving(true)
      const response = editing
        ? await updateMyAddress(editing.addressId, input)
        : await createMyAddress(input)
      if (response.message) message.success(response.message)
      setFormOpen(false)
      setEditing(undefined)
      await load()
    } catch (error) {
      if (typeof error === 'object' && error !== null && 'errorFields' in error) return
      console.error('保存收货地址失败:', error)
      await load()
    } finally {
      setSaving(false)
    }
  }

  const makeDefault = async (address: Address) => {
    setBusyId(address.addressId)
    try {
      const response = await setMyDefaultAddress(address.addressId)
      if (response.message) message.success(response.message)
      await load()
    } catch (error) {
      console.error('设置默认收货地址失败:', error)
      await load()
    } finally {
      setBusyId(undefined)
    }
  }

  const removeAddress = (address: Address) => {
    Modal.confirm({
      title: '删除收货地址',
      content: `确定删除「${address.recipient}」的收货地址吗？`,
      okText: '删除',
      cancelText: '取消',
      okButtonProps: { danger: true },
      onOk: async () => {
        setBusyId(address.addressId)
        try {
          const response = await deleteMyAddress(address.addressId)
          if (response.message) message.success(response.message)
          await load()
        } catch (error) {
          console.error('删除收货地址失败:', error)
          await load()
        } finally {
          setBusyId(undefined)
        }
      },
    })
  }

  return (
    <main style={{ maxWidth: 900, margin: '0 auto', padding: 24 }}>
      <Space direction="vertical" size="large" style={{ width: '100%' }}>
        <div>
          <Typography.Title level={2} style={{ margin: 0 }}>收货地址</Typography.Title>
          <Link to="/me/account">返回买家账户</Link>
        </div>
        <Card
          title="我的收货地址"
          extra={<Button type="primary" onClick={openNewAddress}>新增地址</Button>}
        >
          {loading ? <div style={{ padding: 48, textAlign: 'center' }}><Spin /></div> :
            loadError ? <Alert
              type="error"
              showIcon
              message="收货地址加载失败。"
              action={<Button onClick={() => setRetryCount((count) => count + 1)}>重试</Button>}
            /> :
            addresses.length === 0 ? <Empty description="暂无收货地址" /> : (
              <Space direction="vertical" style={{ width: '100%' }}>
                {addresses.map((address) => (
                  <Card key={address.addressId} size="small">
                    <Space direction="vertical" style={{ width: '100%' }}>
                      <Space wrap>
                        <Typography.Text strong>{address.recipient}</Typography.Text>
                        <Typography.Text>{address.phone}</Typography.Text>
                        {address.isDefault && <Tag color="blue">默认地址</Tag>}
                      </Space>
                      <Typography.Text>{[address.region, address.detail].filter(Boolean).join(' ')}</Typography.Text>
                      <Space wrap>
                        {!address.isDefault && (
                          <Button
                            loading={busyId === address.addressId}
                            onClick={() => void makeDefault(address)}
                          >
                            设为默认
                          </Button>
                        )}
                        <Button onClick={() => openEditAddress(address)}>编辑</Button>
                        <Button
                          danger
                          loading={busyId === address.addressId}
                          onClick={() => removeAddress(address)}
                        >
                          删除
                        </Button>
                      </Space>
                    </Space>
                  </Card>
                ))}
              </Space>
            )}
        </Card>
      </Space>

      <Modal
        title={editing ? '编辑收货地址' : '新增收货地址'}
        open={formOpen}
        onCancel={() => setFormOpen(false)}
        onOk={() => void saveAddress()}
        okText="保存"
        cancelText="取消"
        confirmLoading={saving}
        destroyOnClose
      >
        <Form form={form} layout="vertical">
          <Form.Item
            name="recipient"
            label="收货人"
            rules={[{ required: true, whitespace: true, message: '请输入收货人' }]}
          >
            <Input />
          </Form.Item>
          <Form.Item
            name="phone"
            label="电话"
            rules={[{ required: true, whitespace: true, message: '请输入电话' }]}
          >
            <Input />
          </Form.Item>
          <Form.Item name="region" label="省市区">
            <Input />
          </Form.Item>
          <Form.Item
            name="detail"
            label="详细地址"
            rules={[{ required: true, whitespace: true, message: '请输入详细地址' }]}
          >
            <Input.TextArea rows={3} />
          </Form.Item>
          {!editing && (
            <Form.Item name="isDefault" valuePropName="checked">
              <Checkbox>设为默认地址</Checkbox>
            </Form.Item>
          )}
        </Form>
      </Modal>
    </main>
  )
}
