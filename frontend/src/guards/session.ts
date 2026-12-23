/**
 * AG-034 买家端会话守卫：
 * - 只根据本机令牌判定登录状态，不展示任何跨用户数据。
 * - 令牌过期（JWT `exp` 已过）时主动清理并回到登录页，不等接口 401。
 * - 非 JWT 令牌（例如测试桩）无法本地判定，交给服务端 401 处理。
 */

export type SessionRole = 'customer' | 'seller'
export type SessionStatus = 'authenticated' | 'anonymous' | 'expired'

const TOKEN_KEYS: Record<SessionRole, string> = {
  customer: 'customer_token',
  seller: 'seller_token',
}

const LOGIN_PATHS: Record<SessionRole, string> = {
  customer: '/login',
  seller: '/admin/login',
}

const CUSTOMER_PROFILE_KEYS = ['customer_username', 'customer_user_id'] as const

export const AUTH_REDIRECT_MESSAGE_KEY = 'auth_redirect_message'
export const SESSION_EXPIRED_MESSAGE = '登录状态已失效，请重新登录。'

export function loginPathFor(role: SessionRole) {
  return LOGIN_PATHS[role]
}

export function readSessionToken(role: SessionRole) {
  return localStorage.getItem(TOKEN_KEYS[role])
}

/** 读取 JWT 的过期时间（毫秒）；不是 JWT 或没有 `exp` 时返回 undefined。 */
export function parseTokenExpiryMs(token: string): number | undefined {
  const parts = token.split('.')
  if (parts.length !== 3) return undefined
  try {
    const payload = parts[1].replace(/-/g, '+').replace(/_/g, '/')
    const padded = payload.padEnd(payload.length + ((4 - (payload.length % 4)) % 4), '=')
    const decoded: unknown = JSON.parse(atob(padded))
    if (!decoded || typeof decoded !== 'object' || !('exp' in decoded)) return undefined
    const exp = (decoded as { exp?: unknown }).exp
    return typeof exp === 'number' && Number.isFinite(exp) ? exp * 1000 : undefined
  } catch {
    return undefined
  }
}

export function isTokenExpired(token: string, now = Date.now()) {
  const expiry = parseTokenExpiryMs(token)
  return expiry !== undefined && expiry <= now
}

export function clearSession(role: SessionRole) {
  localStorage.removeItem(TOKEN_KEYS[role])
  if (role === 'customer') {
    for (const key of CUSTOMER_PROFILE_KEYS) localStorage.removeItem(key)
  }
}

/** 过期令牌会在这里被清掉，避免后续页面继续带着失效身份请求。 */
export function getSessionStatus(role: SessionRole, now = Date.now()): SessionStatus {
  const token = readSessionToken(role)
  if (!token) return 'anonymous'
  if (isTokenExpired(token, now)) {
    clearSession(role)
    return 'expired'
  }
  return 'authenticated'
}

export function markAuthRedirectMessage(text: string) {
  sessionStorage.setItem(AUTH_REDIRECT_MESSAGE_KEY, text)
}
