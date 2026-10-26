<template>
  <PageHeader :title="detail?.name || '工作流编排'" :description="pageDescription" hide-back>
    <template #actions>
      <Button variant="outline" @click="goBack">返回列表</Button>
      <Button variant="outline" @click="goHistory">运行历史</Button>
      <Button variant="outline" :disabled="running" @click="openRunDialog">
        <Loader2 v-if="running" class="size-4 animate-spin" />
        运行
      </Button>
      <Button :disabled="saving" @click="handleSave">
        <Loader2 v-if="saving" class="size-4 animate-spin" />
        保存
      </Button>
      <Button v-if="isPublished" variant="outline" @click="handleStatus('DRAFT')">
        转为草稿
      </Button>
      <Button v-else @click="handleStatus('PUBLISHED')">发布</Button>
    </template>
  </PageHeader>

  <div class="card wf-card">
    <div class="wf-toolbar">
      <Input
        v-model="name"
        class="wf-name"
        maxlength="128"
        placeholder="工作流名称"
        @change="validateName"
      />
      <span class="status" :class="{ off: !isPublished }">
        <span class="dot"></span>
        {{ statusLabel }}
      </span>
      <span class="wf-meta">v{{ detail?.version ?? 1 }}</span>
      <span class="wf-meta">节点 {{ nodeCount }} · 连线 {{ edgeCount }}</span>

      <!-- 运行状态：跑起来后常驻，画布节点按事件实时染色 -->
      <template v-if="runInstanceId">
        <span v-if="runStatus" class="status" :class="statusClass(runStatus)">
          <span class="dot"></span>
          {{ INSTANCE_STATUS_LABEL[runStatus] }}
        </span>
        <span v-else class="status running">
          <span class="dot"></span>
          运行中
        </span>
        <Button variant="ghost" size="sm" class="h-auto px-1.5 text-xs" @click="showRunResult">
          查看结果
        </Button>
        <span v-if="runError" class="wf-run-error" :title="runError">{{ runError }}</span>
        <Button
          v-else-if="!runFinished"
          variant="ghost"
          size="sm"
          class="h-auto px-1.5 text-xs text-destructive"
          :disabled="cancelling"
          @click="handleCancelRun"
        >
          {{ cancelling ? '停止中…' : '停止运行' }}
        </Button>
      </template>

      <span class="wf-tip">拖动节点锚点连线；点击节点在右侧编辑配置；选中后按 Delete 删除</span>
      <Button
        variant="ghost"
        size="sm"
        class="h-auto px-1.5 text-xs text-muted-foreground"
        @click="handleFitView"
      >
        居中
      </Button>
    </div>

    <div class="wf-body">
      <!-- 节点调色板：点一下往画布中心加一个节点 -->
      <aside class="wf-palette">
        <div class="palette-title">节点</div>
        <button
          v-for="type in NODE_TYPE_ORDER"
          :key="type"
          class="palette-item"
          :title="NODE_TYPE_META[type].description"
          @click="addNode(type)"
        >
          <span class="palette-dot" :style="{ background: NODE_TYPE_META[type].color }" />
          <span class="palette-label">{{ NODE_TYPE_META[type].label }}</span>
        </button>
      </aside>

      <div class="wf-canvas-wrap">
        <div ref="canvasRef" class="wf-canvas" />
        <div v-if="!loading && nodeCount === 0" class="canvas-empty">
          画布是空的：从左侧点一个「开始」节点试试
        </div>
      </div>

      <aside class="wf-config">
        <NodeConfigPanel
          :node="selectedNode"
          :model-options="modelOptions"
          :kb-options="kbOptions"
          :mcp-servers="mcpOptions"
          :upstream-nodes="upstreamNodes"
          @update="applyPatch"
          @remove="removeSelectedNode"
        />
      </aside>
    </div>
  </div>

  <!-- 运行结果：本次输入/输出 + 各节点执行记录。跑完自动打开，之后可从工具栏「查看结果」重开 -->
  <Sheet v-model:open="runDrawerVisible">
    <SheetContent
      side="right"
      class="flex flex-col gap-0 p-0 data-[side=right]:w-[min(760px,100vw)] data-[side=right]:sm:max-w-[760px]"
    >
      <SheetHeader class="shrink-0 border-b px-6 py-4">
        <SheetTitle>运行结果</SheetTitle>
        <SheetDescription class="sr-only">运行结果</SheetDescription>
      </SheetHeader>
      <div class="run-panel-body">
        <RunDetailPanel ref="runPanelRef" :instance-id="runInstanceId" />
      </div>
    </SheetContent>
  </Sheet>

  <!-- 运行入参：自由 JSON，会被 start 节点原样输出，下游用 {{inputs.xxx}} 取 -->
  <Dialog v-model:open="runDialogVisible">
    <DialogContent class="max-w-[calc(100vw-2rem)] sm:max-w-[560px]">
      <DialogHeader>
        <DialogTitle>运行工作流</DialogTitle>
        <DialogDescription class="sr-only">运行工作流</DialogDescription>
      </DialogHeader>

      <div class="run-field">
        <label class="run-field-label">运行入参（JSON）</label>
        <Textarea
          v-model="runInputsText"
          class="min-h-[180px] font-mono text-xs"
          spellcheck="false"
          placeholder='{"question": "你的问题"}'
        />
      </div>
      <!-- v-pre：{{ }} 是给后端的变量语法，别让 Vue 当成插值去求值 -->
      <div v-pre class="run-hint">
        入参会被 start 节点原样输出，下游节点用 <code>{{inputs.question}}</code> 取用。
        留空等同于 <code>{}</code>。
      </div>
      <div v-if="isDirty" class="run-warn">
        画布有未保存的改动，直接运行跑的是<b>已保存的版本</b>。
      </div>

      <DialogFooter class="shrink-0">
        <Button variant="outline" @click="runDialogVisible = false">取消</Button>
        <Button v-if="isDirty" variant="outline" @click="startRun(false)">运行已保存版本</Button>
        <Button @click="startRun(isDirty)">
          {{ isDirty ? '保存并运行' : '开始运行' }}
        </Button>
      </DialogFooter>
    </DialogContent>
  </Dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import LogicFlow, { RectNode, RectNodeModel } from '@logicflow/core'
