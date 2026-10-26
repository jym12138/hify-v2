<template>
  <div class="page">
    <PageHeader
      title="成本用量"
      description="按天预聚合的 token 用量与调用成本，附逐次调用明细。成本取自每次调用落库的价格快照。"
    >
      <template #actions>
        <Button variant="outline" :disabled="dashboardLoading" @click="reloadAll">
          <Loader2 v-if="dashboardLoading" class="size-4 animate-spin" />
          刷新
        </Button>
      </template>
    </PageHeader>

    <!-- 筛选栏：区间 / 应用 / 模型，看板与明细共用这一组条件 -->
    <div class="card filter-card">
      <div class="filter-row">
        <Input v-model="startDate" type="date" class="range-input" aria-label="开始日期" />
        <span class="range-sep">至</span>
        <Input v-model="endDate" type="date" class="range-input" aria-label="结束日期" />
        <Select v-model="appFilter">
          <SelectTrigger class="toolbar-select">
            <SelectValue placeholder="全部应用" />
          </SelectTrigger>
          <SelectContent position="popper">
            <SelectItem value="ALL">全部应用</SelectItem>
            <SelectItem v-for="app in appOptions" :key="app.id" :value="app.id">{{ app.name }}</SelectItem>
          </SelectContent>
        </Select>
        <Select v-model="modelFilter">
          <SelectTrigger class="toolbar-select">
            <SelectValue placeholder="全部模型" />
          </SelectTrigger>
          <SelectContent position="popper">
            <SelectItem value="ALL">全部模型</SelectItem>
            <SelectItem v-for="model in modelOptions" :key="model.id" :value="model.id">
              {{ model.name }}
            </SelectItem>
          </SelectContent>
        </Select>
        <Button @click="handleSearch">查询</Button>
      </div>
      <p class="filter-note">
        看板区间上限 366 天，明细上限 90 天；成本不含知识库向量化（embedding）调用，调用次数含失败
      </p>
    </div>

    <!-- 总览：全部来自 cost_usage_stat 的预聚合结果 -->
    <div class="stat-grid">
      <div class="stat-card">
        <span class="stat-label">总成本</span>
        <span class="stat-value">{{ formatCost(overview?.totalCost) }}</span>
        <span class="stat-sub">区间内全部调用</span>
      </div>
      <div class="stat-card">
        <span class="stat-label">总 tokens</span>
        <span class="stat-value">{{ formatNumber(overview?.totalTokens) }}</span>
        <span class="stat-sub">
          输入 {{ formatNumber(overview?.promptTokens) }} / 输出
          {{ formatNumber(overview?.completionTokens) }}
        </span>
      </div>
      <div class="stat-card">
        <span class="stat-label">调用次数</span>
        <span class="stat-value">{{ formatNumber(overview?.callCount) }}</span>
        <span class="stat-sub">含失败与超时（不计 token）</span>
      </div>
      <div class="stat-card">
        <span class="stat-label">活跃天数</span>
        <span class="stat-value">{{ formatNumber(overview?.activeDays) }}</span>
        <span class="stat-sub">区间内有调用的天数</span>
      </div>
    </div>

    <!-- 每日趋势：后端已把区间内无数据的日子补成 0 行 -->
    <div class="panel">
      <div class="panel-heading">每日趋势</div>
      <HifyEmpty v-if="!trend.length" description="该区间没有调用记录" />
      <div v-else class="table-wrap">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead class="w-[120px]">日期</TableHead>
              <TableHead class="min-w-[200px]">成本</TableHead>
              <TableHead class="text-right">调用次数</TableHead>
              <TableHead class="text-right">输入 tokens</TableHead>
              <TableHead class="text-right">输出 tokens</TableHead>
              <TableHead class="text-right">合计 tokens</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            <TableRow v-for="row in trend" :key="row.statDate">
              <TableCell>{{ row.statDate }}</TableCell>
              <TableCell>
                <div class="cost-cell">
                  <span class="cost-value">{{ formatCost(row.totalCost) }}</span>
                  <Progress :model-value="percent(row.totalCost, trendMaxCost)" class="h-1.5" />
                </div>
              </TableCell>
              <TableCell class="text-right">{{ formatNumber(row.callCount) }}</TableCell>
              <TableCell class="text-right">{{ formatNumber(row.promptTokens) }}</TableCell>
              <TableCell class="text-right">{{ formatNumber(row.completionTokens) }}</TableCell>
              <TableCell class="text-right">{{ formatNumber(row.totalTokens) }}</TableCell>
            </TableRow>
          </TableBody>
        </Table>
      </div>
    </div>

    <!-- 排行：按应用 / 按模型各一张，进度条按本表内最大值归一 -->
    <div class="rank-grid">
      <div class="panel">
        <div class="panel-heading">按应用</div>
        <HifyEmpty v-if="!byApp.length" description="该区间没有调用记录" />
        <div v-else class="table-wrap">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead class="min-w-[140px]">应用</TableHead>
                <TableHead class="min-w-[160px]">成本</TableHead>
                <TableHead class="text-right">调用次数</TableHead>
                <TableHead class="text-right">tokens</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow v-for="row in byApp" :key="row.appId">
                <TableCell>{{ appName(row.appId) }}</TableCell>
                <TableCell>
                  <div class="cost-cell">
                    <span class="cost-value">{{ formatCost(row.totalCost) }}</span>
                    <Progress :model-value="percent(row.totalCost, appMaxCost)" class="h-1.5" />
                  </div>
                </TableCell>
                <TableCell class="text-right">{{ formatNumber(row.callCount) }}</TableCell>
                <TableCell class="text-right">{{ formatNumber(row.totalTokens) }}</TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </div>
      </div>

      <div class="panel">
        <div class="panel-heading">按模型</div>
        <HifyEmpty v-if="!byModel.length" description="该区间没有调用记录" />
        <div v-else class="table-wrap">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead class="min-w-[140px]">模型</TableHead>
                <TableHead class="min-w-[160px]">成本</TableHead>
                <TableHead class="text-right">调用次数</TableHead>
                <TableHead class="text-right">tokens</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow v-for="row in byModel" :key="row.modelId">
                <TableCell>{{ modelName(row.modelId) }}</TableCell>
                <TableCell>
                  <div class="cost-cell">
                    <span class="cost-value">{{ formatCost(row.totalCost) }}</span>
                    <Progress :model-value="percent(row.totalCost, modelMaxCost)" class="h-1.5" />
                  </div>
                </TableCell>
                <TableCell class="text-right">{{ formatNumber(row.callCount) }}</TableCell>
                <TableCell class="text-right">{{ formatNumber(row.totalTokens) }}</TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </div>
      </div>
    </div>

    <!-- 明细：单表查 llm_call_log，必带时间范围（由 fetchCallLogPage 注入） -->
    <div class="panel detail-panel">
      <div class="toolbar-bar">
        <span class="panel-heading-inline">逐次调用明细</span>
        <Select v-model="statusFilter">
          <SelectTrigger class="toolbar-status">
            <SelectValue placeholder="全部状态" />
          </SelectTrigger>
          <SelectContent position="popper">
            <SelectItem value="ALL">全部状态</SelectItem>
            <SelectItem
              v-for="(label, value) in CALL_STATUS_LABEL"
              :key="value"
              :value="value"
            >
              {{ label }}
            </SelectItem>
          </SelectContent>
        </Select>
        <span class="toolbar-hint">
          明细不记 user_id / 会话 / 节点，只能看到「哪个应用调了哪个模型」
        </span>
      </div>

      <HifyTable ref="tableRef" :columns="columns" :api="fetchCallLogPage">
        <template #createTime="{ row }">
          <span class="mono">{{ row.createTime }}</span>
        </template>
        <template #app="{ row }">{{ appName(row.appId) }}</template>
        <template #model="{ row }">{{ detailModelName(row) }}</template>
        <template #status="{ row }">
          <Tooltip v-if="row.status === 'FAILED' && row.errorMsg">
            <TooltipTrigger as-child>
              <span class="status failed">
                <span class="dot"></span>
                失败
              </span>
            </TooltipTrigger>
            <TooltipContent class="max-w-[360px]">{{ row.errorMsg }}</TooltipContent>
          </Tooltip>
          <span v-else class="status" :class="{ failed: row.status === 'FAILED' }">
            <span class="dot"></span>
            {{ CALL_STATUS_LABEL[row.status as CostCallStatus] || row.status }}
          </span>
        </template>
        <template #latency="{ row }">
          <span class="text-secondary">{{ row.latencyMs == null ? '—' : `${row.latencyMs} ms` }}</span>
        </template>
        <template #tokens="{ row }">
          <span class="mono">{{ formatNumber(row.totalTokens) }}</span>
          <span class="text-secondary">
            （{{ formatNumber(row.promptTokens) }} / {{ formatNumber(row.completionTokens) }}）
          </span>
        </template>
        <template #cost="{ row }">
          <span class="cost-value">{{ formatCost(row.totalCost) }}</span>
        </template>
        <template #traceId="{ row }">
          <Tooltip v-if="row.traceId">
            <TooltipTrigger as-child>
              <span class="mono">{{ shortId(row.traceId) }}</span>
            </TooltipTrigger>
            <TooltipContent>{{ row.traceId }}</TooltipContent>
          </Tooltip>
          <span v-else class="text-secondary">—</span>
        </template>
      </HifyTable>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { Loader2 } from '@lucide/vue'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyEmpty from '@/components/HifyEmpty.vue'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Progress } from '@/components/ui/progress'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { formatCost, formatNumber } from '@/utils/format'
