import { request, requestFile, requestWithMessage } from './request'
import type { Page } from '../types/common'
import type { ChallengeCOrder } from '../types/challengeC'
import type {
  Address,
  AddressInput,
  AfterSale,
  AfterSaleResult,
  Attachment,
  Logistics,
  LogisticsCarrier,
  PaymentAttempt,
  PaymentInfo,
  PaymentMethod,
} from '../types/challengeC'

export function getMyAddresses() {
  return request<Address[]>({ url: '/me/addresses', method: 'GET' })
}

export function createMyAddress(address: AddressInput) {
  return requestWithMessage<Address>({ url: '/me/addresses', method: 'POST', data: address })
}

export function updateMyAddress(addressId: string, address: AddressInput) {
  return requestWithMessage<Address>({
    url: `/me/addresses/${encodeURIComponent(addressId)}`,
    method: 'PUT',
    data: address,
  })
}

export function deleteMyAddress(addressId: string) {
  return requestWithMessage<null>({
    url: `/me/addresses/${encodeURIComponent(addressId)}`,
    method: 'DELETE',
  })
}

export function setMyDefaultAddress(addressId: string) {
  return requestWithMessage<Address>({
    url: `/me/addresses/${encodeURIComponent(addressId)}/default`,
    method: 'PUT',
  })
}

export function startMyPayment(orderId: string, method: PaymentMethod, idempotencyKey: string) {
  return requestWithMessage<PaymentAttempt>({
    url: `/me/orders/${encodeURIComponent(orderId)}/payments`,
    method: 'POST',
    data: { method },
    headers: { 'Idempotency-Key': idempotencyKey },
  })
}

export function getMyPayment(orderId: string) {
  return request<PaymentInfo>({
    url: `/me/orders/${encodeURIComponent(orderId)}/payment`,
    method: 'GET',
  })
}

export function simulateMyPaymentResult(
  orderId: string,
  attemptId: string,
  outcome: 'SUCCESS' | 'FAILURE' | 'ABANDON',
) {
  return requestWithMessage<PaymentAttempt>({
    url: `/me/orders/${encodeURIComponent(orderId)}/payments/${encodeURIComponent(attemptId)}/simulate-result`,
    method: 'POST',
    data: { outcome },
  })
}

export function confirmMyOrderReceipt(orderId: string) {
  return requestWithMessage<ChallengeCOrder>({
    url: `/me/orders/${encodeURIComponent(orderId)}/confirm-receipt`,
    method: 'POST',
    data: { expectedStatus: 'SHIPPED' },
  })
}

export function getMyLogistics(orderId: string) {
  return request<Logistics>({
    url: `/me/orders/${encodeURIComponent(orderId)}/logistics`,
    method: 'GET',
  })
}

export function getLogisticsCarriers() {
  return request<LogisticsCarrier[]>({ url: '/logistics/carriers', method: 'GET' })
}

export function getAdminLogistics(orderId: string) {
  return request<Logistics>({
    url: `/admin/orders/${encodeURIComponent(orderId)}/logistics`,
    method: 'GET',
  })
}

export function correctAdminTrackingNumber(orderId: string, trackingNo: string) {
  return requestWithMessage<Logistics>({
    url: `/admin/orders/${encodeURIComponent(orderId)}/tracking-number`,
    method: 'PUT',
    data: { trackingNo },
  })
}

export function getAdminAfterSales(page: number, size: number) {
  return request<Page<AfterSale>>({ url: '/admin/after-sales', method: 'GET', params: { page, size } })
}

export function getAdminAfterSale(afterSaleId: string) {
  return request<AfterSale>({
    url: `/admin/after-sales/${encodeURIComponent(afterSaleId)}`,
    method: 'GET',
  })
}

export function registerAdminAfterSaleResult(afterSaleId: string, result: AfterSaleResult) {
  return requestWithMessage<AfterSale>({
    url: `/admin/after-sales/${encodeURIComponent(afterSaleId)}/result`,
    method: 'POST',
    data: { result },
  })
}

export function uploadAfterSaleAttachment(file: File) {
  const data = new FormData()
  data.append('file', file)
  return requestWithMessage<Attachment>({
    url: '/me/after-sale-attachments',
    method: 'POST',
    data,
  })
}

export function createMyAfterSale(
  orderId: string,
  orderItemId: string,
  input: { quantity: string; title: string; description?: string; attachmentIds?: string[] },
  idempotencyKey: string,
) {
  return requestWithMessage<AfterSale>({
    url: `/me/orders/${encodeURIComponent(orderId)}/items/${encodeURIComponent(orderItemId)}/after-sales`,
    method: 'POST',
    data: input,
    headers: { 'Idempotency-Key': idempotencyKey },
  })
}

export function getMyAfterSale(afterSaleId: string) {
  return request<AfterSale>({
    url: `/me/after-sales/${encodeURIComponent(afterSaleId)}`,
    method: 'GET',
  })
}

export function getAfterSaleAttachment(attachmentId: string, sellerRequest = false) {
  return requestFile(
    `/after-sale-attachments/${encodeURIComponent(attachmentId)}/content`,
    sellerRequest,
  )
}