import '@logicflow/core/lib/style/index.css'
import { Loader2 } from '@lucide/vue'
import PageHeader from '@/components/PageHeader.vue'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import { Textarea } from '@/components/ui/textarea'
import NodeConfigPanel from './components/NodeConfigPanel.vue'
import RunDetailPanel from './components/RunDetailPanel.vue'
import { useConfirm } from '@/composables/useConfirm'
import { notifyError, notifySuccess, notifyWarning } from '@/utils/notify'
import { getSse, SseRequestError } from '@/utils/sse'
import { getChatModelOptions, type ChatModelOption } from '@/api/system/app'
import { getKnowledgeBasePage, type KnowledgeBase } from '@/api/knowledge'
import { getMcpServerOptions, type McpServerOption } from '@/api/mcp'
import {
  DEFINITION_STATUS_LABEL,
  INSTANCE_STATUS_LABEL,
  cancelWorkflowInstance,
  getWorkflowDefinitionDetail,
  runWorkflow,
  updateWorkflowDefinition,
  workflowEventsUrl,
  type WorkflowDefinitionDetail,
  type WorkflowDefinitionStatus,
  type WorkflowGraph,
  type WorkflowGraphEdge,
  type WorkflowGraphNode,
  type WorkflowInstanceEvent,
  type WorkflowInstanceStatus,
  type WorkflowNodeConfig,
  type WorkflowNodeEvent,
  type WorkflowNodeExecStatus,
  type WorkflowNodeProperties,
  type WorkflowNodeText,
  type WorkflowNodeType,
  type WorkflowSnapshot,
} from '@/api/workflow'
import {
  NODE_TYPE_META,
  NODE_TYPE_ORDER,
  createNodeId,
  defaultNodeText,
  nodeTextOf,
} from './nodeMeta'

/**
 * 工作流编排页：LogicFlow 画布 + 左侧节点调色板 + 右侧节点配置面板。
 *
 * <p>画布数据即后端 graph_json（LogicFlow 原生形状），节点自定义数据放 properties.config，
 * 保存时经 normalizeBranchEdges 规整分支连线后整体 PUT 回后端。</p>
 */

const route = useRoute()
const router = useRouter()
const definitionId = String(route.params.id ?? '')

const detail = ref<WorkflowDefinitionDetail | null>(null)
const name = ref('')
const loading = ref(true)
const saving = ref(false)

const isPublished = computed(() => detail.value?.status === 'PUBLISHED')
const statusLabel = computed(() =>
  detail.value ? DEFINITION_STATUS_LABEL[detail.value.status] : '草稿',
)

