<template>
  <div class="run-detail">
    <div v-if="loading" class="panel-loading">
      <Loader2 class="size-5 animate-spin" />
      <span>加载中…</span>
    </div>

    <template v-else>
      <!-- 实例概况 -->
      <div v-if="instance" class="instance-grid">
        <div class="instance-field">
          <div class="field-label">实例 ID</div>
          <div class="field-value mono">{{ instance.id }}</div>
        </div>
        <div class="instance-field">
          <div class="field-label">状态</div>
          <div class="field-value">
            <span class="status" :class="statusClass(instance.status)">
              <span class="dot"></span>
              {{ INSTANCE_STATUS_LABEL[instance.status as WorkflowInstanceStatus] }}
            </span>
          </div>
        </div>
        <div class="instance-field">
          <div class="field-label">开始时间</div>
          <div class="field-value">{{ instance.startTime || '—' }}</div>
        </div>
        <div class="instance-field">
          <div class="field-label">结束时间</div>
          <div class="field-value">{{ instance.endTime || '—' }}</div>
        </div>
        <div class="instance-field">
          <div class="field-label">耗时</div>
          <div class="field-value">{{ formatDuration(instance.startTime, instance.endTime) }}</div>
        </div>
        <div class="instance-field">
          <div class="field-label">触发时间</div>
          <div class="field-value">{{ instance.createTime || '—' }}</div>
        </div>
        <div v-if="instance.errorMsg" class="instance-field span-2">
          <div class="field-label">失败原因</div>
          <div class="field-value error-text">{{ instance.errorMsg }}</div>
        </div>
      </div>

      <div class="detail-section">
        <div class="section-title">本次输入</div>
        <pre v-if="formatJson(instance?.inputJson)" class="json-block">{{
          formatJson(instance?.inputJson)
        }}</pre>
        <HifyEmpty v-else description="无输入数据" />
      </div>

      <div class="detail-section">
        <div class="section-title">本次输出</div>
        <pre v-if="formatJson(instance?.outputJson)" class="json-block">{{
          formatJson(instance?.outputJson)
        }}</pre>
        <HifyEmpty v-else description="无输出数据" />
      </div>

      <div class="detail-section">
        <div class="section-title">节点执行记录</div>
        <div class="node-table-wrap">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>节点</TableHead>
                <TableHead class="w-[130px]">类型</TableHead>
                <TableHead class="w-[90px]">状态</TableHead>
                <TableHead class="w-[100px]">耗时</TableHead>
                <TableHead class="w-[90px]">操作</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableEmpty v-if="nodes.length === 0" :colspan="5">
                <span class="text-sm text-muted-foreground">本次运行还没有节点执行记录</span>
              </TableEmpty>
              <TableRow v-for="row in nodes" :key="row.id">
                <TableCell><span class="mono">{{ row.nodeId }}</span></TableCell>
                <TableCell>{{ nodeTypeLabel(row.nodeType) }}</TableCell>
                <TableCell>
                  <Tooltip v-if="row.status === 'FAILED' && row.errorMsg">
                    <TooltipTrigger as-child>
                      <span class="status failed">
                        <span class="dot"></span>
                        失败
                      </span>
                    </TooltipTrigger>
                    <TooltipContent class="max-w-80 break-all">
                      {{ row.errorMsg }}
                    </TooltipContent>
                  </Tooltip>
                  <span v-else class="status" :class="statusClass(row.status)">
                    <span class="dot"></span>
                    {{ execLabel(row.status) }}
                  </span>
                </TableCell>
                <TableCell>
                  <span class="mono-text">
                    {{ formatDuration(row.startTime, row.endTime) }}
                  </span>
                </TableCell>
                <TableCell>
                  <Button variant="ghost" size="sm" class="h-7 px-2" @click="openNodeDetail(row)">
                    入参/出参
                  </Button>
                </TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </div>
      </div>
    </template>

    <!-- 单节点入参 / 出参：排查「这个节点当时到底收到了什么」 -->
    <Dialog v-model:open="nodeDialogVisible">
      <DialogContent
        class="flex max-h-[calc(100vh-4rem)] max-w-[calc(100vw-2rem)] flex-col overflow-hidden sm:max-w-[640px]"
      >
        <DialogHeader class="shrink-0">
          <DialogTitle>节点 {{ currentNode?.nodeId ?? '' }} 的入参 / 出参</DialogTitle>
          <DialogDescription class="sr-only">节点入参 / 出参</DialogDescription>
        </DialogHeader>

        <div class="min-h-0 flex-1 overflow-y-auto pr-1">
          <div v-if="nodeLoading" class="panel-loading">
            <Loader2 class="size-5 animate-spin" />
            <span>加载中…</span>
          </div>
          <template v-else>
            <div class="detail-section first">
              <div class="section-title">入参</div>
              <pre v-if="formatJson(currentNode?.inputJson)" class="json-block">{{
                formatJson(currentNode?.inputJson)
              }}</pre>
              <HifyEmpty v-else description="无入参数据" />
            </div>
            <div class="detail-section">
              <div class="section-title">出参</div>
              <pre v-if="formatJson(currentNode?.outputJson)" class="json-block">{{
                formatJson(currentNode?.outputJson)
              }}</pre>
              <HifyEmpty v-else description="无出参数据" />
            </div>
          </template>
        </div>
      </DialogContent>
    </Dialog>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { Loader2 } from '@lucide/vue'
