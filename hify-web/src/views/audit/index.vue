<template>
  <div class="page">
  <PageHeader
    title="审计日志"
    description="写操作与登录事件的留痕。参数与结果已按字段黑名单脱敏（密码 / API Key / token 整体替换为 ***）。查询上限 90 天。"
  />

  <div class="panel page-panel">
    <Tabs v-model="activeTab" class="flex-1 min-h-0 flex flex-col">
      <!-- 下划线式 Tab：贴在面板顶部，与内容区共用一条 1px 分隔 -->
      <TabsList variant="line" class="tab-strip">
        <TabsTrigger value="operation">操作日志</TabsTrigger>
        <TabsTrigger value="login">登录日志</TabsTrigger>
      </TabsList>

      <!-- ================= 操作日志 ================= -->
      <TabsContent value="operation">
        <div class="toolbar">
          <Input v-model="opStartDate" type="date" class="range-input" />
          <span class="range-sep">至</span>
          <Input v-model="opEndDate" type="date" class="range-input" />
          <Select v-model="opUserFilter">
            <SelectTrigger class="toolbar-select">
              <SelectValue placeholder="全部用户" />
            </SelectTrigger>
            <SelectContent position="popper">
              <SelectItem value="ALL">全部用户</SelectItem>
              <SelectItem v-for="user in userOptions" :key="user.id" :value="user.id">
                {{ userLabel(user) }}
              </SelectItem>
            </SelectContent>
          </Select>
          <Select v-model="opModuleFilter">
            <SelectTrigger class="toolbar-select">
              <SelectValue placeholder="全部模块" />
            </SelectTrigger>
            <SelectContent position="popper">
              <SelectItem value="ALL">全部模块</SelectItem>
              <SelectItem v-for="(label, key) in MODULE_LABEL" :key="key" :value="key">
                {{ label }}
              </SelectItem>
            </SelectContent>
          </Select>
          <Select v-model="opStatusFilter">
            <SelectTrigger class="toolbar-status">
              <SelectValue placeholder="全部状态" />
            </SelectTrigger>
            <SelectContent position="popper">
              <SelectItem value="ALL">全部状态</SelectItem>
              <SelectItem value="SUCCESS">成功</SelectItem>
              <SelectItem value="FAILED">失败</SelectItem>
            </SelectContent>
          </Select>
          <Button @click="handleOpSearch">查询</Button>
        </div>

        <HifyTable ref="opTableRef" :columns="opColumns" :api="fetchOperationPage">
          <template #opTime="{ row }">
            <span class="mono">{{ formatTime(row.createTime) }}</span>
          </template>
          <template #operator="{ row }">
            {{ row.username ?? (row.userId ? `id=${row.userId}` : '—') }}
          </template>
          <template #module="{ row }">
            {{ moduleLabel(row.module) }}
          </template>
          <template #request="{ row }">
            <code class="req-line">{{ row.method }} {{ row.path }}</code>
          </template>
          <template #params="{ row }">
            <TextOverflow v-if="row.params" :text="row.params" />
            <span v-else>—</span>
          </template>
          <template #opResult="{ row }">
            <TextOverflow v-if="row.result" :text="row.result" />
            <span v-else>—</span>
          </template>
          <template #opStatus="{ row }">
            <span class="status" :class="{ failed: row.status !== 'SUCCESS' }">
              <span class="dot"></span>
              {{ STATUS_LABEL[row.status] ?? row.status }}
            </span>
          </template>
          <template #latency="{ row }">
            <span class="mono">
              {{ row.latencyMs === null ? '—' : `${row.latencyMs}ms` }}
            </span>
          </template>
        </HifyTable>
      </TabsContent>

      <!-- ================= 登录日志 ================= -->
      <TabsContent value="login">
        <div class="toolbar">
          <Input v-model="loginStartDate" type="date" class="range-input" />
          <span class="range-sep">至</span>
          <Input v-model="loginEndDate" type="date" class="range-input" />
          <Input
            v-model="loginUsername"
            placeholder="用户名（模糊）"
            class="toolbar-username"
            @keyup.enter="handleLoginSearch"
          />
          <Select v-model="loginStatusFilter">
            <SelectTrigger class="toolbar-status">
              <SelectValue placeholder="全部状态" />
            </SelectTrigger>
            <SelectContent position="popper">
              <SelectItem value="ALL">全部状态</SelectItem>
              <SelectItem value="SUCCESS">成功</SelectItem>
              <SelectItem value="FAILED">失败</SelectItem>
            </SelectContent>
          </Select>
          <Button @click="handleLoginSearch">查询</Button>
        </div>

        <HifyTable ref="loginTableRef" :columns="loginColumns" :api="fetchLoginPage">
          <template #loginTime="{ row }">
            <span class="mono">{{ formatTime(row.createTime) }}</span>
          </template>
          <template #loginStatus="{ row }">
            <span class="status" :class="{ failed: row.status !== 'SUCCESS' }">
              <span class="dot"></span>
              {{ STATUS_LABEL[row.status] ?? row.status }}
            </span>
          </template>
          <template #loginType="{ row }">
            {{ row.loginType === 'PASSWORD' ? '密码' : row.loginType }}
          </template>
          <template #loginMessage="{ row }">
            <TextOverflow v-if="row.message" :text="row.message" />
            <span v-else>—</span>
          </template>
          <template #ua="{ row }">
            <TextOverflow v-if="row.userAgent" :text="row.userAgent" />
            <span v-else>—</span>
          </template>
        </HifyTable>
      </TabsContent>
    </Tabs>
  </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import TextOverflow from '@/components/TextOverflow.vue'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { getUserPage, type User } from '@/api/system/user'
