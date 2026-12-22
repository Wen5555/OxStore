import type { OrderStatus } from '../../types/challengeB'
import type { AfterSale, LogisticsStatus, PaymentMethod } from '../../types/challengeC'

// 挑战 C 七态与 Agent 订单（契约 A）共用同一套买家端文案，避免两处页面出现不一致。
export const statusLabels: Record<OrderStatus, string> = {
  PLACED: '待支付',
  PENDING_PAYMENT: '待支付',
  PAID: '已支付',
  CONFIRMED: '商家确认',
  PREPARED: '备货完成',
  SHIPPED: '开始发货',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}

export const paymentMethodLabels: Record<PaymentMethod, string> = {
  BANK_CARD: '银行卡',
  CREDIT_CARD: '信用卡',
  ALIPAY: '支付宝',
  WECHAT: '微信支付',
}

export const logisticsStatusLabels: Record<LogisticsStatus, string> = {
  COLLECTED: '已揽收',
  IN_TRANSIT: '运输中',
  OUT_FOR_DELIVERY: '派送中',
  DELIVERED: '已签收',
}

export const afterSaleResultLabels: Record<NonNullable<AfterSale['result']>, string> = {
  RETURN: '退货',
  REFUND: '退款',
  RETURN_REFUND: '退货并退款',
  EXCHANGE: '换货',
}

export function formatDate(value: string) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN')
}

export function statusColor(status: OrderStatus) {
  if (status === 'COMPLETED') return 'green'
  if (status === 'CANCELLED') return 'default'
  if (status === 'SHIPPED') return 'blue'
  return 'processing'
}
