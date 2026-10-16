<template>
  <div v-loading="loading" class="run-detail">
    <el-descriptions v-if="instance" :column="2" size="small" border>
      <el-descriptions-item label="实例 ID">
        <span class="mono">{{ instance.id }}</span>
      </el-descriptions-item>
      <el-descriptions-item label="状态">
        <el-tag size="small" :type="INSTANCE_STATUS_TAG[instance.status as WorkflowInstanceStatus]">
          {{ INSTANCE_STATUS_LABEL[instance.status as WorkflowInstanceStatus] }}
        </el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="开始时间">{{ instance.startTime || '—' }}</el-descriptions-item>
      <el-descriptions-item label="结束时间">{{ instance.endTime || '—' }}</el-descriptions-item>
      <el-descriptions-item label="耗时">
        {{ formatDuration(instance.startTime, instance.endTime) }}
      </el-descriptions-item>
      <el-descriptions-item label="触发时间">{{ instance.createTime || '—' }}</el-descriptions-item>
      <el-descriptions-item v-if="instance.errorMsg" label="失败原因" :span="2">
        <span class="error-text">{{ instance.errorMsg }}</span>
      </el-descriptions-item>
    </el-descriptions>

    <div class="detail-section">
      <div class="section-title">本次输入</div>
      <pre v-if="formatJson(instance?.inputJson)" class="json-block">{{
        formatJson(instance?.inputJson)
      }}</pre>
      <el-empty v-else description="无输入数据" :image-size="60" />
    </div>

    <div class="detail-section">
      <div class="section-title">本次输出</div>
      <pre v-if="formatJson(instance?.outputJson)" class="json-block">{{
        formatJson(instance?.outputJson)
      }}</pre>
      <el-empty v-else description="无输出数据" :image-size="60" />
    </div>

    <div class="detail-section">
      <div class="section-title">节点执行记录</div>
      <el-table :data="nodes" size="small" border>
        <el-table-column label="节点" prop="nodeId" min-width="130">
          <template #default="{ row }">
            <span class="mono">{{ row.nodeId }}</span>
          </template>
        </el-table-column>
        <el-table-column label="类型" prop="nodeType" width="130">
          <template #default="{ row }">{{ nodeTypeLabel(row.nodeType) }}</template>
        </el-table-column>
        <el-table-column label="状态" prop="status" width="90">
          <template #default="{ row }">
            <el-tooltip
              v-if="row.status === 'FAILED' && row.errorMsg"
              :content="row.errorMsg"
              placement="top"
              effect="dark"
            >
              <el-tag size="small" type="danger">失败</el-tag>
            </el-tooltip>
            <el-tag v-else size="small" :type="execTag(row.status)">
              {{ execLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="耗时" prop="duration" width="100">
          <template #default="{ row }">
            <span class="text-secondary">{{ formatDuration(row.startTime, row.endTime) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" prop="actions" width="80">
          <template #default="{ row }">
            <el-button link type="primary" @click="openNodeDetail(row)">入参/出参</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="本次运行还没有节点执行记录" :image-size="60" />
        </template>
      </el-table>
    </div>

    <!-- 单节点入参 / 出参：排查「这个节点当时到底收到了什么」 -->
    <el-dialog
      v-model="nodeDialogVisible"
      :title="`节点 ${currentNode?.nodeId ?? ''} 的入参 / 出参`"
      width="640px"
      append-to-body
    >
      <div v-loading="nodeLoading">
        <div class="detail-section">
          <div class="section-title">入参</div>
          <pre v-if="formatJson(currentNode?.inputJson)" class="json-block">{{
            formatJson(currentNode?.inputJson)
          }}</pre>
          <el-empty v-else description="无入参数据" :image-size="60" />
        </div>
        <div class="detail-section">
          <div class="section-title">出参</div>
          <pre v-if="formatJson(currentNode?.outputJson)" class="json-block">{{
            formatJson(currentNode?.outputJson)
          }}</pre>
          <el-empty v-else description="无出参数据" :image-size="60" />
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { formatDuration, formatJson } from '@/utils/format'
import { getSse } from '@/utils/sse'
import {
  INSTANCE_STATUS_LABEL,
  INSTANCE_STATUS_TAG,
  NODE_EXEC_STATUS_LABEL,
  NODE_EXEC_STATUS_TAG,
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

// el-table 插槽里的 row 是 any，直接用它索引 Record 会报 TS7053，包一层收窄类型
function execTag(status: WorkflowNodeExecStatus) {
  return NODE_EXEC_STATUS_TAG[status] ?? 'info'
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
.detail-section {
  margin-top: var(--space-4);
}

.section-title {
  margin-bottom: var(--space-2);
  font-size: 13px;
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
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
  background: var(--el-fill-color-light);
  border-radius: 6px;
}

.error-text {
  color: var(--el-color-danger);
}

.mono {
  font-family: var(--font-family-mono, ui-monospace, SFMono-Regular, Menlo, monospace);
  font-size: 12px;
}

.text-secondary {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
