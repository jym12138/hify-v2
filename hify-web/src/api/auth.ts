import { post } from '@/utils/request'
import type { User } from '@/api/system/user'

/** 登录出参 */
export interface LoginResult {
  /** sa-token 凭证，存入 localStorage，后续请求放 header: satoken */
  token: string
  /** 用户信息 */
  user: User
}

/** 登录：POST /api/v1/auth/login */
export function login(data: { username: string; password: string }): Promise<LoginResult> {
  return post<LoginResult>('/v1/auth/login', data)
}

/** 退出登录：POST /api/v1/auth/logout */
export function logout(): Promise<void> {
  return post<void>('/v1/auth/logout')
}

/** 修改密码：POST /api/v1/auth/change-password */
export function changePassword(data: { oldPassword: string; newPassword: string }): Promise<void> {
  return post<void>('/v1/auth/change-password', data)
}
