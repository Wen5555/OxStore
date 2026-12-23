import { ApiError } from '../api/request'

/**
 * AG-034 订单隐私口径：
 * 未登录、非本人（40302）或订单不存在（40405）统一用同一句话，不区分原因，避免泄露订单是否存在。
 * 页面在拿到这个结果时不能再渲染上一次的订单快照（含手机号、收货地址）。
 */
export const ORDER_ACCESS_DENIED_MESSAGE = '订单不存在或无权查看'

const ORDER_ACCESS_DENIED_CODES = new Set([40302, 40405])

export function isOrderAccessDenied(error: unknown): boolean {
  return error instanceof ApiError
    && error.code !== undefined
    && ORDER_ACCESS_DENIED_CODES.has(error.code)
}

export function orderDetailErrorMessage(error: unknown, fallback = '订单加载失败，请稍后重试。') {
  return isOrderAccessDenied(error) ? ORDER_ACCESS_DENIED_MESSAGE : fallback
}