import HifyEmpty from '@/components/HifyEmpty.vue'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import {
  Table,
  TableBody,
  TableCell,
  TableEmpty,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { formatDuration, formatJson } from '@/utils/format'
import { getSse } from '@/utils/sse'
import {
  INSTANCE_STATUS_LABEL,
  NODE_EXEC_STATUS_LABEL,
  getInstanceNodes,
  getNodeExecDetail,
  getWorkflowInstanceDetail,
  workflowEventsUrl,
  type WorkflowInstanceDetail,
  type WorkflowInstanceStatus,
  type WorkflowNodeExec,
  type WorkflowNodeExecDetail,
  type WorkflowNodeExecStatus,
  type WorkflowNodeType,
} from '@/api/workflow'
import { NODE_TYPE_META } from '../nodeMeta'

/**
 * 一次运行的明细：实例状态 + 本次输入 / 输出 + 各节点执行记录（可展开单节点入参/出参）。
 *
 * <p>自己按 {@code instanceId} 拉数据，所以画布页的「运行结果」抽屉与运行历史页的「运行明细」抽屉
 * 共用同一份实现，两处不会漂移。</p>
 *
 * <p>节点执行记录单独查（{@code GET /instances/{id}/nodes}，不含大字段），
 * 单节点的入参/出参点开才查（{@code GET /node-execs/{id}}）——列表接口刻意不带大字段。</p>
 *
 * <p>实例还在运行时面板会自己订阅事件流，节点一落库就重拉：否则历史页点开一个 RUNNING 实例，
 * 面板会一直冻在打开那一刻（列表页的 3 秒轮询刷的是列表，管不到抽屉）。</p>
 */
const props = defineProps<{
  /** 运行实例 id；为空时不请求 */
  instanceId: string
}>()

const loading = ref(false)
const instance = ref<WorkflowInstanceDetail | null>(null)
const nodes = ref<WorkflowNodeExec[]>([])

async function load() {
  if (!props.instanceId) {
    instance.value = null
    nodes.value = []
    syncSubscription()
    return
  }
  // 只在「还没有数据」时盖 loading 遮罩：运行中每几百毫秒重拉一次，
  // 每次都盖会让面板一直闪（数据本来就在，重拉是原地替换）
  loading.value = instance.value === null
  try {
    const [detail, nodeList] = await Promise.all([
      getWorkflowInstanceDetail(props.instanceId),
      getInstanceNodes(props.instanceId),
    ])
    instance.value = detail
    nodes.value = nodeList ?? []
  } catch {
    // 失败提示已由 request 拦截器统一处理
  } finally {
    loading.value = false
  }
  syncSubscription()
}

// ---------------- 运行中的实时刷新 ----------------

/** 重拉合并窗口：一次运行会连着推多条事件，逐条重拉会打出成串请求（每条还带两次查询） */
const RELOAD_DEBOUNCE_MS = 300

let reloadTimer: number | null = null
let watchAbort: AbortController | null = null
/** 当前订阅的实例 id，用于判断「已在订同一个」而不重订 */
let watchingId = ''

function clearReloadTimer() {
  if (reloadTimer !== null) {
    window.clearTimeout(reloadTimer)
    reloadTimer = null
  }
}

function scheduleReload() {
  if (reloadTimer !== null) return
  reloadTimer = window.setTimeout(() => {
    reloadTimer = null
    void load()
  }, RELOAD_DEBOUNCE_MS)
}

function stopWatching() {
  watchAbort?.abort()
  watchAbort = null
  watchingId = ''
}

async function startWatching(instanceId: string) {
  stopWatching()
  const controller = new AbortController()
  watchAbort = controller
  watchingId = instanceId
  try {
    await getSse(
      workflowEventsUrl(instanceId),
      {
        // 订阅瞬间的快照：刚 load 完通常与本地一致，只有不一致才重拉（省掉一次重复请求）。
        // 一致也不能漏——「load 完到订阅之间跑完了」正是靠这条兜住。
        onSnapshot: (data) => {
          const status = String((data as { status?: string }).status ?? '')
          if (status && status !== instance.value?.status) scheduleReload()
        },
        onNodeStarted: scheduleReload,
        onNodeFinished: scheduleReload,
        onInstanceFinished: scheduleReload,
      },
      controller.signal,
    )
  } catch {
    // 事件流断了不影响已加载的明细（比如实例不存在）。不弹错：用户重新打开一次即可
  } finally {
    if (watchAbort === controller) {
      watchAbort = null
      watchingId = ''
    }
  }
}

/**
 * 让订阅与实例状态保持一致：运行中才订，终态就断。
 *
 * <p>已在订同一个实例时不重订——重订会 abort 掉当前流再建一条，白白多一次往返。</p>
 */
function syncSubscription() {
  const id = props.instanceId
  if (!id || instance.value?.status !== 'RUNNING') {
    stopWatching()
    return
  }
  if (watchAbort && watchingId === id) return
  void startWatching(id)
}

/** 运行还没结束时要重拉（节点会陆续写入），由父组件在终态事件里调用 */
defineExpose({ reload: load })

watch(
  () => props.instanceId,
  () => {
    // 换实例：断旧流、清待触发的重拉，并先把旧数据显示清掉，
    // 否则新实例的数据回来前会短暂显示上一个实例的明细
    stopWatching()
    clearReloadTimer()
    instance.value = null
    nodes.value = []
    void load()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  stopWatching()
  clearReloadTimer()
})

function nodeTypeLabel(nodeType: string): string {
  const meta = NODE_TYPE_META[nodeType as WorkflowNodeType]
  return meta ? `${meta.label}（${nodeType}）` : nodeType
}

/** 状态点配色：跑动琥珀、成功薄荷、失败玫红、跳过/取消灰 */
function statusClass(status: WorkflowInstanceStatus | WorkflowNodeExecStatus): string {
  if (status === 'RUNNING') return 'running'
  if (status === 'SUCCESS') return ''
  if (status === 'FAILED') return 'failed'
  return 'skipped'
}

function execLabel(status: WorkflowNodeExecStatus): string {
  return NODE_EXEC_STATUS_LABEL[status] ?? String(status)
}

const nodeDialogVisible = ref(false)
const nodeLoading = ref(false)
const currentNode = ref<WorkflowNodeExecDetail | null>(null)

async function openNodeDetail(row: WorkflowNodeExec) {
  nodeDialogVisible.value = true
  nodeLoading.value = true
  try {
    currentNode.value = await getNodeExecDetail(row.id)
  } catch {
    currentNode.value = null
  } finally {
    nodeLoading.value = false
  }
}
</script>

<style scoped>
.panel-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  min-height: 120px;
  color: var(--color-text-3);
  font-size: 13px;
}

