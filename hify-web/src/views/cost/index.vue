<template>
  <PageHeader
    title="成本用量"
    description="按天预聚合的 token 用量与调用成本，附逐次调用明细。成本取自每次调用落库的价格快照。"
  >
    <template #actions>
      <el-button :loading="dashboardLoading" @click="reloadAll">刷新</el-button>
    </template>
  </PageHeader>

  <!-- 筛选栏：区间 / 应用 / 模型，看板与明细共用这一组条件 -->
  <div class="card">
    <div class="toolbar">
      <el-date-picker
        v-model="dateRange"
        type="daterange"
        unlink-panels
        range-separator="至"
        start-placeholder="开始日期"
        end-placeholder="结束日期"
        value-format="YYYY-MM-DD"
        :clearable="false"
        class="toolbar-range"
      />
      <el-select
        v-model="appFilter"
        placeholder="全部应用"
        clearable
        filterable
        class="toolbar-select"
      >
        <el-option
          v-for="app in appOptions"
          :key="app.id"
          :value="app.id"
          :label="app.name"
        />
      </el-select>
      <el-select
        v-model="modelFilter"
        placeholder="全部模型"
        clearable
        filterable
        class="toolbar-select"
      >
        <el-option
          v-for="model in modelOptions"
          :key="model.id"
          :value="model.id"
          :label="model.name"
        />
      </el-select>
      <el-button type="primary" @click="handleSearch">查询</el-button>
      <span class="toolbar-hint">
        看板区间上限 366 天，明细上限 90 天；成本不含知识库向量化（embedding）调用，调用次数含失败
      </span>
    </div>
  </div>

  <!-- 总览：全部来自 cost_usage_stat 的预聚合结果 -->
  <div v-loading="dashboardLoading" class="card stat-card">
    <div class="stat-row">
      <div class="stat-item">
        <span class="stat-label">总成本</span>
        <span class="stat-value stat-value-cost">{{ formatCost(overview?.totalCost) }}</span>
      </div>
      <div class="stat-item">
        <span class="stat-label">总 tokens</span>
        <span class="stat-value">{{ formatNumber(overview?.totalTokens) }}</span>
        <span class="stat-sub">
          输入 {{ formatNumber(overview?.promptTokens) }} / 输出
          {{ formatNumber(overview?.completionTokens) }}
        </span>
      </div>
      <div class="stat-item">
        <span class="stat-label">调用次数</span>
        <span class="stat-value">{{ formatNumber(overview?.callCount) }}</span>
        <span class="stat-sub">含失败与超时（不计 token）</span>
      </div>
      <div class="stat-item">
        <span class="stat-label">活跃天数</span>
        <span class="stat-value">{{ formatNumber(overview?.activeDays) }}</span>
        <span class="stat-sub">区间内有调用的天数</span>
      </div>
    </div>
  </div>

  <!-- 每日趋势：后端已把区间内无数据的日子补成 0 行 -->
  <div class="card">
    <h3 class="card-title">每日趋势</h3>
    <el-table :data="trend" size="small" max-height="340">
      <el-table-column prop="statDate" label="日期" width="120" />
      <el-table-column label="成本" min-width="200">
        <template #default="{ row }">
          <div class="cost-cell">
            <span class="cost-value">{{ formatCost(row.totalCost) }}</span>
            <el-progress
              :percentage="percent(row.totalCost, trendMaxCost)"
              :stroke-width="6"
              :show-text="false"
            />
          </div>
        </template>
      </el-table-column>
      <el-table-column label="调用次数" width="100" align="right">
        <template #default="{ row }">{{ formatNumber(row.callCount) }}</template>
      </el-table-column>
      <el-table-column label="输入 tokens" width="130" align="right">
        <template #default="{ row }">{{ formatNumber(row.promptTokens) }}</template>
      </el-table-column>
      <el-table-column label="输出 tokens" width="130" align="right">
        <template #default="{ row }">{{ formatNumber(row.completionTokens) }}</template>
      </el-table-column>
      <el-table-column label="合计 tokens" width="130" align="right">
        <template #default="{ row }">{{ formatNumber(row.totalTokens) }}</template>
      </el-table-column>
      <template #empty>
        <el-empty description="该区间没有调用记录" :image-size="80" />
      </template>
    </el-table>
  </div>

  <!-- 排行：按应用 / 按模型各一张，进度条按本表内最大值归一 -->
  <div class="rank-grid">
    <div class="card">
      <h3 class="card-title">按应用</h3>
      <el-table :data="byApp" size="small" max-height="340">
        <el-table-column label="应用" min-width="140">
          <template #default="{ row }">{{ appName(row.appId) }}</template>
        </el-table-column>
        <el-table-column label="成本" min-width="160">
          <template #default="{ row }">
            <div class="cost-cell">
              <span class="cost-value">{{ formatCost(row.totalCost) }}</span>
              <el-progress
                :percentage="percent(row.totalCost, appMaxCost)"
                :stroke-width="6"
                :show-text="false"
              />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="调用次数" width="100" align="right">
          <template #default="{ row }">{{ formatNumber(row.callCount) }}</template>
        </el-table-column>
        <el-table-column label="tokens" width="110" align="right">
          <template #default="{ row }">{{ formatNumber(row.totalTokens) }}</template>
        </el-table-column>
        <template #empty>
          <el-empty description="该区间没有调用记录" :image-size="80" />
        </template>
      </el-table>
    </div>

    <div class="card">
      <h3 class="card-title">按模型</h3>
      <el-table :data="byModel" size="small" max-height="340">
        <el-table-column label="模型" min-width="140">
          <template #default="{ row }">{{ modelName(row.modelId) }}</template>
        </el-table-column>
        <el-table-column label="成本" min-width="160">
          <template #default="{ row }">
            <div class="cost-cell">
              <span class="cost-value">{{ formatCost(row.totalCost) }}</span>
              <el-progress
                :percentage="percent(row.totalCost, modelMaxCost)"
                :stroke-width="6"
                :show-text="false"
              />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="调用次数" width="100" align="right">
          <template #default="{ row }">{{ formatNumber(row.callCount) }}</template>
        </el-table-column>
        <el-table-column label="tokens" width="110" align="right">
          <template #default="{ row }">{{ formatNumber(row.totalTokens) }}</template>
        </el-table-column>
        <template #empty>
          <el-empty description="该区间没有调用记录" :image-size="80" />
        </template>
      </el-table>
    </div>
  </div>

  <!-- 明细：单表查 llm_call_log，必带时间范围（由 fetchCallLogPage 注入） -->
  <div class="card">
    <div class="toolbar">
      <el-select
        v-model="statusFilter"
        placeholder="全部状态"
        clearable
        class="toolbar-status"
      >
        <el-option
          v-for="(label, value) in CALL_STATUS_LABEL"
          :key="value"
          :value="value"
          :label="label"
        />
      </el-select>
      <el-button @click="handleSearch">查询</el-button>
      <span class="toolbar-hint">
        逐次调用记录；明细不记 user_id / 会话 / 节点，所以看得到「哪个应用调了哪个模型」，看不到「谁调的」
      </span>
    </div>

    <HifyTable ref="tableRef" :columns="columns" :api="fetchCallLogPage">
      <template #createTime="{ row }">
        <span class="mono">{{ row.createTime }}</span>
      </template>
      <template #app="{ row }">{{ appName(row.appId) }}</template>
      <template #model="{ row }">{{ detailModelName(row) }}</template>
      <template #status="{ row }">
        <el-tooltip
          v-if="row.status === 'FAILED' && row.errorMsg"
          :content="row.errorMsg"
          placement="top"
          effect="dark"
        >
          <el-tag size="small" type="danger">失败</el-tag>
        </el-tooltip>
        <el-tag v-else size="small" :type="CALL_STATUS_TAG[row.status as CostCallStatus]">
          {{ CALL_STATUS_LABEL[row.status as CostCallStatus] || row.status }}
        </el-tag>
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
        <el-tooltip v-if="row.traceId" :content="row.traceId" placement="top" effect="dark">
          <span class="mono">{{ shortId(row.traceId) }}</span>
        </el-tooltip>
        <span v-else class="text-secondary">—</span>
      </template>
    </HifyTable>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import { formatCost, formatNumber } from '@/utils/format'
