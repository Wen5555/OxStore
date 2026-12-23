import { ApiOutlined, BellOutlined, ExperimentOutlined, FileSearchOutlined, FileTextOutlined, HistoryOutlined, LockOutlined, ReadOutlined, ShopOutlined, ShoppingCartOutlined, TrophyOutlined, UploadOutlined, UserOutlined } from '@ant-design/icons'
import { Button, Layout, Space, Typography } from 'antd'
import { Outlet, useLocation, useNavigate } from 'react-router-dom'

const { Header, Content } = Layout
const { Text } = Typography

const navigation = [
  { label: '商品管理', path: '/admin/products', icon: <ShopOutlined /> },
  { label: 'Agent+ 接入', path: '/admin/agent-config', icon: <ApiOutlined /> },
  { label: 'Agent 购物车', path: '/admin/agent-cart', icon: <ShoppingCartOutlined /> },
  { label: 'Agent 知识库', path: '/admin/agent-knowledge', icon: <ReadOutlined /> },
  { label: 'Agent 调用日志', path: '/admin/agent-audit', icon: <FileSearchOutlined /> },
  { label: 'Agent 沙箱', path: '/admin/agent-sandbox', icon: <ExperimentOutlined /> },
  { label: '拍卖管理', path: '/admin/auctions', icon: <TrophyOutlined /> },
  { label: '发布商品', path: '/admin/products/publish', icon: <UploadOutlined /> },
  { label: '全部顾客', path: '/admin/customers', icon: <UserOutlined /> },
  { label: '订单履约与物流', path: '/admin/orders', icon: <FileTextOutlined /> },
  { label: '售后管理', path: '/admin/after-sales', icon: <FileSearchOutlined /> },
  { label: '旧意向归档', path: '/admin/legacy-intents', icon: <HistoryOutlined /> },
  { label: '修改密码', path: '/admin/password', icon: <LockOutlined /> },
  { label: '拍卖提醒', path: '/admin/auction-notifications', icon: <BellOutlined /> },
]

export default function AdminLayout() {
  const location = useLocation()
  const navigate = useNavigate()
  const selectedPath = location.pathname.startsWith('/admin/customers')
    ? '/admin/customers'
    : location.pathname.startsWith('/admin/after-sales')
      ? '/admin/after-sales'
    : location.pathname.startsWith('/admin/orders')
      ? '/admin/orders'
    : location.pathname.startsWith('/admin/legacy-intents')
      ? '/admin/legacy-intents'
    : location.pathname.startsWith('/admin/auctions')
      ? '/admin/auctions'
    : location.pathname.startsWith('/admin/agent-config')
      ? '/admin/agent-config'
    : location.pathname.startsWith('/admin/agent-knowledge')
      ? '/admin/agent-knowledge'
    : location.pathname.startsWith('/admin/agent-audit')
      ? '/admin/agent-audit'
    : location.pathname.startsWith('/admin/agent-sandbox')
      ? '/admin/agent-sandbox'
    : location.pathname.startsWith('/admin/products')
      ? (location.pathname.endsWith('/publish') ? '/admin/products/publish' : '/admin/products')
      : location.pathname

  return (
    <Layout style={{ minHeight: '100vh', background: '#f5f5f5' }}>
      <Header style={{ height: 'auto', padding: '12px 24px', display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 12, background: '#fff', borderBottom: '1px solid #f0f0f0' }}>
        <Text strong style={{ fontSize: 18, whiteSpace: 'nowrap' }}>OxStore 卖家后台</Text>
        <Space wrap>
          {navigation.map(({ label, path, icon }) => (
            <Button
              key={path}
              type={selectedPath === path ? 'primary' : 'default'}
              icon={icon}
              onClick={() => navigate(path)}
            >
              {label}
            </Button>
          ))}
        </Space>
      </Header>
      <Content>
        <Outlet />
      </Content>
    </Layout>
  )
}