.instance-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-3);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: 6px;
}

.instance-field.span-2 {
  grid-column: span 2;
}

.field-label {
  margin-bottom: 2px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.06em;
  color: var(--color-text-3);
}

.field-value {
  font-size: 13px;
  color: var(--color-text-1);
  word-break: break-all;
}

.detail-section {
  margin-top: var(--space-4);
}

.detail-section.first {
  margin-top: 0;
}

.section-title {
  margin-bottom: var(--space-2);
  font-size: 13px;
  font-weight: 600;
  color: var(--color-text-1);
}

.node-table-wrap {
  border: 1px solid var(--color-border);
  border-radius: 6px;
  overflow: hidden;
}

.json-block {
  max-height: 260px;
  padding: var(--space-2);
  margin: 0;
  overflow: auto;
  font-family: var(--font-family-mono, ui-monospace, SFMono-Regular, Menlo, monospace);
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-all;
  background: var(--color-bg-secondary);
  border-radius: 6px;
}

.error-text {
  color: var(--color-danger);
}

.mono {
  font-family: var(--font-family-mono, ui-monospace, SFMono-Regular, Menlo, monospace);
  font-size: 12px;
}

.mono-text {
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

.status.running {
  color: var(--color-text-2);
}

.status.running .dot {
  background: var(--color-warning);
}

.status.failed {
  color: var(--color-text-3);
}

.status.failed .dot {
  background: var(--color-danger);
}

.status.skipped {
  color: var(--color-text-3);
}

.status.skipped .dot {
  background: var(--color-neutral-400);
}
</style>