import {
  MODULE_LABEL,
  STATUS_LABEL,
  getLoginLogPage,
  getOperationLogPage,
  type LoginLogQuery,
  type OperationLogQuery,
} from '@/api/audit'
import type { PageQuery, PageResult } from '@/types'

/**
 * 审计日志页：操作日志 / 登录日志双页签。
 *
 * <p>两个接口都强制时间范围（后端 8003），所以两个 HifyTable 的包层函数都注入
 * 默认近 7 天区间——与成本页同构（HifyTable 挂载即拉数，只传 {page,pageSize}）。</p>
 */

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

// ---------------- 通用 ----------------

const activeTab = ref<'operation' | 'login'>('operation')

function formatTime(value?: string): string {
  if (!value) return '—'
  return value.slice(0, 16).replace('T', ' ').slice(5)
}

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

/** 用户选项（操作日志筛选用；>100 人会被截断，内部工具可接受） */
const userOptions = ref<User[]>([])

function userLabel(user: User): string {
  return user.nickname ? `${user.nickname}（${user.username}）` : user.username
}

function moduleLabel(module: string | null): string {
  return (module && MODULE_LABEL[module]) || module || '—'
}

onMounted(async () => {
  try {
    const page = await getUserPage({ page: 1, pageSize: 100 })
    userOptions.value = page.list
  } catch {
    // 失败提示已由拦截器处理；筛选下拉留空不阻塞页面
  }
})

// ---------------- 操作日志 ----------------

const opTableRef = ref<HifyTableExpose>()

const initialOpRange = defaultRange()
const appliedOpRange = ref<[string, string]>([...initialOpRange])
const opStartDate = ref(initialOpRange[0])
const opEndDate = ref(initialOpRange[1])
const opUserFilter = ref('ALL')
const opModuleFilter = ref('ALL')
const opStatusFilter = ref('ALL')

const opColumns = [
  { label: '时间', prop: 'createTime', slot: 'opTime', width: 112 },
  { label: '操作人', prop: 'operator', slot: 'operator', width: 92 },
  { label: '模块', prop: 'module', slot: 'module', width: 68 },
  { label: '动作', prop: 'action', width: 110 },
  { label: '请求', prop: 'request', slot: 'request', width: 190 },
  { label: '参数（脱敏）', prop: 'params', slot: 'params', width: 150 },
  { label: '结果', prop: 'opResult', slot: 'opResult', width: 130 },
  { label: '状态', prop: 'opStatus', slot: 'opStatus', width: 72 },
  { label: 'IP', prop: 'ip', width: 104 },
  { label: '耗时', prop: 'latency', slot: 'latency', width: 72 },
]

function fetchOperationPage(params: PageQuery): Promise<PageResult<any>> {
  const [startDate, endDate] = appliedOpRange.value
  return getOperationLogPage(toOperationQuery(params, startDate, endDate))
}