/** 状态点配色：跑动琥珀、成功薄荷、失败玫红、取消灰 */
function statusClass(status: WorkflowInstanceStatus): string {
  const map: Record<WorkflowInstanceStatus, string> = {
    RUNNING: 'running',
    SUCCESS: '',
    FAILED: 'failed',
    CANCELLED: 'off',
  }
  return map[status] ?? ''
}
const pageDescription = computed(() =>
  detail.value
    ? `归属应用 id ${detail.value.appId} · 画布修订号 v${detail.value.version}`
    : '用画布编排 LLM、知识检索、条件分支等节点。',
)

// ---------------- 画布尺寸与节点外观 ----------------

const NODE_WIDTH = 168
const NODE_HEIGHT = 48

const canvasRef = ref<HTMLDivElement>()
const lf = shallowRef<LogicFlow>()

const nodeCount = ref(0)
const edgeCount = ref(0)

/** 画布是否有未保存改动（保存 / 运行前提示用） */
const isDirty = ref(false)

/** 节点配置存在 properties.config（LogicFlow 把自定义数据统一放 properties） */
function readConfig(properties: unknown): WorkflowNodeConfig {
  return (properties as WorkflowNodeProperties | undefined)?.config ?? {}
}

/** 自定义节点基类：统一尺寸圆角；尺寸可被 properties 覆盖，以保留用户手动 resize 的结果 */
class WorkflowNodeModel extends RectNodeModel {
  setAttributes() {
    super.setAttributes()
    if (this.properties.width === undefined || this.properties.width === null) {
      this.width = NODE_WIDTH
    }
    if (this.properties.height === undefined || this.properties.height === null) {
      this.height = NODE_HEIGHT
    }
    this.radius = 8
  }
}

/** 运行态配色：跑起来后覆盖类型色，一眼看出哪些节点过了、哪些被跳过 */
const RUN_STATUS_STYLE: Record<string, { stroke: string; fill: string }> = {
  RUNNING: { stroke: '#d97706', fill: '#fdf3e3' },
  SUCCESS: { stroke: '#0fa085', fill: '#effcf8' },
  FAILED: { stroke: '#e11d48', fill: '#ffe4e6' },
  SKIPPED: { stroke: '#a8a49c', fill: '#f7f6f3' },
  CANCELLED: { stroke: '#a8a49c', fill: '#f7f6f3' },
}

/**
 * 按类型上色：白底 + 类型色描边。
 *
 * <p>运行状态存在 {@code properties.runStatus}，由 SSE 事件写入；有值时改用运行态配色。
 * 状态放在 properties 里而不是外部 Map，是为了让 LogicFlow 在属性变更时自己重绘节点。</p>
 */
function createNodeModelClass(color: string) {
  return class extends WorkflowNodeModel {
    getNodeStyle() {
      const base = { ...super.getNodeStyle() }
      const run = RUN_STATUS_STYLE[String(this.properties.runStatus ?? '')]
      return run
        ? { ...base, stroke: run.stroke, strokeWidth: 2, fill: run.fill }
        : { ...base, stroke: color, strokeWidth: 2, fill: '#ffffff' }
    }
  }
}

/**
 * 条件分支节点：出锚点按分支数动态生成，id 为 `${nodeId}-out-${分支序号}`。
 *
 * <p>引擎靠 sourceAnchorId 判断走哪条分支，所以分支数变化时锚点必须跟着变；
 * 锚点 getter 在渲染时读 properties，改配置会触发重算。</p>
 */
class BranchNodeModel extends createNodeModelClass(NODE_TYPE_META.branch.color) {
  getDefaultAnchor() {
    const { id, x, y, width, height } = this
    const count = Math.max(readConfig(this.properties).cases?.length ?? 0, 1)
    const anchors = [{ id: `${id}-in`, x: x - width / 2, y }]
    for (let index = 0; index < count; index += 1) {
      // 多条分支在右侧竖直均分，只有一条时居中
      const ratio = count === 1 ? 0 : index / (count - 1) - 0.5
      anchors.push({
        id: `${id}-out-${index}`,
        x: x + width / 2,
        y: y + ratio * height * 0.6,
      })
    }
    return anchors
  }
}

// ---------------- 画布初始化 ----------------

