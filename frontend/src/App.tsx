import { Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { getSessionStatus, markAuthRedirectMessage, SESSION_EXPIRED_MESSAGE } from './guards'
import AdminLayout from './pages/admin/AdminLayout'
import AdminProductsPage from './pages/admin/AdminProductsPage'
import AdminAfterSalesPage from './pages/admin/AdminAfterSalesPage'
import AgentConfigPage from './pages/admin/AgentConfigPage'
import AgentCartConsolePage from './pages/admin/AgentCartConsolePage'
import AgentKnowledgePage from './pages/admin/AgentKnowledgePage'
import AgentAuditPage from './pages/admin/AgentAuditPage'
import AgentSandboxPage from './pages/admin/AgentSandboxPage'
import AdminAuctionsPage from './pages/admin/AdminAuctionsPage'
import AdminLegacyIntentPage from './pages/admin/AdminLegacyIntentPage'
import AdminOrdersPage from './pages/admin/AdminOrdersPage'
import ChangePasswordPage from './pages/admin/ChangePasswordPage'
import CustomerHistoryPage from './pages/admin/CustomerHistoryPage'
import CustomersPage from './pages/admin/CustomersPage'
import LoginPage from './pages/admin/LoginPage'
import ProductEditPage from './pages/admin/ProductEditPage'
import ProductIntentQueuePage from './pages/admin/ProductIntentQueuePage'
import PublishProductPage from './pages/admin/PublishProductPage'
import SellerAuctionNotificationsPage from './pages/admin/SellerAuctionNotificationsPage'
import BuyerAccountPage from './pages/buyer/BuyerAccountPage'
import BuyerAddressesPage from './pages/buyer/BuyerAddressesPage'
import BuyerAuthPage from './pages/buyer/BuyerAuthPage'
import BuyerHistoryPage from './pages/buyer/BuyerHistoryPage'
import BuyerPaymentPage from './pages/buyer/BuyerPaymentPage'
import BuyerAuctionNotificationsPage from './pages/buyer/BuyerAuctionNotificationsPage'
import BuyerCartPage from './pages/buyer/BuyerCartPage'
import BuyerFavoritesPage from './pages/buyer/BuyerFavoritesPage'
import BuyerLegacyIntentPage from './pages/buyer/BuyerLegacyIntentPage'
import ProductDetailPage from './pages/buyer/ProductDetailPage'
import ProductListPage from './pages/buyer/ProductListPage'
import AgentFeedPage from './pages/buyer/AgentFeedPage'
import AgentCartPage from './pages/buyer/AgentCartPage'
import AgentCheckoutPage from './pages/buyer/AgentCheckoutPage'
import OrderDetailPage from './pages/buyer/OrderDetailPage'

function RequireSeller({ children }: { children: JSX.Element }) {
  const location = useLocation()
  const status = getSessionStatus('seller')
  if (status !== 'authenticated') {
    if (status === 'expired') markAuthRedirectMessage(SESSION_EXPIRED_MESSAGE)
    return <Navigate to="/admin/login" replace state={{ from: `${location.pathname}${location.search}${location.hash}` }} />
  }
  return children
}

function RequireCustomer({ children }: { children: JSX.Element }) {
  const location = useLocation()
  const status = getSessionStatus('customer')
  if (status !== 'authenticated') {
    if (status === 'expired') markAuthRedirectMessage(SESSION_EXPIRED_MESSAGE)
    return <Navigate to="/login" replace state={{ from: `${location.pathname}${location.search}${location.hash}` }} />
  }
  return children
}

export default function App() {
  return (
    <Routes>
      <Route path="/" element={<ProductListPage />} />
      <Route path="/agent" element={<AgentFeedPage />} />
      <Route path="/cart/:cartId" element={<AgentCartPage />} />
      <Route path="/agent/checkout/:sessionId?" element={<AgentCheckoutPage />} />
      <Route path="/products/:id" element={<ProductDetailPage />} />
      <Route path="/login" element={<BuyerAuthPage />} />
      <Route path="/register" element={<BuyerAuthPage registration />} />
      <Route path="/me/account" element={<RequireCustomer><BuyerAccountPage /></RequireCustomer>} />
      <Route path="/me/addresses" element={<RequireCustomer><BuyerAddressesPage /></RequireCustomer>} />
      <Route path="/me/order-history" element={<RequireCustomer><BuyerHistoryPage /></RequireCustomer>} />
      <Route path="/orders/:orderId" element={<RequireCustomer><OrderDetailPage /></RequireCustomer>} />
      <Route path="/me/orders/:orderId" element={<RequireCustomer><OrderDetailPage /></RequireCustomer>} />
      <Route path="/me/orders/:orderId/pay" element={<RequireCustomer><BuyerPaymentPage /></RequireCustomer>} />
      <Route path="/me/legacy-intents" element={<RequireCustomer><BuyerLegacyIntentPage /></RequireCustomer>} />
      <Route path="/me/favorites" element={<RequireCustomer><BuyerFavoritesPage /></RequireCustomer>} />
      <Route path="/me/cart" element={<RequireCustomer><BuyerCartPage /></RequireCustomer>} />
      <Route path="/me/auction-notifications" element={<RequireCustomer><BuyerAuctionNotificationsPage /></RequireCustomer>} />

      <Route path="/admin/login" element={<LoginPage />} />
      <Route path="/admin" element={<RequireSeller><AdminLayout /></RequireSeller>}>
        <Route index element={<Navigate to="products" replace />} />
        <Route path="products" element={<AdminProductsPage />} />
        <Route path="agent-config" element={<AgentConfigPage />} />
        <Route path="agent-cart" element={<AgentCartConsolePage />} />
        <Route path="agent-knowledge" element={<AgentKnowledgePage />} />
        <Route path="agent-audit" element={<AgentAuditPage />} />
        <Route path="agent-sandbox" element={<AgentSandboxPage />} />
        <Route path="auctions" element={<AdminAuctionsPage />} />
        <Route path="products/publish" element={<PublishProductPage />} />
        <Route path="products/:id/edit" element={<ProductEditPage />} />
        <Route path="products/:id/intents" element={<ProductIntentQueuePage />} />
        <Route path="customers" element={<CustomersPage />} />
        <Route path="customers/:customerId/order-history" element={<CustomerHistoryPage />} />
        <Route path="legacy-intents" element={<AdminLegacyIntentPage />} />
        <Route path="orders" element={<AdminOrdersPage />} />
        <Route path="after-sales" element={<AdminAfterSalesPage />} />
        <Route path="password" element={<ChangePasswordPage />} />
        <Route path="auction-notifications" element={<SellerAuctionNotificationsPage />} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}
