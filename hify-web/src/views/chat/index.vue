<template>
  <div class="chat-page">
    <!-- 左侧：应用选择 + 会话列表 -->
    <aside class="chat-sidebar card">
      <div class="sidebar-head">
        <el-select
          v-model="currentAppId"
          placeholder="选择应用"
          class="app-select"
          @change="onAppChange"
        >
          <el-option v-for="a in apps" :key="a.id" :value="a.id" :label="a.name">
            <span>{{ a.name }}</span>
            <el-tag
              v-if="a.appType === 'WORKFLOW'"
              size="small"
              type="warning"
              class="option-tag"
            >工作流</el-tag>
          </el-option>
        </el-select>
        <el-button type="primary" :disabled="!currentAppId" @click="onNewConversation">新会话</el-button>
      </div>
      <div v-if="!apps.length" class="sidebar-empty">
        暂无启用的应用，请先到「应用管理」创建
      </div>
      <div v-else class="conv-list">
        <div
          v-for="c in conversations"
          :key="c.id"
          class="conv-item"
          :class="{ active: c.id === currentConversationId }"
          @click="onSelectConversation(c)"
        >
          <span class="conv-title" :title="c.title">{{ c.title }}</span>
          <el-button
            link
            type="danger"
            class="conv-delete"
            @click.stop="onDeleteConversation(c)"
          >删</el-button>
        </div>
        <div v-if="!conversations.length" class="sidebar-empty">暂无会话，发送消息自动创建</div>
      </div>
    </aside>

    <!-- 右侧：消息区 + 输入区 -->
    <section class="chat-main card">
      <div v-if="!currentAppId" class="main-placeholder">请先选择左侧应用</div>
      <template v-else>
        <div ref="msgScrollRef" class="msg-scroll">
          <div v-for="m in messages" :key="m.id || m.localId" class="msg-row" :class="m.role">
            <div class="msg-bubble">
              <div class="msg-content">
                <span v-if="m.streaming && !m.content" class="connecting-hint">{{ m.hint }}</span>
                <template v-else>
                  <!-- 助手消息渲染 markdown（已消毒）；用户消息保持纯文本 -->
                  <MarkdownContent
                    v-if="m.role === 'assistant'"
                    :content="m.content"
                    :cite-indexes="citeIndexes(m)"
                    @cite="openReference(m, $event)"
                  />
                  <span v-else>{{ m.content }}</span>
                  <span v-if="m.streaming" class="cursor">▍</span>
                </template>
              </div>

              <!-- 工作流型应用：节点进度条（node_started / node_finished 驱动） -->
              <div v-if="m.steps?.length" class="msg-steps">
                <div v-for="step in m.steps" :key="step.nodeId" class="step-item">
                  <span class="step-dot" :class="step.status.toLowerCase()"></span>
                  <span class="step-label">{{ nodeLabel(step.nodeType) }}</span>
                  <code class="step-id">{{ step.nodeId }}</code>
                  <el-tag size="small" :type="NODE_EXEC_STATUS_TAG[step.status as WorkflowNodeExecStatus]">
                    {{ NODE_EXEC_STATUS_LABEL[step.status as WorkflowNodeExecStatus] }}
                  </el-tag>
                  <span v-if="step.errorMsg" class="step-error" :title="step.errorMsg">
                    {{ step.errorMsg }}
                  </span>
                </div>
              </div>

              <!-- RAG 降级提示：绑了知识库但检索失败，本轮回答无知识库依据 -->
              <el-alert
                v-if="m.degraded"
                :title="m.degraded"
                type="warning"
                show-icon
                :closable="false"
                class="rag-degraded"
              />

              <!-- RAG 引用列表（正文角标 [n] 与 refIndex 一一对应） -->
              <div v-if="m.references?.length" class="msg-refs">
                <span class="refs-label">引用</span>
                <button
                  v-for="r in m.references"
                  :key="r.refIndex"
                  type="button"
                  class="ref-chip"
                  :title="refTitle(r)"
                  @click="openReference(m, r.refIndex)"
                >
                  <span class="ref-index">{{ r.refIndex }}</span>
                  <span class="ref-name">{{ r.documentName }}</span>
                  <span v-if="r.titlePath" class="ref-path">{{ r.titlePath }}</span>
                </button>
              </div>

              <!-- token 数走 ToStringSerializer 后是字符串，'0' 在 JS 里是真值，必须数值比较 -->
              <div
                v-if="m.role === 'assistant' && Number(m.promptTokens) > 0"
                class="msg-meta"
              >
                {{ m.promptTokens }} 提示 + {{ m.completionTokens }} 补全 tokens
              </div>

              <!-- 工作流型应用的回答：跳转运行明细（节点入参/出参在那里看） -->
              <div v-if="m.role === 'assistant' && m.wfInstanceId" class="msg-meta">
                <el-button link type="primary" size="small" @click="openRunDetail(m.wfInstanceId!)">
                  运行详情
                </el-button>
              </div>
            </div>
          </div>
          <el-alert
            v-if="streamError"
            :title="streamError"
            type="error"
            show-icon
            :closable="false"
            class="stream-error"
          />
        </div>

        <div class="input-area">
          <el-input
            v-model="input"
            type="textarea"
            :rows="3"
            resize="none"
            :placeholder="inputPlaceholder"
            :disabled="streaming"
            @keydown.enter.exact.prevent="onSend"
          />
          <div class="input-actions">
            <span v-if="streaming" class="streaming-hint">正在生成…</span>
            <el-button v-if="streaming" @click="onStop">停止</el-button>
            <el-button type="primary" :disabled="streaming || !input.trim()" @click="onSend">
              发送
            </el-button>
          </div>
        </div>
      </template>
    </section>

    <!-- 运行详情：复用工作流画布的运行明细面板（自带订阅与刷新，零后端改动） -->
    <el-drawer v-model="runDetailVisible" title="运行详情" size="720px" destroy-on-close>
      <RunDetailPanel v-if="runDetailInstanceId" :instance-id="runDetailInstanceId" />
    </el-drawer>

    <!-- 引用详情：正文角标与引用条共用同一弹窗 -->
    <el-dialog v-model="refDialogVisible" :title="refDialogTitle" width="640px">
      <template v-if="activeRef">
        <div class="ref-detail-head">
          <strong>{{ activeRef.documentName }}</strong>
          <span v-if="activeRef.titlePath" class="ref-detail-path">{{ activeRef.titlePath }}</span>
          <el-tag v-if="activeRef.score != null" size="small" type="info">
            相似度 {{ activeRef.score.toFixed(3) }}
          </el-tag>
        </div>
        <pre v-if="activeRef.content" class="ref-detail-content">{{ activeRef.content }}</pre>
        <!-- 流式阶段 reference 事件不带正文（避免拖大首帧）；回答落库后重载消息即可查看 -->
        <div v-else class="ref-detail-empty">引用原文将在本轮回答结束后可查看</div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import MarkdownContent from '@/components/MarkdownContent.vue'
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess } from '@/utils/notify'
import { getAppPage, type App } from '@/api/system/app'
import {
  createConversation,
  deleteConversation,
  getConversationPage,
  getMessagePage,
  type ChatMessage,
  type ChatMessageReference,
  type ChatReferencePayload,
  type Conversation,
} from '@/api/chat'
import { postSse } from '@/utils/sse'
import RunDetailPanel from '@/views/workflow/components/RunDetailPanel.vue'
import { NODE_TYPE_META } from '@/views/workflow/nodeMeta'
import {
  NODE_EXEC_STATUS_LABEL,
  NODE_EXEC_STATUS_TAG,
  type WorkflowNodeExecStatus,
} from '@/api/workflow'