function initCanvas() {
  if (!canvasRef.value) return
  const graph = new LogicFlow({
    container: canvasRef.value,
    grid: { size: 20, visible: true },
    edgeType: 'polyline',
    keyboard: { enabled: true },
    history: true,
    snapline: true,
    textEdit: false,
  })

  for (const type of NODE_TYPE_ORDER) {
    graph.register({
      type,
      view: RectNode,
      model: type === 'branch' ? BranchNodeModel : createNodeModelClass(NODE_TYPE_META[type].color),
    })
  }

  graph.on('node:click', ({ data }) => {
    const node = toNodeInfo(data)
    selectedNode.value = node
    graph.selectElementById(node.id)
  })

  graph.on('blank:click', () => {
    selectedNode.value = null
  })

  // 增删节点/连线后同步计数，并在选中节点被删掉时收起配置面板
  for (const event of ['node:add', 'node:delete', 'edge:add', 'edge:delete']) {
    graph.on(event, () => {
      isDirty.value = true
      refreshStats()
      if (selectedNode.value && !graph.getNodeModelById(selectedNode.value.id)) {
        selectedNode.value = null
      }
    })
  }

  // 拖动 / 撤销重做 / 改配置也算改动。用显式事件而不是「比对画布快照」：
  // 画布不是响应式的，computed 比对只会在首次求值后就被缓存住，再也刷不新。
  graph.on('node:dragstop', () => {
    isDirty.value = true
  })
  graph.on('history:change', () => {
    isDirty.value = true
  })

  // 分支节点的出边必须挂在 out-N 锚点上，否则引擎判断不出走哪条分支
  graph.on('edge:add', ({ data }) => fixBranchEdge(graph, data))

  lf.value = graph
}

function handleResize() {
  lf.value?.resize()
}

// ---------------- 加载与渲染 ----------------

async function loadDefinition() {
  loading.value = true
  try {
    const data = await getWorkflowDefinitionDetail(definitionId)
    detail.value = data
    name.value = data.name
    // 等 DOM 就绪后画布容器才有尺寸
    await nextTick()
    renderGraph(data.graphJson)
    lf.value?.fitView()
    // 渲染本身会触发 history:change，所以标记「干净」必须放在渲染之后
    isDirty.value = false
  } finally {
    loading.value = false
  }
}

function renderGraph(graphJson: WorkflowGraph | null | undefined) {
  const graph = lf.value
  if (!graph) return
  const source: WorkflowGraph = {
    nodes: graphJson?.nodes ?? [],
    edges: graphJson?.edges ?? [],
  }
  normalizeBranchEdges(source)
  graph.render(source)
  refreshStats()
}

function refreshStats() {
  nodeCount.value = lf.value?.graphModel.nodes.length ?? 0
  edgeCount.value = lf.value?.graphModel.edges.length ?? 0
}

// ---------------- 分支连线规整 ----------------

/**
 * 把分支节点的出边规整到 `${nodeId}-out-${序号}` 锚点，并让连线文字显示分支名。
 *
 * <p>锚点只认分支序号，所以「从分支节点其它锚点连出来」「删掉某条分支后锚点悬空」
 * 这两种情况都要在保存前修正，否则存进后端的 sourceAnchorId 是无意义的。</p>
 */
function normalizeBranchEdges(graph: WorkflowGraph) {
  const branchCases = new Map<string, string[]>()
  for (const node of graph.nodes) {
    if (node.type === 'branch') {
      const cases = node.properties?.config?.cases ?? []
      branchCases.set(
        node.id,
        cases.length ? cases.map((item) => item.label || '分支') : ['默认'],
      )
    }
  }

  const usedAnchors = new Map<string, Set<string>>()
  for (const edge of graph.edges) {
    const labels = branchCases.get(edge.sourceNodeId)
    if (!labels) continue

    const prefix = `${edge.sourceNodeId}-out-`
    const used = usedAnchors.get(edge.sourceNodeId) ?? new Set<string>()
    let anchorId = edge.sourceAnchorId
    if (!anchorId || !anchorId.startsWith(prefix) || used.has(anchorId)) {
      anchorId = undefined
      for (let index = 0; index < labels.length; index += 1) {
        const candidate = `${prefix}${index}`
        if (!used.has(candidate)) {
          anchorId = candidate
          break
        }
      }
    }
    if (!anchorId) continue

    used.add(anchorId)
    usedAnchors.set(edge.sourceNodeId, used)
    edge.sourceAnchorId = anchorId
    edge.text = labels[Number(anchorId.slice(prefix.length))] ?? ''
  }
}

/** 用户从分支节点的非出锚点连线时，删掉重建到第一条空闲分支上（LogicFlow 没有改锚点的公开方法） */
let fixingBranchEdge = false

