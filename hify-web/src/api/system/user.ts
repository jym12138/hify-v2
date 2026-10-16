import { get, post, put, del } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types'

/** 用户角色（单空间简单角色：管理员 / 成员 / 只读） */
export type UserRole = 'ADMIN' | 'MEMBER' | 'VIEWER'

export interface User {
  /** 雪花 ID（19 位），后端以字符串返回以避免 JS 精度丢失 */
  id: string
  username: string
  nickname: string
  role: UserRole
  email?: string
  enabled: boolean
  createdAt: string
}

/** 用户分页查询参数 */
export type UserQuery = PageQuery & {
  keyword?: string
  role?: UserRole
}

/** 新增 / 编辑用户入参 */
export interface UserPayload {
  username: string
  nickname: string
  role: UserRole
  email?: string
  /** 编辑时留空表示不修改 */
  password?: string
  enabled: boolean
}

/** 角色 → 中文名 */
export const ROLE_LABEL: Record<UserRole, string> = {
  ADMIN: '管理员',
  MEMBER: '成员',
  VIEWER: '只读',
}

export const ROLE_OPTIONS: { value: UserRole; label: string }[] = [
  { value: 'ADMIN', label: '管理员' },
  { value: 'MEMBER', label: '成员' },
  { value: 'VIEWER', label: '只读' },
]

/** 分页查询用户 */
export function getUserPage(params: UserQuery): Promise<PageResult<User>> {
  return get<PageResult<User>>('/v1/system/users', params)
}

/** 创建用户 */
export function createUser(data: UserPayload): Promise<User> {
  return post<User>('/v1/system/users', data)
}

/** 更新用户 */
export function updateUser(id: string, data: UserPayload): Promise<User> {
  return put<User>(`/v1/system/users/${id}`, data)
}

/** 删除用户 */
export function deleteUser(id: string): Promise<void> {
  return del<void>(`/v1/system/users/${id}`)
}
