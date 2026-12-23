import { request } from './request'
import type { Customer, OrderHistoryItem, Page } from '../types/common'
import { mapProductDetail, type ProductDetailResponse } from '../types/product'
import type { AgentAdminStatus } from '../types/agent'

export async function getAdminProducts(page: number, size: number) {
  const result = await request<Page<ProductDetailResponse>>({ url: '/admin/products', method: 'GET', params: { page, size } })
  return { ...result, items: result.items.map(mapProductDetail) }
}

export async function getAdminProduct(productId: string | number) {
  const requestedId = String(productId)
  const firstPage = await getAdminProducts(1, 100)
  const firstMatch = firstPage.items.find((product) => product.id === requestedId)
  if (firstMatch) return firstMatch
  for (let page = 2; page <= firstPage.pages; page += 1) {
    const result = await getAdminProducts(page, 100)
    const match = result.items.find((product) => product.id === requestedId)
    if (match) return match
  }
  throw new Error('商品不存在')
}

export function createProduct(data: FormData) {
  return request<ProductDetailResponse>({ url: '/admin/products', method: 'POST', data }).then(mapProductDetail)
}

export function updateProduct(productId: string | number, data: {
  stock?: string
  category2Id?: number
  sku?: string
  spuCode?: string
  attributes?: Record<string, string>
  requiresCustomization?: boolean
}) {
  return request<ProductDetailResponse>({ url: `/admin/products/${encodeURIComponent(String(productId))}`, method: 'PATCH', data }).then(mapProductDetail)
}

export function setProductOffline(productId: string | number) {
  return request<ProductDetailResponse>({ url: `/admin/products/${encodeURIComponent(String(productId))}/offline`, method: 'POST' }).then(mapProductDetail)
}

export function setProductOnline(productId: string | number) {
  return request<ProductDetailResponse>({ url: `/admin/products/${encodeURIComponent(String(productId))}/online`, method: 'POST' }).then(mapProductDetail)
}

export function getAdminCustomers(page: number, size: number) {
  return request<Page<Customer>>({ url: '/admin/customers', method: 'GET', params: { page, size } })
}

export function getCustomerOrderHistory(customerId: number, page: number, size: number) {
  return request<Page<OrderHistoryItem>>({
    url: `/admin/customers/${customerId}/order-history`,
    method: 'GET',
    params: { page, size },
  })
}

/** Seller-JWT read of the Agent+ configuration status; the merchant key is never part of it. */
export function getAgentStatus() {
  return request<AgentAdminStatus>({ url: '/admin/agent/status', method: 'GET' })
}