function fixBranchEdge(graph: LogicFlow, raw: unknown) {
  if (fixingBranchEdge) return
  const edge = raw as WorkflowGraphEdge
  const source = graph.getNodeModelById(edge.sourceNodeId)
  if (!source || (source.type as string) !== 'branch') return

  const labels = (readConfig(source.properties).cases ?? []).map((item) => item.label || '分支')
  const count = Math.max(labels.length, 1)
  const prefix = `${source.id}-out-`
  const used = new Set(
    graph.graphModel.edges
      .filter((item) => item.sourceNodeId === source.id && item.id !== edge.id)
      .map((item) => item.sourceAnchorId),
  )

  let anchorId = edge.sourceAnchorId
  if (!anchorId || !anchorId.startsWith(prefix) || used.has(anchorId)) {
    anchorId = undefined
    for (let index = 0; index < count; index += 1) {
      const candidate = `${prefix}${index}`
      if (!used.has(candidate)) {
        anchorId = candidate
        break
      }
    }
  }
  if (!anchorId || anchorId === edge.sourceAnchorId) return

  fixingBranchEdge = true
  graph.deleteEdge(edge.id)
  graph.addEdge({
    ...edge,
    sourceAnchorId: anchorId,
    text: labels[Number(anchorId.slice(prefix.length))] ?? '',
  })
  fixingBranchEdge = false
}

// ---------------- 增删节点 / 配置面板 ----------------

const selectedNode = ref<WorkflowGraphNode | null>(null)

/**
 * 选中节点的<b>祖先节点</b>（沿入边反向 BFS），给配置面板的变量选择器当可选来源。
 *
 * <p>只给祖先、不给全图节点：运行时变量作用域是「已完成的上游」，引用旁支或下游节点
 * 一定取不到值，列出来等于挖坑。</p>
 *
 * <p>依赖 {@code edgeCount} 触发重算——LogicFlow 的 `graphModel.edges` 是就地增删的普通数组，
 * 没有响应性；连线增删都会走 refreshStats，读一下这个计数就等于订阅了「图结构变了」。
 * 只读 `selectedNode` 的话，先选节点再连线，弹层里会少列新上游。</p>
 */
const upstreamNodes = computed<{ id: string; type: WorkflowNodeType }[]>(() => {
  const graph = lf.value
  const target = selectedNode.value?.id
  if (!graph || !target) return []
  // 读一下，见上方注释：这是刻意的依赖，不是没用到的变量
  void edgeCount.value

  const incoming = new Map<string, string[]>()
  for (const edge of graph.graphModel.edges) {
    const sources = incoming.get(edge.targetNodeId)
    if (sources) sources.push(edge.sourceNodeId)
    else incoming.set(edge.targetNodeId, [edge.sourceNodeId])
  }

  const seen = new Set<string>()
  const queue = [...(incoming.get(target) ?? [])]
  const result: { id: string; type: WorkflowNodeType }[] = []
  while (queue.length) {
    const id = queue.shift()!
    // 自环与重复路径都靠 seen 挡掉；P0 禁环，但画布在保存前允许有环，别让 BFS 转死
    if (id === target || seen.has(id)) continue
    seen.add(id)
    const model = graph.getNodeModelById(id)
    if (model) result.push({ id, type: model.type as WorkflowNodeType })
    queue.push(...(incoming.get(id) ?? []))
  }
  // 按 id 排序：BFS 顺序取决于边的遍历次序，会随编辑抖动，弹层里的位置也跟着跳
  return result.sort((a, b) => a.id.localeCompare(b.id))
})

function toNodeInfo(raw: unknown): WorkflowGraphNode {
  const data = raw as {
    id: string
    type: string
    x: number
    y: number
    text?: WorkflowNodeText
    properties?: unknown
  }
  return {
    id: data.id,
    type: data.type as WorkflowNodeType,
    x: data.x,
    y: data.y,
    text: nodeTextOf(data.text),
    properties: { config: readConfig(data.properties) },
  }
}

/** 新节点落在当前视口中心（画布可能被平移缩放，直接给图坐标会落到屏幕外） */
function nextNodePosition(): { x: number; y: number } {
  const graph = lf.value
  const container = canvasRef.value
  if (!graph || !container) return { x: 300, y: 200 }
  const rect = container.getBoundingClientRect()
  const { canvasOverlayPosition } = graph.getPointByClient(
    rect.left + rect.width / 2,
    rect.top + rect.height / 2,
  )
  // 已有节点时错开一点，避免完全重叠看不出来
  const offset = (graph.graphModel.nodes.length % 4) * 24
  return { x: canvasOverlayPosition.x + offset, y: canvasOverlayPosition.y + offset }
}