/** 工作流型应用的节点进度（node_started / node_finished 帧累积而来） */
interface WorkflowStep {
  nodeId: string
  nodeType: string
  /** RUNNING / SUCCESS / FAILED / SKIPPED / CANCELLED */
  status: string
  errorMsg?: string | null
}

/** 展示用消息：后端消息 + 流式过程中的本地临时消息 */
interface DisplayMessage extends Partial<ChatMessage> {
  localId?: string
  role: string
  content: string
  streaming?: boolean
  /** 流式阶段的状态提示（检索知识库 / 连接模型） */
  hint?: string
  /** RAG 降级提示文案（绑了知识库但检索失败时展示） */
  degraded?: string
  /** 工作流型应用：本次运行的节点进度（按到达顺序，同 nodeId 只留一条） */
  steps?: WorkflowStep[]
}

const apps = ref<App[]>([])
const currentAppId = ref('')
const conversations = ref<Conversation[]>([])
const currentConversationId = ref('')
const messages = ref<DisplayMessage[]>([])
const input = ref('')
const streaming = ref(false)
const streamError = ref('')
const msgScrollRef = ref<HTMLElement>()

// 运行详情抽屉（工作流型应用的回答 → 节点入参/出参明细）
const runDetailVisible = ref(false)
const runDetailInstanceId = ref<string>('')

