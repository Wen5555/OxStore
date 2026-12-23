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

export interface AgentStatusCheck {
  code: string
  ok: boolean
  message: string
}

/** The server's own request to its Agent gateway with the merchant key; carries only a verdict, never the key. */
export interface AgentProbe {
  success: boolean
  /** null when no response came back */
  httpStatus: number | null
  /** UTC ISO-8601 */
  checkedAt: string
  message: string
}

/** GET /api/admin/agent/status: server-side view for the seller back office. */
export interface AgentAdminStatus {
  discoveryUrl: string
  publicBaseUrl: string
  releaseStage: number
  merchantId: string
  merchantKeyConfigured: boolean
  allChecksPassed: boolean
  checks: AgentStatusCheck[]
  discovery: Record<string, unknown>
  /** Optional so an older backend without the probe still renders. */
  lastProbe?: AgentProbe
  /** Optional so an older backend without stage-4 status still renders. */
  deepseek?: {
    configured: boolean
    provider: string
    model: string
    baseUrlConfigured: boolean
    timeoutMs: number
  }
  sandboxFaultInjectionEnabled?: boolean
}