function addNode(type: WorkflowNodeType) {
  const graph = lf.value
  if (!graph) return
  const id = createNodeId(type, graph.graphModel.nodes.map((node) => node.id))
  const position = nextNodePosition()
  const model = graph.addNode({
    id,
    type,
    x: position.x,
    y: position.y,
    text: defaultNodeText(type, id),
    properties: { config: NODE_TYPE_META[type].defaultConfig() },
  })
  refreshStats()
  selectedNode.value = toNodeInfo(model.getData())
  graph.selectElementById(id)
}

function removeSelectedNode() {
  const id = selectedNode.value?.id
  if (!id || !lf.value) return
  lf.value.deleteNode(id)
  selectedNode.value = null
}

function applyPatch(patch: { text?: string; config?: WorkflowNodeConfig }) {
  const graph = lf.value
  const id = selectedNode.value?.id
  if (!graph || !id) return
  if (patch.config) {
    graph.setProperties(id, { config: patch.config })
  }
  if (patch.text !== undefined) {
    graph.updateText(id, patch.text)
  }
  // 同步选中节点对象，避免面板下次拿到旧值（面板自身另有草稿，正常编辑不依赖这里）
  const current = selectedNode.value!
  selectedNode.value = {
    ...current,
    text: patch.text ?? current.text,
    properties: patch.config
      ? { ...current.properties, config: patch.config }
      : current.properties,
  }
}

function handleFitView() {
  lf.value?.fitView()
}

// ---------------- 保存 / 状态 ----------------

function validateName(): boolean {
  if (!name.value.trim()) {
    notifyError('工作流名称不能为空')
    name.value = detail.value?.name ?? ''
    return false
  }
  return true
}

async function handleSave(): Promise<boolean> {
  const graph = lf.value
  if (!graph || !validateName()) return false
  saving.value = true
  try {
    const graphJson = graph.getGraphData() as unknown as WorkflowGraph
    normalizeBranchEdges(graphJson)
    const updated = await updateWorkflowDefinition(definitionId, {
      name: name.value,
      graphJson,
    })
    detail.value = updated
    name.value = updated.name
    isDirty.value = false
    notifySuccess(`已保存（v${updated.version}）`)
    return true
  } catch {
    return false // 失败原因已由 request 层提示
  } finally {
    saving.value = false
  }
}

async function handleStatus(status: WorkflowDefinitionStatus) {
  if (!validateName()) return
  const publishing = status === 'PUBLISHED'
  // 刻意不带 graphJson：发布只改状态，画布改动要先点「保存」
  const updated = await updateWorkflowDefinition(definitionId, {
    name: name.value,
    status,
  })
  detail.value = updated
  notifySuccess(publishing ? '已发布' : '已转为草稿')
}

// ---------------- 运行 ----------------

const runDialogVisible = ref(false)
const runInputsText = ref('{\n  "question": ""\n}')
/** 触发请求进行中（只覆盖 POST，不覆盖整个执行过程） */
const running = ref(false)
const runInstanceId = ref('')
const runStatus = ref<WorkflowInstanceStatus | ''>('')
const runError = ref('')
/** 已收到终态事件 */
const runFinished = ref(false)
/** 已发出停止请求、还没等到终态事件：期间不让重复点「停止运行」 */
const cancelling = ref(false)

/** 当前订阅的 AbortController：换一次运行或离开页面时中止上一条流 */
let runAbort: AbortController | null = null

/** 运行结果抽屉。节点输出只在 node_finished 事件里带，实例的输入/输出要另查，
 *  所以终态时重拉一次面板，保证「输入/输出 + 全部节点记录」是完整的 */
const runDrawerVisible = ref(false)
const runPanelRef = ref<InstanceType<typeof RunDetailPanel>>()

/** 终态后打开结果抽屉：这就是「运行完在哪看输出」的答案 */
function showRunResult() {
  runDrawerVisible.value = true
  void nextTick(() => runPanelRef.value?.reload())
}

function openRunDialog() {
  runDialogVisible.value = true
}

/**
 * 触发运行并订阅事件流。
 *
 * @param saveFirst 是否先保存画布再运行。后端跑的是<b>已保存</b>的 graph_json，
 *                  画布有未保存改动时必须让用户明确选，否则「看到的」和「跑的」不是一张图。
 */
async function startRun(saveFirst: boolean) {
  const inputs = parseRunInputs()
  if (inputs === null) return

  if (saveFirst && !(await handleSave())) return

  runDialogVisible.value = false
  resetRunView()
  running.value = true
  try {
    const instanceId = await runWorkflow(definitionId, inputs)
    runInstanceId.value = instanceId
    void subscribeRun(instanceId)
  } catch {
    // 触发失败（画布不合法 / 并发超限）：错误码在 body 里，已由 request 层提示
  } finally {
    running.value = false
  }
}

