import axios, { AxiosHeaders, type AxiosRequestConfig } from 'axios'
import { AGENT_API_VERSION, type AgentErrorResponse } from '../types/agent'

export const AGENT_API_ROUTES = {
  discovery: '/.well-known/acp.json',
  feed: '/api/agent/feed',
  carts: '/carts',
  cart: (cartId: string) => `/carts/${encodeURIComponent(cartId)}`,
  cartCancel: (cartId: string) => `/carts/${encodeURIComponent(cartId)}/cancel`,
  checkoutSessions: '/checkout_sessions',
  checkoutSession: (sessionId: string) => `/checkout_sessions/${encodeURIComponent(sessionId)}`,
  checkoutComplete: (sessionId: string) => `/checkout_sessions/${encodeURIComponent(sessionId)}/complete`,
  checkoutCancel: (sessionId: string) => `/checkout_sessions/${encodeURIComponent(sessionId)}/cancel`,
  chat: '/api/agent/chat',
} as const

export interface AgentApiOptions {
  merchantToken: string
  baseURL?: string
  timeoutMs?: number
}

export interface AgentApiClient {
  request<T>(config: AxiosRequestConfig): Promise<T>
}

export class AgentApiError extends Error {
  public readonly type: string
  public readonly code: string
  public readonly param: string
  public readonly order?: unknown

  constructor(
    public readonly payload: AgentErrorResponse,
    public readonly status?: number,
    public readonly replayed = false,
    public readonly responseData?: unknown,
  ) {
    super(payload.message)
    this.name = 'AgentApiError'
    this.type = payload.type
    this.code = payload.code
    this.param = payload.param
    this.order = payload.order
  }
}

const uuidV4Pattern = /^[\da-f]{8}-[\da-f]{4}-4[\da-f]{3}-[89ab][\da-f]{3}-[\da-f]{12}$/i

export function generateAgentIdempotencyKey(): string {
  const bytes = new Uint8Array(16)
  globalThis.crypto.getRandomValues(bytes)
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80

  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}

function isAgentErrorResponse(value: unknown): value is AgentErrorResponse {
  if (!value || typeof value !== 'object') return false
  return 'type' in value
    && typeof value.type === 'string'
    && 'code' in value
    && typeof value.code === 'string'
    && 'message' in value
    && typeof value.message === 'string'
    && 'param' in value
    && typeof value.param === 'string'
}

export function parseAgentApiError(error: unknown): AgentApiError {
  if (error instanceof AgentApiError) return error

  if (axios.isAxiosError(error)) {
    const responseData: unknown = error.response?.data
    const payload = isAgentErrorResponse(responseData)
      ? responseData
      : {
        type: error.response ? 'invalid_response' : 'transport_error',
        code: error.response ? 'INVALID_ERROR_RESPONSE' : 'NETWORK_ERROR',
        message: error.message || 'Agent API 请求失败。',
        param: '',
      }
    const replayedHeader = error.response?.headers?.['idempotent-replayed']
    return new AgentApiError(
      payload,
      error.response?.status,
      typeof replayedHeader === 'string' && replayedHeader.toLowerCase() === 'true',
      responseData,
    )
  }

  const message = error instanceof Error ? error.message : 'Agent API 请求失败。'
  return new AgentApiError({
    type: 'client_error',
    code: 'CLIENT_ERROR',
    message,
    param: '',
  })
}

export function createAgentApi(options: AgentApiOptions): AgentApiClient {
  if (!options.merchantToken.trim()) {
    throw new TypeError('merchantToken 必须由调用方提供。')
  }

  const client = axios.create({
    baseURL: options.baseURL ?? '',
    timeout: options.timeoutMs ?? 10000,
  })

  client.interceptors.request.use((config) => {
    const headers = AxiosHeaders.from(config.headers)
    headers.set('Authorization', `Bearer ${options.merchantToken}`)
    headers.set('API-Version', AGENT_API_VERSION)

    if ((config.method ?? 'get').toUpperCase() === 'POST') {
      const suppliedKey = headers.get('Idempotency-Key')
      const idempotencyKey = typeof suppliedKey === 'string' ? suppliedKey : generateAgentIdempotencyKey()
      if (idempotencyKey.length > 255 || !uuidV4Pattern.test(idempotencyKey)) {
        throw new TypeError('POST 请求的 Idempotency-Key 必须是 UUID v4 且不超过 255 个字符。')
      }
      headers.set('Idempotency-Key', idempotencyKey)
    }

    config.headers = headers
    return config
  })

  return {
    async request<T>(config: AxiosRequestConfig): Promise<T> {
      try {
        const response = await client.request<T>(config)
        return response.data
      } catch (error) {
        if (axios.isAxiosError(error)) throw parseAgentApiError(error)
        throw error
      }
    },
  }
}
