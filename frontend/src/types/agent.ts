export const AGENT_API_VERSION = '2026-11-19' as const

export type AgentId = string

export interface AgentErrorResponse {
  type: string
  code: string
  message: string
  param: string
  order?: unknown
}

export interface AgentFeedResponse<TProduct = unknown> {
  products: TProduct[]
  total: number
  page: number
  size: number
}

export interface AgentFeedProduct {
  id: string
  sku: string
  name: string
  price: number
  /** Integer on the wire and may exceed Number.MAX_SAFE_INTEGER; the Feed page keeps it as a decimal string. */
  stock: number | string
  category: string
  description: string
  images: string[]
  attributes: Record<string, string>
  created_at: string
  updated_at: string
}

export interface AgentLineItem {
  id: AgentId
  quantity: number
}

export interface AgentBuyer {
  id?: AgentId
  name?: string
  email?: string
  phone?: string
}
