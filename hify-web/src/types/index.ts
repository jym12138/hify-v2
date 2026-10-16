/**
 * 与后端统一约定对齐的基础类型。
 * 后端返回统一走 Result<T>（code=200 成功），分页走 PageResult<T>。
 * 详见 docs/code-organization.md §5、§8.3。
 */

/** 统一返回结构 */
export interface Result<T = unknown> {
  code: number
  message: string
  data: T
}

/** 分页结果结构 */
export interface PageResult<T> {
  list: T[]
  total: number
  page: number
  pageSize: number
}

/** 分页请求参数（page 从 1 开始，pageSize 默认 20、上限 100） */
export interface PageQuery {
  page: number
  pageSize: number
}
