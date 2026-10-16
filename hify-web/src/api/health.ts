import { get } from '@/utils/request'

/** 健康检查响应（后端实现后按实际字段调整） */
export interface HealthStatus {
  status: string
}

/**
 * 健康检查：GET /api/v1/health
 * 注意：request 的 baseURL 已为 /api，此处只需传 /v1/health
 */
export function getHealth(): Promise<HealthStatus> {
  return get<HealthStatus>('/v1/health')
}