/** 当前应用（决定输入框占位、是否显示 RAG 相关提示） */
const currentApp = computed(() => apps.value.find((a) => a.id === currentAppId.value))

const isWorkflowApp = computed(() => currentApp.value?.appType === 'WORKFLOW')

const inputPlaceholder = computed(() =>
  isWorkflowApp.value
    ? '输入将作为工作流入参（画布上用 {{inputs.message}} 引用），Enter 发送'
    : '输入消息，Enter 发送，Shift+Enter 换行',
)

function nodeLabel(nodeType: string): string {
  return NODE_TYPE_META[nodeType as keyof typeof NODE_TYPE_META]?.label ?? nodeType
}

function openRunDetail(instanceId: string) {
  runDetailInstanceId.value = instanceId
  runDetailVisible.value = true
}

/** 节点进度：started 追加（或把已有条目改回 RUNNING），finished 覆盖状态 */
function upsertStep(msg: DisplayMessage, nodeId: string, nodeType: string, status: string, errorMsg?: string | null) {
  if (!msg.steps) msg.steps = []
  const existing = msg.steps.find((s) => s.nodeId === nodeId)
  if (existing) {
    existing.status = status
    existing.errorMsg = errorMsg
    return
  }
  msg.steps.push({ nodeId, nodeType, status, errorMsg })
}

// 引用详情弹窗（正文角标与引用条共用）
const refDialogVisible = ref(false)
const activeRef = ref<ChatMessageReference | null>(null)
const refDialogTitle = computed(() =>
  activeRef.value ? `引用 [${activeRef.value.refIndex}]` : '引用',
)

/** 引用条 tooltip */
function refTitle(r: ChatMessageReference): string {
  const parts = [r.documentName, r.titlePath].filter(Boolean)
  if (r.score != null) parts.push(`相似度 ${r.score.toFixed(3)}`)
  return parts.join(' · ')
}

/** 正文角标白名单：只有真实存在的引用编号才渲染成可点角标 */
function citeIndexes(m: DisplayMessage): number[] | undefined {
  return m.references?.length ? m.references.map((r) => r.refIndex) : undefined
}

function openReference(m: DisplayMessage, index: number) {
  const ref = m.references?.find((r) => r.refIndex === index)
  if (!ref) return
  activeRef.value = ref
  refDialogVisible.value = true
}

let abortController: AbortController | null = null
let localSeq = 0

onMounted(async () => {
  const result = await getAppPage({ page: 1, pageSize: 100 })
  apps.value = result.list.filter((a) => a.status === 'ENABLED')
  if (apps.value.length) {
    currentAppId.value = apps.value[0].id
    await loadConversations()
  }
})

