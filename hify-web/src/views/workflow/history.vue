<template>
  <PageHeader :title="definition?.name || '运行历史'" :description="pageDescription">
    <template #actions>
      <el-button @click="goBack">返回列表</el-button>
      <el-button type="primary" @click="goCanvas">回到画布</el-button>
    </template>
  </PageHeader>

  <div class="card">
    <div class="toolbar">
      <el-select v-model="statusFilter" placeholder="全部状态" clearable class="toolbar-status">
        <el-option
          v-for="(label, value) in INSTANCE_STATUS_LABEL"
          :key="value"
          :value="value"
          :label="label"
        />
      </el-select>
      <el-button @click="handleSearch">搜索</el-button>
      <span v-if="hasRunning" class="polling-tip">
        <el-icon class="is-loading"><Loading /></el-icon>
        有运行中的实例，每 3 秒自动刷新
      </span>
      <span class="toolbar-hint">每次运行都会落库，点「运行明细」看本次输入/输出与各节点执行记录</span>
    </div>

    <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
      <template #instanceId="{ row }">
        <el-tooltip :content="row.id" placement="top" effect="dark">
          <span class="mono">{{ shortId(row.id) }}</span>
        </el-tooltip>
      </template>
      <template #status="{ row }">
        <el-tooltip
          v-if="row.status === 'FAILED' && row.errorMsg"
          :content="row.errorMsg"
          placement="top"
          effect="dark"
        >
          <el-tag size="small" type="danger">失败</el-tag>
        </el-tooltip>
        <el-tag
          v-else
          size="small"
          :type="INSTANCE_STATUS_TAG[row.status as WorkflowInstanceStatus]"
        >
          {{ INSTANCE_STATUS_LABEL[row.status as WorkflowInstanceStatus] || row.status }}
        </el-tag>
      </template>
      <template #duration="{ row }">
        <span class="text-secondary">{{ formatDuration(row.startTime, row.endTime) }}</span>
      </template>
      <template #actions="{ row }">
        <el-button link type="primary" @click="openDetail(row)">运行明细</el-button>
        <el-button v-if="row.status === 'RUNNING'" link type="danger" @click="handleCancel(row)">
          停止
        </el-button>
      </template>
    </HifyTable>
  </div>

  <!-- 运行明细：本次运行的输入/输出 + 各节点执行记录（面板自己按 instanceId 拉数据） -->
  <el-drawer v-model="drawerVisible" title="运行明细" size="760px">
    <RunDetailPanel :instance-id="currentInstanceId" />
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Loading } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import RunDetailPanel from './components/RunDetailPanel.vue'
import { useConfirm } from '@/composables/useConfirm'
import { formatDuration } from '@/utils/format'
import {
  INSTANCE_STATUS_LABEL,
  INSTANCE_STATUS_TAG,
  cancelWorkflowInstance,
  getWorkflowDefinitionDetail,
  getWorkflowInstancePage,
  type WorkflowDefinitionDetail,
  type WorkflowInstance,
  type WorkflowInstanceQuery,
  type WorkflowInstanceStatus,
} from '@/api/workflow'
import type { PageQuery, PageResult } from '@/types'

/**
 * 运行历史页：某条工作流的运行实例列表 → 点「运行明细」看本次输入输出与各节点执行记录。
 *
 * <p>列表有 RUNNING 实例时每 3 秒自动刷新（引擎在后台跑，页面要自己跟上）。
 * 明细面板 {@link RunDetailPanel} 与画布页的「运行结果」抽屉共用。</p>
 */

const route = useRoute()
const router = useRouter()
const definitionId = String(route.params.id ?? '')

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

const tableRef = ref<HifyTableExpose>()

const definition = ref<WorkflowDefinitionDetail | null>(null)
const pageDescription = computed(() =>
  definition.value
    ? `工作流「${definition.value.name}」的历次运行，含各节点执行明细。`
    : '工作流的历次运行记录。',
)

const columns = [
  { label: '实例', prop: 'id', slot: 'instanceId', minWidth: 180 },
  { label: '状态', prop: 'status', slot: 'status', width: 100 },
  { label: '开始时间', prop: 'startTime', width: 180 },
  { label: '结束时间', prop: 'endTime', width: 180 },
  { label: '耗时', prop: 'duration', slot: 'duration', width: 110 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 150 },
]

// ---------------- 列表 ----------------

const statusFilter = ref<WorkflowInstanceStatus | ''>('')

/** 是否有运行中的实例：由列表响应推导，用于启停轮询 */
const hasRunning = ref(false)

async function fetchPage(params: PageQuery): Promise<PageResult<WorkflowInstance>> {
  const query: WorkflowInstanceQuery = {
    ...params,
    definitionId,
    status: statusFilter.value || undefined,
  }
  const result = await getWorkflowInstancePage(query)
  hasRunning.value = (result.list ?? []).some((item) => item.status === 'RUNNING')
  return result
}

function handleSearch() {
  tableRef.value?.search()
}

/**
 * 实例 id 取尾 12 位。
 *
 * <p>入参可空：表格单元格插槽不保证拿到真实行（见 HifyTable 里那段注释），
 * 对 row 字段做非空假设就会在渲染期抛。</p>
 */
function shortId(id?: string | null): string {
  if (!id) return '—'
  return id.length > 12 ? `…${id.slice(-12)}` : id
}

let pollTimer: number | null = null

function stopPolling() {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
}

watch(hasRunning, (active) => {
  if (active && pollTimer === null) {
    pollTimer = window.setInterval(() => tableRef.value?.refresh(), 3000)
  } else if (!active) {
    stopPolling()
  }
})

onBeforeUnmount(stopPolling)

// ---------------- 运行明细 ----------------

const drawerVisible = ref(false)
/** 抽屉里要看的实例；交给 RunDetailPanel 自己按 id 拉数据 */
const currentInstanceId = ref('')

function openDetail(row: WorkflowInstance) {
  currentInstanceId.value = row.id
  drawerVisible.value = true
}

/**
 * 停止某次运行。
 *
 * <p>接口返回只代表「停止请求已受理」——后端不打断在途节点，要等它们跑完才置 CANCELLED。
 * 所以这里不手动改行状态（那会显示成已停止，其实还在跑），refresh 一次后交给既有的
 * 3 秒轮询把终态刷出来。</p>
 */
async function handleCancel(row: WorkflowInstance) {
  const confirmed = await useConfirm(() => cancelWorkflowInstance(row.id), {
    title: '停止运行',
    message: '确认停止本次运行？在途节点会跑完，之后不再启动新节点。',
    confirmButtonText: '停止运行',
    type: 'warning',
    successText: '已发送停止请求',
  })()
  if (confirmed) tableRef.value?.refresh()
}

// ---------------- 导航 ----------------

function goBack() {
  router.push('/workflow')
}

function goCanvas() {
  router.push(`/workflow/${definitionId}`)
}

onMounted(async () => {
  try {
    definition.value = await getWorkflowDefinitionDetail(definitionId)
  } catch {
    // 标题退回默认文案，不阻塞列表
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

.toolbar-status {
  width: 140px;
}

.toolbar-hint {
  margin-left: auto;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.polling-tip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: var(--el-color-primary);
}

.text-secondary {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.mono {
  font-family: var(--font-family-mono, ui-monospace, SFMono-Regular, Menlo, monospace);
  font-size: 12px;
}
</style>
