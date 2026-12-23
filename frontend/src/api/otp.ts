import { request, requestWithMessage } from './request'
import type { LoginResult } from './auth'

/** AG-029：发送买家手机号登录验证码。服务端不把验证码放进响应。 */
export function sendPhoneCode(phone: string) {
  return request<void>({
    url: '/auth/phone/code',
    method: 'POST',
    data: { phone },
  })
}

/** AG-029：手机号验证码登录；未注册时由服务端按手机号自动建号。 */
export function loginByPhone(phone: string, code: string) {
  return request<LoginResult>({
    url: '/auth/phone/login',
    method: 'POST',
    data: { phone, code },
  })
}

/** AG-029：验证码登录后引导买家设置或重置登录密码（需买家登录态）。 */
export function setMyPassword(newPassword: string) {
  return requestWithMessage<void>({
    url: '/me/password',
    method: 'PUT',
    data: { newPassword },
  })
}
