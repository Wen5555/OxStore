
import { request, requestWithMessage } from './request'
import type { Order, OrderAction, OrderStatus, OrderPage } from '../types/challengeB'
import type { ChallengeCOrder, ChallengeCOrderPage } from '../types/challengeC'

// 买家订单 API
export function getMyOrders(page: number, size: number) {
  return request<ChallengeCOrderPage>({ url: '/me/orders', method: 'GET', params: { page, size } })
}

export function getMyOrder(orderId: string) {
  return request<ChallengeCOrder>({ url: `/me/orders/${encodeURIComponent(orderId)}`, method: 'GET' })
}

export function supplyMyAgentOrderAddress(orderId: string, address: {
  recipient: string
  phone: string
  region?: string
  detail: string
}) {
  return requestWithMessage<ChallengeCOrder>({
    url: `/me/orders/${encodeURIComponent(orderId)}/delivery-address`,
    method: 'PUT',
    data: address,
  })
}

export function cancelMyOrder(orderId: string, expectedStatus: OrderStatus, reason?: string) {
  return requestWithMessage<Order>({
    url: `/me/orders/${encodeURIComponent(orderId)}/cancel`,
    method: 'POST',
    data: { expectedStatus, ...(reason?.trim() ? { reason: reason.trim() } : {}) },
  })
}

// 管理员订单 API
export function getAdminOrders(page: number, size: number) {
  return request<OrderPage>({ url: '/admin/orders', method: 'GET', params: { page, size } })
}

export function getAdminOrder(orderId: string) {
  return request<Order>({ url: `/admin/orders/${encodeURIComponent(orderId)}`, method: 'GET' })
}

export function advanceAdminOrder(
  orderId: string,
  action: OrderAction,
  expectedStatus: OrderStatus,
  shipment?: { carrierCode: string; trackingNo: string },
) {
  return request<Order>({
    url: `/admin/orders/${encodeURIComponent(orderId)}/actions`,
    method: 'POST',
    data: { action, expectedStatus, ...(shipment ?? {}) },
  })
}

export function cancelAdminOrder(orderId: string, expectedStatus: OrderStatus, reason?: string) {
  return requestWithMessage<Order>({
    url: `/admin/orders/${encodeURIComponent(orderId)}/cancel`,
    method: 'POST',
    data: { expectedStatus, ...(reason?.trim() ? { reason: reason.trim() } : {}) },
  })
}
