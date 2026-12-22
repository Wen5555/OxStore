import { request } from './request'

/** Quantities and amounts can exceed Number.MAX_SAFE_INTEGER, so they travel as digit strings in the browser. */
export interface SellerAgentCartLine {
  id: string
  item: { id: string; name: string; unit_amount: string }
  quantity: string
  totals: { type: string; amount: string }[]
}

export interface SellerAgentCart {
  id: string
  line_items: SellerAgentCartLine[]
  currency: string
  totals: { type: string; amount: string }[]
  continue_url: string
  expires_at?: string
}

export interface CartLineDraft {
  id: string
  quantity: string
}

const DIGITS = /^[1-9]\d*$/

export function isCartDraft(lines: CartLineDraft[]) {
  return lines.every((line) => DIGITS.test(line.id) && DIGITS.test(line.quantity))
    && new Set(lines.map((line) => line.id)).size === lines.length
}

/** The ACP contract wants a JSON integer; write the digits as they are instead of going through a JS number. */
function linesBody(lines: CartLineDraft[]) {
  if (!isCartDraft(lines)) throw new Error('商品 ID 和数量须为正整数，且商品不能重复')
  return `{"line_items":[${lines.map((line) => `{"id":"${line.id}","quantity":${line.quantity}}`).join(',')}]}`
}

function keepDigits(raw: string) {
  if (typeof raw !== 'string' || !raw) return raw
  try {
    return JSON.parse(raw.replace(/("(?:quantity|amount|unit_amount)"\s*:\s*)(\d+)/g, '$1"$2"'))
  } catch {
    return raw
  }
}

function call(method: 'GET' | 'POST' | 'PUT', url: string, data?: string) {
  return request<SellerAgentCart>({
    url,
    method,
    data,
    headers: data === undefined ? undefined : { 'Content-Type': 'application/json' },
    transformResponse: [keepDigits],
  })
}

const BASE = '/admin/agent/carts'

export const createSellerAgentCart = (lines: CartLineDraft[]) => call('POST', BASE, linesBody(lines))
export const getSellerAgentCart = (id: string) => call('GET', `${BASE}/${encodeURIComponent(id)}`)
export const replaceSellerAgentCart = (id: string, lines: CartLineDraft[]) =>
  call('PUT', `${BASE}/${encodeURIComponent(id)}`, linesBody(lines))
export const cancelSellerAgentCart = (id: string) => call('POST', `${BASE}/${encodeURIComponent(id)}/cancel`)