import { getAppPage, type App } from '@/api/system/app'
import {
  CALL_STATUS_LABEL,
  UNSET_ID,
  getCostCallLogPage,
  getCostDashboard,
  getCostModelOptions,
  type CostCallStatus,
  type CostCallLog,
  type CostCallLogQuery,
  type CostDashboard,
} from '@/api/cost'
import type { LlmModel } from '@/api/llm/provider'
import type { PageQuery, PageResult } from '@/types'

/**
 * 成本用量页。
 *
 * <p>数据来自两个方向相反的接口（见 docs/tech-solutions.md §2.10）：看板走预聚合表
 * {@code cost_usage_stat}，明细走日志表 {@code llm_call_log}（强制带时间范围）。</p>
 *
 * <p>两处刻意的取舍：趋势与排行用<b>进度条</b>而不是图表（项目零图表依赖）；
 * 排行不分页、不截断，这样「排行各行之和 = 总览」在页面上肉眼可验。</p>
 */

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

const tableRef = ref<HifyTableExpose>()

// ---------------- 筛选条件 ----------------

/** 默认近 7 天（含今天） */
function defaultRange(): [string, string] {
  const end = new Date()
  const start = new Date()
  start.setDate(start.getDate() - 6)
  return [formatDate(start), formatDate(end)]
}

