/**
 * AG-034 图片地址守卫：展示给买家的图片一律走 HTTPS，危险协议（javascript:/data: 等）直接丢弃。
 * 站内相对路径保持不变，便于开发代理和本地占位图。
 */

const PLACEHOLDER_IMAGE = '/placeholder-product.svg'

export function normalizeMediaUrl(url: string | null | undefined): string | undefined {
  const value = (url ?? '').trim()
  if (!value) return undefined
  if (/^https:\/\//i.test(value)) return value
  if (/^http:\/\//i.test(value)) return `https://${value.slice('http://'.length)}`
  if (value.startsWith('//')) return `https:${value}`
  if (/^[a-z][a-z0-9+.-]*:/i.test(value)) return undefined
  return value
}

export function toHttpsMediaUrl(url: string | null | undefined, fallback = PLACEHOLDER_IMAGE): string {
  return normalizeMediaUrl(url) ?? fallback
}

/** 优先取原本就是 HTTPS 的图，其次第一个可用图；都不安全时返回 undefined。 */
export function pickHttpsImage(urls: string[] | null | undefined): string | undefined {
  const entries = (urls ?? [])
    .map((url) => ({ raw: (url ?? '').trim(), normalized: normalizeMediaUrl(url) }))
    .filter((entry): entry is { raw: string; normalized: string } => Boolean(entry.normalized))
  if (entries.length === 0) return undefined
  const preferred = entries.find((entry) => /^https:\/\//i.test(entry.raw)) ?? entries[0]
  return preferred.normalized
}

export { PLACEHOLDER_IMAGE }