/** 解析入参文本框；不合法时提示并返回 null（空串等同于空对象） */
function parseRunInputs(): Record<string, unknown> | null {
  const text = runInputsText.value.trim()
  if (!text) return {}
  let parsed: unknown
  try {
    parsed = JSON.parse(text)
  } catch {
    notifyError('运行入参不是合法 JSON，请检查')
    return null
  }
  if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
    notifyError('运行入参必须是 JSON 对象，如 {"question": "..."}')
    return null
  }
  return parsed as Record<string, unknown>
}

async function subscribeRun(instanceId: string) {
  runAbort?.abort()
  const controller = new AbortController()
  runAbort = controller

  try {
    await getSse(
      workflowEventsUrl(instanceId),
      {
        // 订阅瞬间的全量状态：中途点进来 / 重连都能立刻把画布染对
        onSnapshot: (data) => {
          const snapshot = data as unknown as WorkflowSnapshot
          runStatus.value = snapshot.status
          runError.value = snapshot.errorMsg ?? ''
          runFinished.value = snapshot.status !== 'RUNNING'
          for (const node of snapshot.nodes ?? []) {
            paintNode(node.nodeId, node.status)
          }
          // 订阅时就已经跑完了（运行很快，POST 返回后到订阅之间就结束了）：
          // 收不到 instance_finished 了，这里补上结果
          if (runFinished.value) showRunResult()
        },
        onNodeStarted: (data) => {
          const event = data as unknown as WorkflowNodeEvent
          paintNode(event.nodeId, event.status)
        },
        onNodeFinished: (data) => {
          const event = data as unknown as WorkflowNodeEvent
          paintNode(event.nodeId, event.status)
          if (event.status === 'FAILED' && event.errorMsg) {
            runError.value = event.errorMsg
          }
        },
        onInstanceFinished: (data) => {
          const event = data as unknown as WorkflowInstanceEvent
          runStatus.value = event.status
          runError.value = event.errorMsg ?? ''
          runFinished.value = true
          cancelling.value = false
          if (event.status === 'SUCCESS') {
            notifySuccess('运行成功')
          } else if (event.status === 'CANCELLED') {
            // 取消是用户自己要的，不该报错。errorMsg 里可能带着并发失败原因
            //（后端「取消优先于失败」时会把中止原因附在后面），仍展示在工具栏上
            notifyWarning('已取消运行')
          } else {
            notifyError(event.errorMsg || '运行失败')
          }
          showRunResult()
        },
      },
      controller.signal,
    )
  } catch (e) {
    if (!controller.signal.aborted) {
      runError.value = e instanceof SseRequestError ? e.message : '事件流中断'
      notifyError(runError.value)
    }
  } finally {
    if (runAbort === controller) {
      runAbort = null
      runFinished.value = true
      // 流断了就没什么可停的了，别让按钮一直停在「停止中…」
      cancelling.value = false
    }
  }
}

/**
 * 停止运行：确认后调后端取消接口。
 *
 * <p>返回只代表「停止请求已受理」：后端<b>不打断在途节点</b>（阻塞中的 LLM 调用没法安全中断），
 * 它们跑完后实例才置 CANCELLED 并推 {@code instance_finished}。所以这里不立刻改状态，
 * 只把按钮置为「停止中」，终态仍由事件流驱动。</p>
 *
 * <p>幂等：重复调用后端也返回成功（已终态时直接忽略）。</p>
 */
async function handleCancelRun() {
  const instanceId = runInstanceId.value
  if (!instanceId || cancelling.value) return

  const confirmed = await useConfirm(() => cancelWorkflowInstance(instanceId), {
    title: '停止运行',
    message: '确认停止本次运行？在途节点会跑完，之后不再启动新节点。',
    confirmButtonText: '停止运行',
    type: 'warning',
    successText: '已发送停止请求',
  })()
  if (!confirmed) return

  cancelling.value = true
}

/** 把节点染成某个运行状态（状态写进 properties，LogicFlow 属性变更会自己重绘） */
function paintNode(nodeId: string, status: WorkflowNodeExecStatus) {
  const graph = lf.value
  const model = graph?.getNodeModelById(nodeId)
  if (!graph || !model) return
  graph.setProperties(nodeId, { ...model.properties, runStatus: status })
}

