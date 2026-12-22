import type { Page } from './common'
import type { BusinessId, Order, OrderItem } from './challengeB'

export interface DeliveryAddress {
  recipient: string
  phone: string
  region: string
  detail: string
}

export interface Address extends DeliveryAddress {
  addressId: BusinessId
  isDefault: boolean
}

export interface AddressInput extends DeliveryAddress {
  isDefault?: boolean
}

export type PaymentMethod = 'BANK_CARD' | 'CREDIT_CARD' | 'ALIPAY' | 'WECHAT'
export type PaymentAttemptStatus = 'PROCESSING' | 'SUCCEEDED' | 'FAILED' | 'VOIDED'
export type PaymentStatus = 'UNPAID' | 'PAID' | 'UNKNOWN'

export interface PaymentAttempt {
  attemptId: BusinessId
  orderId: BusinessId
  method: PaymentMethod
  status: PaymentAttemptStatus
  createdAt: string
  finishedAt: string | null
}

export interface PaymentInfo {
  status: PaymentStatus
  method: PaymentMethod | null
  paidAt: string | null
  activeAttempt: PaymentAttempt | null
}

export type LogisticsStatus = 'COLLECTED' | 'IN_TRANSIT' | 'OUT_FOR_DELIVERY' | 'DELIVERED'

export interface Logistics {
  carrierCode: string
  carrierName: string
  trackingNo: string
  status: LogisticsStatus | null
  statusTime: string | null
  exceptionMessage: string | null
}

export interface LogisticsCarrier {
  code: string
  name: string
}

export interface Attachment {
  attachmentId: BusinessId
  url: string
  originalName: string
}

export type AfterSaleResult = 'RETURN' | 'REFUND' | 'RETURN_REFUND' | 'EXCHANGE'
export type AfterSaleStatus = 'PENDING' | 'PROCESSED'

export interface Refund {
  refundId: BusinessId
  source: 'CANCELLATION' | 'AFTER_SALE'
  sourceId: BusinessId
  amount: string
  status: 'REFUNDED'
  refundedAt: string
  description: string
}

export interface AfterSale {
  afterSaleId: BusinessId
  orderId: BusinessId
  orderNo: string
  orderItemId: BusinessId
  productId: BusinessId
  productName: string
  customerId: BusinessId
  customerName: string
  quantity: string
  title: string
  description: string | null
  images: Attachment[]
  status: AfterSaleStatus
  submittedAt: string
  result: AfterSaleResult | null
  processedAt: string | null
  refund: Refund | null
}

export interface ChallengeCOrderItem extends OrderItem {
  orderItemId: BusinessId
  afterSaleId: BusinessId | null
}

export interface ChallengeCOrder extends Omit<Order, 'items' | 'deliveryAddress' | 'payment' | 'refunds' | 'hasAfterSale'> {
  contractVersion: 'C' | 'A'
  items: ChallengeCOrderItem[]
  /** Agent 订单可能在买家补充前没有地址 */
  deliveryAddress: DeliveryAddress | null
  payment: PaymentInfo
  refunds: Refund[]
  hasAfterSale: boolean
  logistics?: Logistics | null
}

export type ChallengeCOrderPage = Page<ChallengeCOrder>