import { getAppPage, type App } from '@/api/system/app'
import {
  CALL_STATUS_LABEL,
  CALL_STATUS_TAG,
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

/** 控件上的区间；daterange 清空后会是 null，所以类型带上 null */
const dateRange = ref<[string, string] | null>([...initialRange])
/** 已提交给后端的区间。点「查询」才同步，避免选日期过程中反复请求 */
const appliedRange = ref<[string, string]>([...initialRange])

const appFilter = ref('')
const modelFilter = ref('')
const statusFilter = ref<CostCallStatus | ''>('')

function handleSearch() {
  // 清空日期后 v-model 为 null，兜底回默认区间（接口强制要求时间范围）
  const range = dateRange.value ?? defaultRange()
  dateRange.value = range
  appliedRange.value = range
  loadDashboard()
  tableRef.value?.search()
}

/** 头部「刷新」：保留当前页与筛选，只重取数据 */
function reloadAll() {
  loadDashboard()
  tableRef.value?.refresh()
}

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

/** 成本占本表最大值的百分比，给进度条用（el-progress 只吃 0-100） */
function percent(value: number, max: number): number {
  const amount = Number(value) || 0
  if (!Number.isFinite(amount) || !Number.isFinite(max) || max <= 0 || amount <= 0) return 0
  return Math.min(100, Math.round((amount / max) * 1000) / 10)
}

async function loadDashboard() {
  dashboardLoading.value = true
  try {
    const [startDate, endDate] = appliedRange.value
    dashboard.value = await getCostDashboard({
      startDate,
      endDate,
      appId: appFilter.value || undefined,
      modelId: modelFilter.value || undefined,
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
  const [startDate, endDate] = appliedRange.value
  const query: CostCallLogQuery = {
    ...params,
    startDate,
    endDate,
    appId: appFilter.value || undefined,
    modelId: modelFilter.value || undefined,
    status: statusFilter.value || undefined,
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
.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--spacing-gap);
}

.toolbar-range {
  width: 260px;
}

.toolbar-select {
  width: 160px;
}

.toolbar-status {
  width: 140px;
}

.toolbar-hint {
  margin-left: auto;
  font-size: 12px;
  line-height: 1.5;
  text-align: right;
  color: var(--el-text-color-secondary);
}

.card + .card,
.card + .rank-grid,
.rank-grid + .card {
  margin-top: var(--spacing-gap);
}

.stat-card {
  min-height: 96px;
}

.stat-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: var(--spacing-gap);
}

.stat-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding-right: var(--space-3);
  border-right: 1px solid var(--card-border);
}

.stat-item:last-child {
  border-right: none;
}

.stat-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.stat-value {
  font-size: 24px;
  font-weight: 600;
  line-height: 1.2;
  color: var(--color-text-1);
}

.stat-value-cost {
  color: var(--el-color-primary);
}

.stat-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.card-title {
  margin: 0 0 var(--spacing-gap);
  font-size: 14px;
  font-weight: 600;
  color: var(--color-text-1);
}

.rank-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(380px, 1fr));
  gap: var(--spacing-gap);
}

.cost-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.cost-value {
  font-family: var(--font-mono);
  font-size: 13px;
  color: var(--color-text-1);
}

.text-secondary {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.mono {
  font-family: var(--font-mono);
  font-size: 12px;
}
</style>