function clearRunColors() {
  const graph = lf.value
  if (!graph) return
  for (const node of graph.graphModel.nodes) {
    graph.setProperties(node.id, { ...node.properties, runStatus: undefined })
  }
}

/** 开跑前清掉上一次的染色与状态，避免新旧结果混在一起 */
function resetRunView() {
  clearRunColors()
  runDrawerVisible.value = false
  runInstanceId.value = ''
  runStatus.value = ''
  runError.value = ''
  runFinished.value = false
  cancelling.value = false
}

// ---------------- 下拉数据 ----------------

const modelOptions = ref<ChatModelOption[]>([])
const kbOptions = ref<KnowledgeBase[]>([])
const mcpOptions = ref<McpServerOption[]>([])

async function loadOptions() {
  try {
    const models = await getChatModelOptions()
    modelOptions.value = models.list ?? []
  } catch {
    // 下拉数据仅用于配置表单，失败不阻塞画布
  }
  try {
    const bases = await getKnowledgeBasePage({ page: 1, pageSize: 100 })
    kbOptions.value = bases.list ?? []
  } catch {
    // 同上
  }
  try {
    mcpOptions.value = await getMcpServerOptions()
  } catch {
    // 同上
  }
}

// ---------------- 导航 ----------------

function goBack() {
  router.push('/workflow')
}

function goHistory() {
  router.push(`/workflow/${definitionId}/history`)
}

onMounted(async () => {
  await loadOptions()
  initCanvas()
  await loadDefinition()
  window.addEventListener('resize', handleResize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  // 离开页面只断开事件流，不取消后端运行（运行态与页面生命周期无关）
  runAbort?.abort()
  lf.value?.destroy()
})
</script>

<style scoped>
.wf-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-3);
  padding: var(--space-2-5) var(--spacing-card);
  border-bottom: 1px solid var(--color-border);
}

.wf-name {
  width: 240px;
}

.wf-meta {
  font-size: 12px;
  color: var(--color-text-3);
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

.status.off {
  color: var(--color-text-3);
}

.status.off .dot {
  background: var(--color-neutral-400);
}

.wf-tip {
  margin-left: auto;
  font-size: 12px;
  color: var(--color-text-3);
}

.wf-body {
  display: flex;
  gap: var(--space-3);
  height: calc(100vh - 300px);
  min-height: 520px;
  margin-top: var(--space-3);
}

.wf-palette {
  flex: 0 0 132px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: var(--space-2);
  overflow-y: auto;
  border: 1px solid var(--color-border);
  border-radius: 6px;
}

.palette-title {
  padding: 0 4px 4px;
  font-size: 12px;
  color: var(--color-text-3);
}

.palette-item {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 8px;
  font-size: 13px;
  color: var(--color-text-1);
  text-align: left;
  cursor: pointer;
  background: var(--color-surface);
  border: 1px solid var(--color-border);
  border-radius: 6px;
  transition: border-color 0.15s, background-color 0.15s;
}

.palette-item:hover {
  background: var(--color-bg-secondary);
  border-color: var(--color-primary-border);
}

.palette-dot {
  flex: 0 0 auto;
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.palette-label {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.wf-canvas-wrap {
  position: relative;
  flex: 1 1 auto;
  min-width: 0;
  margin: var(--space-3) var(--space-3) var(--space-3) var(--space-3);
  overflow: hidden;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background-color: var(--color-surface);
}

.wf-canvas {
  width: 100%;
  height: 100%;
}

.canvas-empty {
  position: absolute;
  top: 50%;
  left: 50%;
  font-size: 13px;
  color: var(--color-text-4);
  pointer-events: none;
  transform: translate(-50%, -50%);
}

.wf-config {
  flex: 0 0 300px;
  overflow-y: auto;
  margin: var(--space-3) var(--space-3) var(--space-3) 0;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background-color: var(--color-surface);
}

.wf-run-error {
  max-width: 320px;
  overflow: hidden;
  font-size: 12px;
  color: var(--color-danger);
  white-space: nowrap;
  text-overflow: ellipsis;
}

.run-panel-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: var(--space-4) 24px 24px;
}

.run-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.run-field-label {
  font-size: 13px;
  color: var(--color-text-2);
}

.run-hint,
.run-warn {
  font-size: 12px;
  line-height: 1.7;
  color: var(--color-text-3);
}

.run-warn {
  margin-top: var(--space-2);
  color: var(--color-warning);
}

.run-hint code,
.run-warn code {
  padding: 1px 4px;
  font-size: 12px;
  background: var(--color-bg-secondary);
  border-radius: 3px;
}
</style>
