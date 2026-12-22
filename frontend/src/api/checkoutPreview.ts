import { request } from './request'

export interface CheckoutPreviewLine {
  id: string
  name: string
  quantity: number
  unit_price: number
  line_total: number
}

export interface CheckoutPreview {
  id: string
  status: 'in_progress' | 'completed' | 'canceled'
  currency: string
  line_items: CheckoutPreviewLine[]
  totals: { label: string; amount: number }[]
}

/** AG-028：公开只读的结算会话快照。金额单位为分；改动、完成、取消只能走 ACP 接口。 */
export function getCheckoutPreview(sessionId: string) {
  return request<CheckoutPreview>({
    url: `/checkout-previews/${encodeURIComponent(sessionId)}`,
    method: 'GET',
  })
}
