<template>
  <div class="page">
    <PageHeader :title="definition?.name || '运行历史'" :description="pageDescription">
      <template #actions>
        <Button variant="outline" @click="goBack">返回列表</Button>
        <Button @click="goCanvas">回到画布</Button>
      </template>
    </PageHeader>

    <div class="panel page-panel">
    <div class="toolbar">
      <Select v-model="statusFilter">
        <SelectTrigger class="toolbar-status">
          <SelectValue placeholder="全部状态" />
        </SelectTrigger>
        <SelectContent position="popper">
          <SelectItem value="ALL">全部状态</SelectItem>
          <SelectItem
            v-for="(label, value) in INSTANCE_STATUS_LABEL"
            :key="value"
            :value="value"
          >
            {{ label }}
          </SelectItem>
        </SelectContent>
      </Select>
      <span v-if="hasRunning" class="polling-tip">
        <Loader2 class="size-3.5 animate-spin" />
        有运行中的实例，每 3 秒自动刷新
      </span>
      <span class="toolbar-hint">每次运行都会落库，点「运行明细」看本次输入/输出与各节点执行记录</span>
    </div>

      <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
        <template #instanceId="{ row }">
          <Tooltip>
            <TooltipTrigger as-child>
              <span class="mono-text">{{ shortId(row.id) }}</span>
            </TooltipTrigger>
            <TooltipContent>{{ row.id }}</TooltipContent>
          </Tooltip>
        </template>
        <template #status="{ row }">
          <Tooltip v-if="row.status === 'FAILED' && row.errorMsg">
            <TooltipTrigger as-child>
              <span class="status failed">
                <span class="dot"></span>
                失败
              </span>
            </TooltipTrigger>
            <TooltipContent class="max-w-80 break-all">{{ row.errorMsg }}</TooltipContent>
          </Tooltip>
          <span v-else class="status" :class="statusClass(row.status)">
            <span class="dot"></span>
            {{ INSTANCE_STATUS_LABEL[row.status as WorkflowInstanceStatus] || row.status }}
          </span>
        </template>
        <template #startTime="{ row }">
          <span class="mono-text">{{ formatTime(row.startTime) }}</span>
        </template>
        <template #endTime="{ row }">
          <span class="mono-text">{{ formatTime(row.endTime) }}</span>
        </template>
        <template #duration="{ row }">
          <span class="mono-text">{{ formatDuration(row.startTime, row.endTime) }}</span>
        </template>
        <template #actions="{ row }">
          <div class="row-actions">
            <Button variant="ghost" size="sm" class="h-7 px-2" @click="openDetail(row)">
              明细
            </Button>
            <Button
              v-if="row.status === 'RUNNING'"
              variant="ghost"
              size="sm"
              class="h-7 px-2 text-destructive"
              @click="handleCancel(row)"
            >
              停止
            </Button>
          </div>
        </template>
      </HifyTable>
    </div>
  </div>

  <!-- 运行明细：本次运行的输入/输出 + 各节点执行记录（面板自己按 instanceId 拉数据） -->
  <Sheet v-model:open="drawerVisible">
    <SheetContent
      side="right"
      class="flex flex-col gap-0 p-0 data-[side=right]:w-[min(760px,100vw)] data-[side=right]:sm:max-w-[760px]"
    >
      <SheetHeader class="shrink-0 border-b px-6 py-4">
        <SheetTitle>运行明细</SheetTitle>
        <SheetDescription class="sr-only">运行明细</SheetDescription>
      </SheetHeader>
      <div class="run-panel-body">
        <RunDetailPanel :instance-id="currentInstanceId" />
      </div>
    </SheetContent>
  </Sheet>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Loader2 } from '@lucide/vue'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import { Button } from '@/components/ui/button'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import RunDetailPanel from './components/RunDetailPanel.vue'
import { useConfirm } from '@/composables/useConfirm'
import { formatDuration } from '@/utils/format'
import {
  INSTANCE_STATUS_LABEL,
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
  { label: '实例', prop: 'id', slot: 'instanceId', minWidth: 160 },
  { label: '状态', prop: 'status', slot: 'status', width: 96 },
  { label: '开始时间', prop: 'startTime', slot: 'startTime', width: 130 },
  { label: '结束时间', prop: 'endTime', slot: 'endTime', width: 130 },
  { label: '耗时', prop: 'duration', slot: 'duration', width: 100 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 132 },
]

// ---------------- 列表 ----------------

const statusFilter = ref<WorkflowInstanceStatus | 'ALL'>('ALL')

/** 是否有运行中的实例：由列表响应推导，用于启停轮询 */
const hasRunning = ref(false)

async function fetchPage(params: PageQuery): Promise<PageResult<WorkflowInstance>> {
  const query: WorkflowInstanceQuery = {
    ...params,
    definitionId,
    status: statusFilter.value === 'ALL' ? undefined : statusFilter.value,
  }
  const result = await getWorkflowInstancePage(query)
  hasRunning.value = (result.list ?? []).some((item) => item.status === 'RUNNING')
  return result
}

function handleSearch() {
  tableRef.value?.search()
}

watch(statusFilter, handleSearch)

/** 状态只影响点的颜色，文字保持中性 */
function statusClass(status: WorkflowInstanceStatus): Record<string, boolean> {
  return {
    running: status === 'RUNNING',
    failed: status === 'FAILED',
    idle: status === 'CANCELLED',
  }
}

function formatTime(value?: string | null): string {
  if (!value) return '—'
  return value.slice(0, 16).replace('T', ' ').slice(5)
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
.page {
  display: flex;
  flex-direction: column;
  min-height: calc(100vh - var(--topbar-height) - var(--spacing-page) * 2);
}

.page-panel {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.page-panel :deep(.hify-table) {
  flex: 1;
}

.toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-3);
  padding: var(--space-3) var(--spacing-card);
  border-bottom: 1px solid var(--color-border);
}

.toolbar-status {
  width: 140px;
}

.toolbar-hint {
  margin-left: auto;
  font-size: 12px;
  color: var(--color-text-3);
}

.polling-tip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11.5px;
  color: var(--color-text-2);
}

.row-actions {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  margin-left: calc(-1 * var(--space-2));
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

.status.running .dot {
  background: var(--color-warning);
}

.status.failed .dot {
  background: var(--color-danger);
}

.status.idle {
  color: var(--color-text-3);
}

.status.idle .dot {
  background: var(--color-neutral-400);
}

.mono-text {
  font-family: var(--font-mono, monospace);
  font-size: 11.5px;
  color: var(--color-text-2);
}

.run-panel-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: var(--space-4) 24px 24px;
}

</style>
