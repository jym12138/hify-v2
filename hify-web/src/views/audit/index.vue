<template>
  <PageHeader
    title="审计日志"
    description="写操作与登录事件的留痕。参数与结果已按字段黑名单脱敏（密码 / API Key / token 整体替换为 ***）。查询上限 90 天。"
  />

  <div class="card">
    <el-tabs v-model="activeTab">
      <!-- ================= 操作日志 ================= -->
      <el-tab-pane label="操作日志" name="operation">
        <div class="toolbar">
          <el-date-picker
            v-model="opDateRange"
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
            v-model="opUserFilter"
            placeholder="全部用户"
            clearable
            filterable
            class="toolbar-select"
          >
            <el-option
              v-for="user in userOptions"
              :key="user.id"
              :value="user.id"
              :label="userLabel(user)"
            />
          </el-select>
          <el-select
            v-model="opModuleFilter"
            placeholder="全部模块"
            clearable
            class="toolbar-select"
          >
            <el-option
              v-for="(label, key) in MODULE_LABEL"
              :key="key"
              :value="key"
              :label="label"
            />
          </el-select>
          <el-select
            v-model="opStatusFilter"
            placeholder="全部状态"
            clearable
            class="toolbar-status"
          >
            <el-option value="SUCCESS" label="成功" />
            <el-option value="FAILED" label="失败" />
          </el-select>
          <el-button type="primary" @click="handleOpSearch">查询</el-button>
        </div>

        <HifyTable ref="opTableRef" :columns="opColumns" :api="fetchOperationPage">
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
            <el-tag :type="STATUS_TAG[row.status] ?? 'info'" effect="light">
              {{ STATUS_LABEL[row.status] ?? row.status }}
            </el-tag>
          </template>
          <template #latency="{ row }">
            {{ row.latencyMs === null ? '—' : `${row.latencyMs}ms` }}
          </template>
        </HifyTable>
      </el-tab-pane>

      <!-- ================= 登录日志 ================= -->
      <el-tab-pane label="登录日志" name="login">
        <div class="toolbar">
          <el-date-picker
            v-model="loginDateRange"
            type="daterange"
            unlink-panels
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            value-format="YYYY-MM-DD"
            :clearable="false"
            class="toolbar-range"
          />
          <el-input
            v-model="loginUsername"
            placeholder="用户名（模糊）"
            clearable
            class="toolbar-username"
            @keyup.enter="handleLoginSearch"
            @clear="handleLoginSearch"
          />
          <el-select
            v-model="loginStatusFilter"
            placeholder="全部状态"
            clearable
            class="toolbar-status"
          >
            <el-option value="SUCCESS" label="成功" />
            <el-option value="FAILED" label="失败" />
          </el-select>
          <el-button type="primary" @click="handleLoginSearch">查询</el-button>
        </div>

        <HifyTable ref="loginTableRef" :columns="loginColumns" :api="fetchLoginPage">
          <template #loginStatus="{ row }">
            <el-tag :type="STATUS_TAG[row.status] ?? 'info'" effect="light">
              {{ STATUS_LABEL[row.status] ?? row.status }}
            </el-tag>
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
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import TextOverflow from '@/components/TextOverflow.vue'
import { getUserPage, type User } from '@/api/system/user'
import {
  MODULE_LABEL,
  STATUS_LABEL,
  STATUS_TAG,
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
const opDateRange = ref<[string, string] | null>([...initialOpRange])
const appliedOpRange = ref<[string, string]>([...initialOpRange])
const opUserFilter = ref('')
const opModuleFilter = ref('')
const opStatusFilter = ref('')

const opColumns = [
  { label: '时间', prop: 'createTime', width: 165 },
  { label: '操作人', prop: 'operator', slot: 'operator', width: 130 },
  { label: '模块', prop: 'module', slot: 'module', width: 100 },
  { label: '动作', prop: 'action', minWidth: 170 },
  { label: '请求', prop: 'request', slot: 'request', minWidth: 230 },
  { label: '参数（脱敏）', prop: 'params', slot: 'params', minWidth: 160 },
  { label: '结果', prop: 'opResult', slot: 'opResult', minWidth: 130 },
  { label: '状态', prop: 'opStatus', slot: 'opStatus', width: 80 },
  { label: 'IP', prop: 'ip', width: 120 },
  { label: '耗时', prop: 'latency', slot: 'latency', width: 90, align: 'right' },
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
    userId: opUserFilter.value || undefined,
    module: opModuleFilter.value || undefined,
    status: opStatusFilter.value || undefined,
  }
}

function handleOpSearch() {
  const range = opDateRange.value ?? defaultRange()
  opDateRange.value = range
  appliedOpRange.value = range
  opTableRef.value?.search()
}

// ---------------- 登录日志 ----------------

const loginTableRef = ref<HifyTableExpose>()

const initialLoginRange = defaultRange()
const loginDateRange = ref<[string, string] | null>([...initialLoginRange])
const appliedLoginRange = ref<[string, string]>([...initialLoginRange])
const loginUsername = ref('')
const loginStatusFilter = ref('')

const loginColumns = [
  { label: '时间', prop: 'createTime', width: 165 },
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
    status: loginStatusFilter.value || undefined,
  }
}

function handleLoginSearch() {
  const range = loginDateRange.value ?? defaultRange()
  loginDateRange.value = range
  appliedLoginRange.value = range
  loginTableRef.value?.search()
}
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--spacing-gap);
  flex-wrap: wrap;
}

.toolbar-range {
  width: 260px;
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
  font-family: var(--font-mono, monospace);
  font-size: 12px;
  white-space: nowrap;
}
</style>
