export const POLICY_CATEGORIES = [
  'CUSTOMIZATION',
  'MATERIAL_CRAFT',
  'SHIPPING',
  'PAYMENT',
  'AFTER_SALE',
] as const

export type PolicyCategory = typeof POLICY_CATEGORIES[number]

export const POLICY_CATEGORY_LABELS: Record<PolicyCategory, string> = {
  CUSTOMIZATION: '定制规则',
  MATERIAL_CRAFT: '材质工艺',
  SHIPPING: '配送物流',
  PAYMENT: '支付规则',
  AFTER_SALE: '售后服务',
}

export interface KnowledgePolicy {
  id: number
  category: PolicyCategory
  title: string
  content: string
  published: boolean
  version: number
  createdAt: string
  updatedAt: string
}

export interface KnowledgePolicyInput {
  category?: PolicyCategory
  title: string
  content: string
  published: boolean
}

export type AuditSource = 'PLATFORM' | 'SANDBOX'

export interface AgentAuditRow {
  id: number
  source: AuditSource
  merchantId: string | null
  sessionId: string
  traceId: string | null
  provider: string | null
  model: string | null
  modelCalled: boolean
  latencyMs: number
  promptTokens: number | null
  completionTokens: number | null
  upstreamRequestId: string | null
  fallbackUsed: boolean
  fallbackReason: string | null
  guardBlocked: boolean
  guardReason: string | null
  faultInjected: string | null
  createdAt: string
}

export interface AgentAuditPage {
  items: AgentAuditRow[]
  page: number
  size: number
  total: number
  pages: number
}

export interface AgentAuditQuery {
  source?: AuditSource
  sessionId?: string
  fallbackUsed?: boolean
  guardBlocked?: boolean
  page?: number
  size?: number
}

export type SandboxFaultOption =
  | 'NONE'
  | 'TIMEOUT'
  | 'RATE_LIMITED'
  | 'UPSTREAM_ERROR'
  | 'VERIFICATION_FAILED'

export interface SandboxChatRequest {
  session_id: string
  question: string
  context?: { product_id?: string }
  fault?: Exclude<SandboxFaultOption, 'NONE'>
}

export interface SandboxChatResponse {
  answer: string
  products: string[]
  audit: AgentAuditRow
}
