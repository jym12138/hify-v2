/**
 * 展示层格式化工具。
 *
 * 后端把 Long 统一序列化成字符串（防雪花 ID 丢精度，见 framework/JacksonConfig），
 * 所以字节数、计数这类 Long 字段进到前端都是 string，格式化前需先转数字。
 */

/**
 * 字节数 → 人类可读大小（B / KB / MB / GB）。
 *
 * @param size 字节数，接受字符串（后端 Long 序列化结果）或数字
 */
export function formatFileSize(size: string | number | null | undefined): string {
  if (size === null || size === undefined || size === '') return '—'
  const bytes = typeof size === 'number' ? size : Number(size)
  if (!Number.isFinite(bytes) || bytes < 0) return '—'
  if (bytes < 1024) return `${bytes} B`
  const units = ['KB', 'MB', 'GB', 'TB']
  let value = bytes / 1024
  let unitIndex = 0
  while (value >= 1024 && unitIndex < units.length - 1) {
    value /= 1024
    unitIndex += 1
  }
  return `${value.toFixed(value >= 100 ? 0 : 1)} ${units[unitIndex]}`
}

/**
 * 起止时间 → 耗时文本。
 *
 * @param start 开始时间（后端 LocalDateTime 序列化结果）
 * @param end 结束时间；为空表示仍在进行中，按当前时间计算
 */
export function formatDuration(
  start?: string | null,
  end?: string | null,
): string {
  if (!start) return '—'
  const from = new Date(start).getTime()
  const to = end ? new Date(end).getTime() : Date.now()
  if (!Number.isFinite(from) || !Number.isFinite(to) || to < from) return '—'
  const ms = to - from
  if (ms < 1000) return `${ms} ms`
  const seconds = ms / 1000
  if (seconds < 60) return `${seconds.toFixed(1)} s`
  return `${Math.floor(seconds / 60)} 分 ${Math.round(seconds % 60)} 秒`
}

/**
 * 金额 → `¥` + 自适应精度的文本。
 *
 * <p>成本量级跨度极大：单价按「元/token」记，一次调用可能只有 0.0003 元，也可能到几十万元。
 * 固定两位小数会把小额全显示成 ¥0.00，固定六位又让大额拖一串零。所以：至少 2 位、
 * 最多 6 位（`numeric(16,6)` 的精度上限），并去掉多余的尾随零。</p>
 *
 * @param value 金额，接受字符串（后端 BigDecimal 也可能序列化成字符串）或数字
 */
export function formatCost(value: string | number | null | undefined): string {
  if (value === null || value === undefined || value === '') return '—'
  const amount = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(amount)) return '—'

  const [intPart, decPart] = Math.abs(amount).toFixed(6).split('.')
  const trimmed = decPart.replace(/0+$/, '')
  const decimals = trimmed.length < 2 ? decPart.slice(0, 2) : trimmed
  const grouped = intPart.replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  return `${amount < 0 ? '-' : ''}¥${grouped}.${decimals}`
}

/**
 * 计数 → 千分位文本（token 数、调用次数）。
 *
 * @param value 计数，接受字符串（后端 Long 序列化结果）或数字
 */
export function formatNumber(value: string | number | null | undefined): string {
  if (value === null || value === undefined || value === '') return '—'
  const count = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(count)) return '—'
  return count.toLocaleString('zh-CN')
}

/** 后端 JSON 字段 → 可读文本（空值给空串，字符串原样返回，其余 pretty-print） */
export function formatJson(value: unknown): string {
  if (value === null || value === undefined) return ''
  if (typeof value === 'string') return value
  try {
    return JSON.stringify(value, null, 2)
  } catch {
    return String(value)
  }
}