function toOperationQuery(
  params: PageQuery,
  startDate: string,
  endDate: string,
): OperationLogQuery {
  return {
    page: params.page,
    pageSize: params.pageSize,
    startDate,
    endDate,
    userId: opUserFilter.value === 'ALL' ? undefined : opUserFilter.value,
    module: opModuleFilter.value === 'ALL' ? undefined : opModuleFilter.value,
    status: opStatusFilter.value === 'ALL' ? undefined : opStatusFilter.value,
  }
}

function handleOpSearch() {
  const [start, end] = opStartDate.value && opEndDate.value
    ? [opStartDate.value, opEndDate.value]
    : defaultRange()
  opStartDate.value = start
  opEndDate.value = end
  appliedOpRange.value = [start, end]
  opTableRef.value?.search()
}

// ---------------- 登录日志 ----------------

const loginTableRef = ref<HifyTableExpose>()

const initialLoginRange = defaultRange()
const appliedLoginRange = ref<[string, string]>([...initialLoginRange])
const loginStartDate = ref(initialLoginRange[0])
const loginEndDate = ref(initialLoginRange[1])
const loginUsername = ref('')
const loginStatusFilter = ref('ALL')

const loginColumns = [
  { label: '时间', prop: 'createTime', slot: 'loginTime', width: 120 },
  { label: '用户名', prop: 'username', width: 130 },
  { label: '方式', prop: 'loginType', slot: 'loginType', width: 80 },
  { label: '状态', prop: 'loginStatus', slot: 'loginStatus', width: 80 },
  { label: 'IP', prop: 'ip', width: 120 },
  { label: '结果消息', prop: 'loginMessage', slot: 'loginMessage', minWidth: 180 },
  { label: 'User-Agent', prop: 'ua', slot: 'ua', minWidth: 180 },
]

function fetchLoginPage(params: PageQuery): Promise<PageResult<any>> {
  const [startDate, endDate] = appliedLoginRange.value
  return getLoginLogPage(toLoginQuery(params, startDate, endDate))
}

function toLoginQuery(params: PageQuery, startDate: string, endDate: string): LoginLogQuery {
  return {
    page: params.page,
    pageSize: params.pageSize,
    startDate,
    endDate,
    username: loginUsername.value || undefined,
    status: loginStatusFilter.value === 'ALL' ? undefined : loginStatusFilter.value,
  }
}

function handleLoginSearch() {
  const [start, end] = loginStartDate.value && loginEndDate.value
    ? [loginStartDate.value, loginEndDate.value]
    : defaultRange()
  loginStartDate.value = start
  loginEndDate.value = end
  appliedLoginRange.value = [start, end]
  loginTableRef.value?.search()
}
</script>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
}

.tab-strip {
  align-self: stretch;
  justify-content: flex-start;
  height: 44px;
  padding: 0 var(--spacing-card);
  border-bottom: 1px solid var(--color-border);
  gap: var(--space-5);
}

.page-panel {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.page-panel :deep([data-slot='tabs']) {
  flex: 1;
  min-height: 0;
}

.page-panel :deep([data-slot='tabs-content']) {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
}

.page-panel :deep(.hify-table) {
  flex: 1;
}

/* 审计列多且内容长，用固定布局让单元格按配置宽度收敛，超出部分截断 */
.page-panel :deep([data-slot='table']) {
  table-layout: fixed;
}

.page-panel :deep([data-slot='table-cell']) {
  overflow: hidden;
}

.toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-3);
  margin-bottom: var(--spacing-gap);
}

.range-input {
  width: 140px;
}

.range-sep {
  color: var(--color-text-3);
  font-size: 13px;
}

.toolbar-select {
  width: 160px;
}

.toolbar-status {
  width: 110px;
}

.toolbar-username {
  width: 180px;
}

.req-line {
  display: block;
  overflow: hidden;
  font-family: var(--font-mono, monospace);
  font-size: 11.5px;
  color: var(--color-text-2);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mono {
  font-family: var(--font-mono, monospace);
  font-size: 11.5px;
  color: var(--color-text-2);
}

.status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--color-neutral-700);
}

.status .dot {
  width: 5px;
  height: 5px;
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
