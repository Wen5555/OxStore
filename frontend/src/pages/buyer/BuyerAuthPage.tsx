import { useEffect, useState } from 'react'
import { Button, Card, Form, Input, Modal, Space, Tabs, Typography, message } from 'antd'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { login, register } from '../../api/auth'
import { loginByPhone, sendPhoneCode, setMyPassword } from '../../api/otp'
import { consumeAuthRedirectMessage, getReturnPath } from '../../utils/navigation'

interface AuthValues {
  username: string
  password: string
  phone?: string
  location?: string
}

interface PasswordValues {
  newPassword: string
  confirmPassword: string
}

const RESEND_COOLDOWN_SECONDS = 60

export default function BuyerAuthPage({ registration = false }: { registration?: boolean }) {
  const [loading, setLoading] = useState(false)
  const [codeSent, setCodeSent] = useState(false)
  const [sending, setSending] = useState(false)
  const [resendSeconds, setResendSeconds] = useState(0)
  const [passwordOpen, setPasswordOpen] = useState(false)
  const [savingPassword, setSavingPassword] = useState(false)
  const [phoneForm] = Form.useForm<{ phone: string; code: string }>()
  const [passwordForm] = Form.useForm<PasswordValues>()
  const navigate = useNavigate()
  const location = useLocation()
  const locationState = location.state as { from?: unknown; tab?: unknown } | null
  const returnTo = getReturnPath(locationState, location.search, '/')
  // 从本人订单链接跳来（登录后要回 /orders/:id）默认落在手机号登录：下单自动建号的买家不知道密码。
  // 刚注册完回到登录页时登记的是密码登录，避免默认页签与刚填的信息不一致。
  const defaultTab: 'password' | 'phone' =
    returnTo.startsWith('/orders/') && locationState?.tab !== 'password' ? 'phone' : 'password'
  const [tabOverride, setTabOverride] = useState<'password' | 'phone' | undefined>(undefined)
  const activeTab = tabOverride ?? defaultTab
  const [passwordPromptKey, setPasswordPromptKey] = useState('')
  const returnToState = returnTo === '/' ? undefined : { from: returnTo }

  useEffect(() => { setTabOverride(undefined) }, [location.key])

  useEffect(() => {
    const authMessage = consumeAuthRedirectMessage()
    if (authMessage) message.error(authMessage)
  }, [])

  useEffect(() => {
    if (resendSeconds <= 0) return
    const timer = window.setTimeout(() => setResendSeconds((seconds) => Math.max(0, seconds - 1)), 1000)
    return () => window.clearTimeout(timer)
  }, [resendSeconds])

  const onFinish = async (values: AuthValues) => {
    try {
      setLoading(true)
      if (registration) {
        await register({
          username: values.username.trim(),
          password: values.password,
          phone: values.phone!.trim(),
          ...(values.location?.trim() ? { location: values.location.trim() } : {}),
        })
        message.success('注册成功，请登录')
        navigate('/login', {
          replace: true,
          state: returnTo === '/' ? undefined : { from: returnTo, tab: 'password' },
        })
      } else {
        const result = await login({ username: values.username.trim(), password: values.password })
        localStorage.setItem('customer_token', result.token)
        localStorage.setItem('customer_username', result.username)
        localStorage.setItem('customer_user_id', String(result.userId))
        message.success('登录成功')
        navigate(returnTo, { replace: true })
      }
    } catch (error) {
      console.error(registration ? '顾客注册失败:' : '顾客登录失败:', error)
    } finally {
      setLoading(false)
    }
  }

  const sendCode = async () => {
    try {
      const { phone } = await phoneForm.validateFields(['phone'])
      setSending(true)
      await sendPhoneCode(phone.trim())
      setCodeSent(true)
      setResendSeconds(RESEND_COOLDOWN_SECONDS)
      message.success('验证码已发送')
    } catch (error) {
      if (typeof error === 'object' && error !== null && 'errorFields' in error) return
      console.error('发送验证码失败:', error)
    } finally {
      setSending(false)
    }
  }

  const finishPhoneLogin = () => {
    // 每个账号只引导一次设置密码（保存或暂不设置都算引导过），之后验证码登录直接回到来源页
    if (passwordPromptKey) {
      localStorage.setItem(passwordPromptKey, '1')
      setPasswordPromptKey('')
    }
    setPasswordOpen(false)
    phoneForm.resetFields()
    navigate(returnTo, { replace: true })
  }

  const onPhoneLogin = async (values: { phone: string; code: string }) => {
    try {
      setLoading(true)
      const result = await loginByPhone(values.phone.trim(), values.code.trim())
      localStorage.setItem('customer_token', result.token)
      localStorage.setItem('customer_username', result.username)
      localStorage.setItem('customer_user_id', String(result.userId))
      message.success('登录成功')
      const promptKey = `customer_password_prompted:${result.userId}`
      if (localStorage.getItem(promptKey)) {
        navigate(returnTo, { replace: true })
        return
      }
      // 首次验证码登录后可引导设置或重置密码；也可选择暂不设置直接继续。
      setPasswordPromptKey(promptKey)
      passwordForm.resetFields()
      setPasswordOpen(true)
    } catch (error) {
      console.error('手机号登录失败:', error)
    } finally {
      setLoading(false)
    }
  }

  const savePassword = async () => {
    try {
      const values = await passwordForm.validateFields()
      setSavingPassword(true)
      const result = await setMyPassword(values.newPassword)
      message.success(result.message || '登录密码已更新')
      finishPhoneLogin()
    } catch (error) {
      if (typeof error === 'object' && error !== null && 'errorFields' in error) return
      console.error('设置登录密码失败:', error)
    } finally {
      setSavingPassword(false)
    }
  }

  const sendCodeLabel = resendSeconds > 0
    ? `重新发送（${resendSeconds}s）`
    : codeSent ? '重新发送' : '发送验证码'

  return (
    <main style={{ maxWidth: 480, margin: '48px auto', padding: 24 }}>
      <Card title={registration ? '顾客注册' : '顾客登录'}>
        {registration ? (
          <Form layout="vertical" onFinish={onFinish}>
            <Form.Item label="用户名" name="username" rules={[{ required: true, whitespace: true, message: '请输入用户名' }, { max: 50, message: '用户名不能超过 50 个字符' }]}>
              <Input autoComplete="username" />
            </Form.Item>
            <Form.Item label="密码" name="password" rules={[{ required: true, message: '请输入密码' }, { min: 8, message: '密码不少于 8 位' }, { max: 64, message: '密码不能超过 64 位' }]}>
              <Input.Password autoComplete="new-password" />
            </Form.Item>
            <Form.Item label="手机号" name="phone" rules={[{ required: true, whitespace: true, message: '请输入手机号' }, { max: 20, message: '手机号不能超过 20 个字符' }]}>
              <Input autoComplete="tel" />
            </Form.Item>
            <Form.Item label="默认交易地点（选填）" name="location" rules={[{ max: 200, message: '默认交易地点不能超过 200 个字符' }]}>
              <Input />
            </Form.Item>
            <Button type="primary" htmlType="submit" loading={loading} block>注册</Button>
          </Form>
        ) : (
          <Tabs
            activeKey={activeTab}
            onChange={(key) => setTabOverride(key as 'password' | 'phone')}
            items={[
              {
                key: 'password',
                label: '账号登录',
                children: (
                  <Form layout="vertical" onFinish={onFinish}>
                    <Form.Item label="用户名" name="username" rules={[{ required: true, whitespace: true, message: '请输入用户名' }]}>
                      <Input autoComplete="username" />
                    </Form.Item>
                    <Form.Item label="密码" name="password" rules={[{ required: true, message: '请输入密码' }]}>
                      <Input.Password autoComplete="current-password" />
                    </Form.Item>
                    <Button type="primary" htmlType="submit" loading={loading} block>登录</Button>
                  </Form>
                ),
              },
              {
                key: 'phone',
                label: '手机号登录',
                children: (
                  <Form form={phoneForm} layout="vertical" onFinish={onPhoneLogin}>
                    <Form.Item label="手机号" name="phone" rules={[{ required: true, whitespace: true, message: '请输入手机号' }, { pattern: /^1[3-9]\d{9}$/, message: '请输入有效的 11 位手机号' }]}>
                      <Input autoComplete="tel" maxLength={11} />
                    </Form.Item>
                    <Space.Compact style={{ width: '100%' }}>
                      <Form.Item name="code" rules={[{ required: true, message: '请输入验证码' }, { pattern: /^\d{6}$/, message: '请输入 6 位验证码' }]} style={{ flex: 1, marginBottom: 16 }}>
                        <Input placeholder="6 位验证码" maxLength={6} inputMode="numeric" />
                      </Form.Item>
                      <Button loading={sending} disabled={resendSeconds > 0} onClick={() => void sendCode()}>
                        {sendCodeLabel}
                      </Button>
                    </Space.Compact>
                    <Button type="primary" htmlType="submit" loading={loading} block>登录并继续</Button>
                  </Form>
                ),
              },
            ]}
          />
        )}
        <Space style={{ marginTop: 16 }}>
          <Typography.Text>{registration ? '已有账号？' : '还没有账号？'}</Typography.Text>
          <Link to={registration ? '/login' : '/register'} state={returnToState}>{registration ? '登录' : '注册'}</Link>
          <Link to="/">返回商品列表</Link>
        </Space>
      </Card>

      <Modal
        title="设置登录密码（可选）"
        open={passwordOpen}
        onCancel={finishPhoneLogin}
        onOk={() => void savePassword()}
        okText="保存并继续"
        cancelText="暂不设置"
        confirmLoading={savingPassword}
        closable={false}
        maskClosable={false}
        destroyOnClose
      >
        <Form form={passwordForm} layout="vertical">
          <Typography.Paragraph type="secondary">
            验证码登录成功。设置登录密码后，下次也可以使用用户名密码登录；也可以暂不设置直接进入订单页。
          </Typography.Paragraph>
          <Form.Item
            label="新密码"
            name="newPassword"
            rules={[{ required: true, message: '请输入新密码' }, { min: 8, message: '密码不少于 8 位' }, { max: 72, message: '密码不能超过 72 位' }]}
          >
            <Input.Password autoComplete="new-password" />
          </Form.Item>
          <Form.Item
            label="确认密码"
            name="confirmPassword"
            dependencies={['newPassword']}
            rules={[
              { required: true, message: '请再次输入新密码' },
              ({ getFieldValue }) => ({
                validator(_, value) {
                  if (!value || getFieldValue('newPassword') === value) return Promise.resolve()
                  return Promise.reject(new Error('两次输入的密码不一致'))
                },
              }),
            ]}
          >
            <Input.Password autoComplete="new-password" />
          </Form.Item>
        </Form>
      </Modal>
    </main>
  )
}