function formatDate(date: Date): string {
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${date.getFullYear()}-${month}-${day}`
}

const initialRange = defaultRange()

/** 控件上的区间 */
const startDate = ref(initialRange[0])
const endDate = ref(initialRange[1])
/** 已提交给后端的区间。点「查询」才同步，避免选日期过程中反复请求 */
const appliedRange = ref<[string, string]>([...initialRange])

const appFilter = ref('ALL')
const modelFilter = ref('ALL')
const statusFilter = ref<CostCallStatus | 'ALL'>('ALL')

function handleSearch() {
  // 日期被清空时兜底回默认区间（接口强制要求时间范围）
  const [start, end] =
    startDate.value && endDate.value ? [startDate.value, endDate.value] : defaultRange()
  startDate.value = start
  endDate.value = end
  appliedRange.value = [start, end]
  loadDashboard()
  tableRef.value?.search()
}

/** 头部「刷新」：保留当前页与筛选，只重取数据 */
function reloadAll() {
  loadDashboard()
  tableRef.value?.refresh()
}

// 状态只在明细里有意义，切换时只重查明细，不重算看板
watch(statusFilter, () => tableRef.value?.search())

// ---------------- 看板 ----------------

const dashboard = ref<CostDashboard | null>(null)
const dashboardLoading = ref(false)

const overview = computed(() => dashboard.value?.overview ?? null)
const trend = computed(() => dashboard.value?.trend ?? [])
const byApp = computed(() => dashboard.value?.byApp ?? [])
const byModel = computed(() => dashboard.value?.byModel ?? [])

const trendMaxCost = computed(() => maxCost(trend.value))
const appMaxCost = computed(() => maxCost(byApp.value))
const modelMaxCost = computed(() => maxCost(byModel.value))

function maxCost(rows: { totalCost: number }[]): number {
  return rows.reduce((max, row) => Math.max(max, Number(row.totalCost) || 0), 0)
}

/** 成本占本表最大值的百分比，给进度条用（0-100） */
function percent(value: number, max: number): number {
  const amount = Number(value) || 0
  if (!Number.isFinite(amount) || !Number.isFinite(max) || max <= 0 || amount <= 0) return 0
  return Math.min(100, Math.round((amount / max) * 1000) / 10)
}

async function loadDashboard() {
  dashboardLoading.value = true
  try {
    const [start, end] = appliedRange.value
    dashboard.value = await getCostDashboard({
      startDate: start,
      endDate: end,
      appId: appFilter.value === 'ALL' ? undefined : appFilter.value,
      modelId: modelFilter.value === 'ALL' ? undefined : modelFilter.value,
    })
  } catch {
    // 失败提示已由 request 拦截器统一处理，这里只清空避免显示上一次的旧数
    dashboard.value = null
  } finally {
    dashboardLoading.value = false
  }
}

// ---------------- 明细 ----------------

const columns = [
  { label: '时间', prop: 'createTime', slot: 'createTime', width: 180 },
  { label: '应用', prop: 'appId', slot: 'app', minWidth: 120 },
  { label: '模型', prop: 'modelId', slot: 'model', minWidth: 140 },
  { label: '状态', prop: 'status', slot: 'status', width: 90 },
  { label: '耗时', prop: 'latencyMs', slot: 'latency', width: 100 },
  { label: 'tokens（输入/输出）', prop: 'totalTokens', slot: 'tokens', width: 220 },
  { label: '成本', prop: 'totalCost', slot: 'cost', width: 130 },
  { label: 'traceId', prop: 'traceId', slot: 'traceId', width: 140 },
]

/**
 * 明细接口包装。
 *
 * <p>{@link HifyTable} 挂载即 fetchData 且只传 {page, pageSize}，而明细接口强制要时间范围，
 * 所以默认区间与筛选条件必须在这里注入，否则首屏必然报错。</p>
 */
function fetchCallLogPage(params: PageQuery): Promise<PageResult<CostCallLog>> {
  const [start, end] = appliedRange.value
  const query: CostCallLogQuery = {
    ...params,
    startDate: start,
    endDate: end,
    appId: appFilter.value === 'ALL' ? undefined : appFilter.value,
    modelId: modelFilter.value === 'ALL' ? undefined : modelFilter.value,
    status: statusFilter.value === 'ALL' ? undefined : statusFilter.value,
  }
  return getCostCallLogPage(query)
}

// ---------------- 应用 / 模型名解析 ----------------

const appOptions = ref<App[]>([])
const modelOptions = ref<LlmModel[]>([])
const appNameMap = computed(() => new Map(appOptions.value.map((app) => [app.id, app.name])))
const modelNameMap = computed(() => new Map(modelOptions.value.map((m) => [m.id, m.name])))

/**
 * appId → 应用名。
 *
 * <p>{@code '0'} 是后端把 NULL 折出来的「未归属」哨兵（雪花 id 不会是 0），
 * 不特殊处理会显示成「已删除(0)」误导人。</p>
 */
function appName(id?: string | null): string {
  if (!id) return '—'
  if (id === UNSET_ID) return '未归属'
  return appNameMap.value.get(id) ?? `已删除(${id})`
}

/** modelId → 模型名；{@code '0'} 表示源记录没有 model_id */
function modelName(id?: string | null): string {
  if (!id) return '—'
  if (id === UNSET_ID) return '未知模型'
  return modelNameMap.value.get(id) ?? `已删除(${id})`
}

/**
 * 明细行的模型名。
 *
 * <p>与排行表保持同一套显示名（都按 id 解析），只在模型已被删除时回落到落库快照
 * {@code modelName}——那是调用时的真实模型名，比裸 id 有用得多。
 * 直接用快照会和排行表对不上：快照存的是调用名（deepseek-flash），展示名是 DeepSeek-Flash。</p>
 */
function detailModelName(row: CostCallLog): string {
  const id = row.modelId
  if (id && id !== UNSET_ID) {
    const name = modelNameMap.value.get(id)
    if (name) return name
    return `已删除(${row.modelName || id})`
  }
  return row.modelName || '未知模型'
}

/** 雪花 id 太长，列表里截尾显示，完整值挂在 tooltip 上 */
function shortId(id?: string | null): string {
  if (!id) return '—'
  return id.length > 12 ? `…${id.slice(-12)}` : id
}

onMounted(async () => {
  loadDashboard()
  // 名字解析失败不阻塞页面（回落到显示 id），所以各自 try
  try {
    const apps = await getAppPage({ page: 1, pageSize: 100 })
    appOptions.value = apps.list ?? []
  } catch {
    appOptions.value = []
  }
  try {
    const models = await getCostModelOptions()
    modelOptions.value = models.list ?? []
  } catch {
    modelOptions.value = []
  }
})
</script>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: var(--spacing-gap);
}

/* ---------- 筛选 ---------- */
.filter-card {
  padding: 14px var(--spacing-card);
}

.filter-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-3);
}

.range-input {
  width: 148px;
}

.range-sep {
  color: var(--color-text-3);
  font-size: 13px;
}

.toolbar-select {
  width: 160px;
}

.filter-note {
  margin: var(--space-2) 0 0;
  font-size: 12px;
  line-height: 1.5;
  color: var(--color-text-3);
}

/* ---------- KPI：四张独立小卡 ---------- */
.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: var(--spacing-gap);
}

.stat-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 16px var(--spacing-card);
  border: 1px solid var(--card-border);
  border-radius: var(--card-radius);
  background-color: var(--card-bg);
  box-shadow: var(--card-shadow);
}

.stat-label {
  font-size: 12px;
  font-weight: 500;
  color: var(--color-text-3);
}

.stat-value {
  font-family: var(--font-mono);
  font-size: 24px;
  font-weight: 600;
  line-height: 1.25;
  letter-spacing: -0.01em;
  font-variant-numeric: tabular-nums;
  color: var(--color-text-1);
}

.stat-sub {
  font-size: 12px;
  color: var(--color-text-4);
}

/* ---------- 面板内表格 ---------- */
.table-wrap {
  max-height: 340px;
  overflow-y: auto;
}

.panel :deep([data-slot='table-head']) {
  position: sticky;
  top: 0;
  z-index: 1;
  height: 36px;
  padding: 8px 12px;
  background-color: var(--color-surface);
  border-bottom: 1px solid var(--color-border);
  font-size: 12px;
  font-weight: 500;
  color: var(--color-text-3);
}

.panel :deep([data-slot='table-cell']) {
  height: 44px;
  padding: 6px 12px;
  font-size: 12.5px;
  color: var(--color-text-2);
}

.panel :deep(tbody [data-slot='table-row']) {
  border-color: var(--color-neutral-100);
}

.panel :deep(tbody [data-slot='table-row']:hover) {
  background-color: var(--table-row-hover-bg);
}

/* 趋势表的日期列按等宽数字对齐 */
.panel :deep(tbody td:first-child) {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--color-text-2);
}

.rank-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(400px, 1fr));
  gap: var(--spacing-gap);
}

/* ---------- 明细 ---------- */
.detail-panel {
  display: flex;
  flex-direction: column;
}

.panel-heading-inline {
  font-size: 13px;
  font-weight: 600;
  color: var(--color-text-1);
  margin-right: auto;
}

.toolbar-status {
  width: 140px;
}

.toolbar-hint {
  font-size: 12px;
  line-height: 1.5;
  text-align: right;
  color: var(--color-text-3);
}

.cost-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.cost-value {
  font-family: var(--font-mono);
  font-size: 13px;
  font-variant-numeric: tabular-nums;
  color: var(--color-text-1);
}

.text-secondary {
  color: var(--color-text-3);
  font-size: 12px;
}

.mono {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--color-text-2);
}

.status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--color-text-2);
}

.status .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--color-success);
}

.status.failed {
  color: var(--color-text-3);
}

.status.failed .dot {
  background: var(--color-danger);
}
</style>