function scrollToBottom() {
  nextTick(() => {
    const el = msgScrollRef.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

async function loadConversations() {
  if (!currentAppId.value) return
  const result = await getConversationPage({ page: 1, pageSize: 50, appId: currentAppId.value })
  conversations.value = result.list
}

async function onAppChange() {
  currentConversationId.value = ''
  messages.value = []
  streamError.value = ''
  await loadConversations()
}

async function onNewConversation() {
  if (!currentAppId.value) return
  const created = await createConversation(currentAppId.value)
  conversations.value.unshift(created)
  currentConversationId.value = created.id
  messages.value = []
  streamError.value = ''
}

async function onSelectConversation(conv: Conversation) {
  currentConversationId.value = conv.id
  streamError.value = ''
  const result = await getMessagePage(conv.id)
  messages.value = result.list.map((m) => ({ ...m }))
  scrollToBottom()
}

async function onDeleteConversation(conv: Conversation) {
  const ok = await useConfirm(() => deleteConversation(conv.id), {
    message: `确认删除会话「${conv.title}」？`,
  })()
  if (!ok) return
  conversations.value = conversations.value.filter((c) => c.id !== conv.id)
  if (currentConversationId.value === conv.id) {
    currentConversationId.value = ''
    messages.value = []
  }
  notifySuccess('已删除')
}

async function onSend() {
  const text = input.value.trim()
  if (!text || streaming.value || !currentAppId.value) return
  input.value = ''
  streamError.value = ''

  // 用户消息立即可见
  messages.value.push({ role: 'user', content: text, localId: `u${++localSeq}` })

  // 占位 assistant 消息，流式追加。
  // 必须 reactive() 创建：push 进数组后局部变量若仍指原始对象，
  // 通过原始引用改 content 不触发响应式，页面会憋到最后一次性显示（Vue3 代理陷阱）
  const assistantMsg = reactive<DisplayMessage>({
    role: 'assistant',
    content: '',
    streaming: true,
    hint: isWorkflowApp.value ? '正在启动工作流…' : '正在连接模型，请稍候…',
    localId: `a${++localSeq}`,
  })
  messages.value.push(assistantMsg)
  scrollToBottom()

  streaming.value = true
  abortController = new AbortController()
  try {
    await postSse(
      '/v1/chat/stream',
      {
        appId: currentAppId.value,
        conversationId: currentConversationId.value || undefined,
        message: text,
      },
      {
        onMeta: (data) => {
          const convId = data.conversationId as string
          if (convId && !currentConversationId.value) {
            currentConversationId.value = convId
            // 新会话：刷新列表拿自动生成的标题
            loadConversations()
          }
          if (data.appType === 'WORKFLOW') {
            // 工作流型：进度靠 node_started/node_finished 帧，这里只把提示切到「运行中」
            assistantMsg.hint = '工作流运行中…'
            return
          }
          // 绑了知识库则先检索再生成，提示文案随之区分
          assistantMsg.hint = data.ragEnabled ? '正在检索知识库…' : '正在连接模型，请稍候…'
        },
        onNodeStarted: (data) => {
          upsertStep(assistantMsg, data.nodeId as string, data.nodeType as string, 'RUNNING')
          scrollToBottom()
        },
        onNodeFinished: (data) => {
          upsertStep(
            assistantMsg,
            data.nodeId as string,
            data.nodeType as string,
            data.status as string,
            data.errorMsg as string | null,
          )
          scrollToBottom()
        },
        onReference: (data) => {
          const payload = data as unknown as ChatReferencePayload
          if (payload.degraded) {
            assistantMsg.degraded = payload.reason || '知识库检索失败，本次回答未使用知识库'
          }
          // reference 事件用 index，落库回显用 refIndex，这里统一成 refIndex
          assistantMsg.references = (payload.sources ?? []).map((s) => ({
            refIndex: s.index,
            segmentId: s.segmentId,
            kbId: s.kbId,
            documentId: s.documentId ?? '',
            documentName: s.documentName ?? '未知文档',
            titlePath: s.titlePath,
            chunkIndex: s.chunkIndex,
            score: s.score,
          }))
          assistantMsg.hint = '正在生成回答…'
        },
        onToken: (content) => {
          assistantMsg.hint = ''
          assistantMsg.content += content
          scrollToBottom()
        },
        onUsage: (data) => {
          assistantMsg.promptTokens = String(data.promptTokens ?? 0)
          assistantMsg.completionTokens = String(data.completionTokens ?? 0)
        },
        onDone: () => {
          assistantMsg.streaming = false
          assistantMsg.hint = ''
          streaming.value = false // done 到达即恢复输入，不等流关闭
          loadConversations() // 刷新最近活跃排序
        },
        onError: (code, message) => {
          assistantMsg.streaming = false
          assistantMsg.hint = ''
          streaming.value = false
          if (!assistantMsg.content) {
            // 无任何产出时移除空气泡，直接展示错误条
            messages.value = messages.value.filter((m) => m.localId !== assistantMsg.localId)
          }
          streamError.value = `生成失败（${code}）：${message}`
        },
      },
      abortController.signal,
    )
    // 正常结束后刷新消息（拿到服务端 message id 与用量）
    if (currentConversationId.value) {
      const result = await getMessagePage(currentConversationId.value)
      messages.value = result.list.map((m) => ({ ...m }))
    }
  } catch (e) {
    assistantMsg.streaming = false
    // 预检失败（应用未绑定工作流 6007 / 工作流未发布 6008 / 未配置模型 6003）连 meta 都还没到，
    // 空气泡留在页面上毫无意义——错误条已经说明了一切
    if (!assistantMsg.content && !assistantMsg.steps?.length) {
      messages.value = messages.value.filter((m) => m.localId !== assistantMsg.localId)
    }
    streamError.value = e instanceof Error ? e.message : '请求失败'
  } finally {
    streaming.value = false
    abortController = null
    scrollToBottom()
  }
}

function onStop() {
  abortController?.abort()
  const last = messages.value[messages.value.length - 1]
  if (last?.streaming) last.streaming = false
  streaming.value = false
}
</script>

<style scoped>
.chat-page {
  display: flex;
  gap: var(--spacing-gap);
  /* 顶栏 + 页面 padding 之外的全部可视高度（与 App.vue 布局变量保持一致） */
  height: calc(100vh - var(--topbar-height) - var(--spacing-page) * 2);
  min-height: 480px;
}

.chat-sidebar {
  width: 260px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  padding: var(--space-3);
  overflow: hidden;
}

.sidebar-head {
  display: flex;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.app-select {
  flex: 1;
  min-width: 0;
}

.conv-list {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.conv-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px;
  border-radius: 6px;
  cursor: pointer;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.conv-item:hover {
  background: var(--el-fill-color-light);
}

.conv-item.active {
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}

.conv-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conv-delete {
  visibility: hidden;
  flex-shrink: 0;
}

.conv-item:hover .conv-delete {
  visibility: visible;
}

.sidebar-empty,
.main-placeholder {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  text-align: center;
  padding: var(--space-4) var(--space-2);
}

.chat-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  padding: 0;
  overflow: hidden;
}

.msg-scroll {
  flex: 1;
  overflow-y: auto;
  padding: var(--space-4);
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.msg-row {
  display: flex;
}

.msg-row.user {
  justify-content: flex-end;
}

.msg-bubble {
  max-width: 72%;
  padding: 10px 14px;
  border-radius: 10px;
  background: var(--el-fill-color-light);
  font-size: 14px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}

.msg-row.user .msg-bubble {
  background: var(--el-color-primary);
  color: #fff;
}

/* 助手消息含 markdown（表格/代码块），给更宽的展示空间 */
.msg-row.assistant .msg-bubble {
  max-width: 85%;
}

.msg-content {
  margin: 0;
}

.cursor {
  animation: blink 0.8s infinite;
}

.connecting-hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

@keyframes blink {
  50% {
    opacity: 0;
  }
}

.msg-meta {
  margin-top: 6px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.msg-row.user .msg-meta {
  color: rgba(255, 255, 255, 0.8);
}

.stream-error {
  margin-top: var(--space-2);
}

.input-area {
  border-top: 1px solid var(--el-border-color-light);
  padding: var(--space-3);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.input-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
}

.streaming-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-right: auto;
}

/* ============ RAG 引用 ============ */
.rag-degraded {
  margin-top: var(--space-2);
}

.msg-refs {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px dashed var(--el-border-color-lighter);
}

.refs-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ref-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  max-width: 100%;
  padding: 2px 8px 2px 3px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 999px;
  background: var(--el-fill-color-blank);
  font-size: 12px;
  color: var(--el-text-color-regular);
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
}

.ref-chip:hover {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
}

.ref-index {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: 999px;
  background: var(--el-color-primary-light-8);
  color: var(--el-color-primary);
  font-size: 11px;
  font-weight: var(--font-weight-semibold);
}

.ref-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 180px;
}

.ref-path {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 140px;
  color: var(--el-text-color-secondary);
}

.ref-detail-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.ref-detail-path {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.ref-detail-content {
  max-height: 420px;
  margin: 0;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-bg-secondary);
  font-family: inherit;
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
  overflow-y: auto;
}

.option-tag {
  float: right;
  margin-top: 4px;
}

/* 工作流型应用：节点进度条（对话里看进度，明细去「运行详情」） */
.msg-steps {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-top: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-left: 2px solid var(--el-border-color);
  background: var(--el-fill-color-lighter);
  border-radius: var(--border-radius-base, 4px);
}

.step-item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: 12px;
}

.step-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--el-text-color-disabled);
  flex-shrink: 0;
}

.step-dot.running {
  background: var(--el-color-warning);
}

.step-dot.success {
  background: var(--el-color-success);
}

.step-dot.failed {
  background: var(--el-color-danger);
}

.step-label {
  color: var(--el-text-color-regular);
}

.step-id {
  font-family: var(--font-mono, monospace);
  color: var(--el-text-color-secondary);
}

.step-error {
  color: var(--el-color-danger);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 240px;
}

.ref-detail-empty {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
