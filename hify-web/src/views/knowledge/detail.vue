<template>
  <div class="page">
  <PageHeader :title="kb?.name || '知识库文档'" :description="kb?.description || ''">
    <template #actions>
      <input
        ref="fileInputRef"
        type="file"
        :accept="KNOWLEDGE_ACCEPT"
        class="hidden"
        @change="onFileChange"
      />
      <Button :disabled="uploading || !canUpload" @click="fileInputRef?.click()">
        <Loader2 v-if="uploading" class="size-4 animate-spin" />
        {{ uploading ? `上传中 ${uploadPercent}%` : '上传文档' }}
      </Button>
    </template>
  </PageHeader>

  <!-- 知识库配置概览：四张指标卡 -->
  <div class="kb-stats">
    <HifyStat label="向量模型">
      <span v-if="modelName">{{ modelName }}</span>
      <span v-else class="text-warning">未配置</span>
      <template v-if="!modelName" #hint>无法上传与检索</template>
    </HifyStat>
    <HifyStat
      label="分段长度 / 重叠"
      :value="kb ? `${kb.chunkSize} / ${kb.chunkOverlap}` : '—'"
      hint="字符数"
    />
    <HifyStat
      label="检索参数"
      :value="kb ? `Top ${kb.topK} · 阈值 ${kb.threshold}` : '—'"
      hint="返回片段数与相似度下限"
    />
    <HifyStat label="状态">
      <span v-if="kb" class="status" :class="{ off: kb.status !== 'ENABLED' }">
        <span class="dot"></span>
        {{ kb.status === 'ENABLED' ? '启用' : '停用' }}
      </span>
      <template v-else>—</template>
    </HifyStat>
  </div>

  <div v-if="kb && !kb.embeddingModelId" class="config-tip">
    该知识库尚未绑定向量化模型，请先在列表页「编辑」中配置，之后才能上传文档与检索。
  </div>

  <!-- 文档列表 -->
  <div class="panel page-panel">
    <div class="toolbar">
      <div class="toolbar-keyword">
        <Search class="toolbar-search-icon" />
        <Input
          v-model="keyword"
          placeholder="搜索文档名称"
          class="h-8 pl-8 pr-8"
          @keyup.enter="handleSearch"
        />
        <button
          v-if="keyword"
          type="button"
          class="toolbar-clear"
          aria-label="清空搜索"
          @click="clearKeyword"
        >
          <X class="size-3.5" />
        </button>
      </div>

      <Select v-model="statusFilter">
        <SelectTrigger class="toolbar-status">
          <SelectValue placeholder="全部状态" />
        </SelectTrigger>
        <SelectContent position="popper">
          <SelectItem value="ALL">全部状态</SelectItem>
          <SelectItem
            v-for="(label, value) in DOCUMENT_STATUS_LABEL"
            :key="value"
            :value="value"
          >
            {{ label }}
          </SelectItem>
        </SelectContent>
      </Select>

      <span v-if="hasProcessing" class="polling-tip">
        <Loader2 class="size-3.5 animate-spin" />
        解析中，每 3 秒自动刷新
      </span>
      <span class="toolbar-hint">支持 {{ KNOWLEDGE_ACCEPT }}，单文件 ≤ {{ KNOWLEDGE_MAX_FILE_MB }}MB</span>
    </div>

    <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
      <template #name="{ row }">
        <span class="cell-strong cell-truncate" :title="row.name">{{ row.name }}</span>
      </template>
      <template #fileType="{ row }">
        <span class="mono-text">{{ row.fileType }}</span>
      </template>
      <template #fileSize="{ row }">
        <span class="mono-text">{{ formatFileSize(row.fileSize) }}</span>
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
          {{ DOCUMENT_STATUS_LABEL[row.status as DocumentStatus] || row.status }}
        </span>
      </template>
      <template #segmentCount="{ row }">
        <!-- 分段数为 0 或后端未返回（旧版本）时也允许点开，抽屉内会给出空态 -->
        <Button variant="ghost" size="sm" class="h-7 px-2" @click="openSegments(row)">
          {{ segmentCountOf(row) > 0 ? `${segmentCountOf(row)} 段` : '查看' }}
        </Button>
      </template>
      <template #createTime="{ row }">
        <span class="mono-text">{{ formatTime(row.createTime) }}</span>
      </template>
      <template #actions="{ row }">
        <div class="row-actions">
          <Button variant="ghost" size="sm" class="h-7 px-2" @click="openSegments(row)">
            分段
          </Button>
          <DropdownMenu>
            <DropdownMenuTrigger as-child>
              <Button variant="ghost" size="icon-sm" aria-label="更多操作">
                <MoreHorizontalIcon class="size-4" />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end" class="w-36">
              <DropdownMenuItem
                :disabled="row.status === 'PROCESSING'"
                @select="handleReparse(row)"
              >
                重新解析
              </DropdownMenuItem>
              <DropdownMenuSeparator />
              <DropdownMenuItem
                variant="destructive"
                :disabled="row.status === 'PROCESSING'"
                @select="handleDelete(row)"
              >
                <Trash2 class="size-4" />
                删除
              </DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
        </div>
      </template>
    </HifyTable>
  </div>
  </div>

  <!-- 分段预览抽屉 -->
  <SegmentDrawer
    v-model="segmentVisible"
    :document-id="currentDoc.id"
    :document-name="currentDoc.name"
  />
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Loader2, MoreHorizontalIcon, Search, Trash2, X } from '@lucide/vue'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyStat from '@/components/HifyStat.vue'
import SegmentDrawer from '@/views/knowledge/components/SegmentDrawer.vue'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { Input } from '@/components/ui/input'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess, notifyWarning } from '@/utils/notify'
import { formatFileSize } from '@/utils/format'
import {
  DOCUMENT_STATUS_LABEL,
  KNOWLEDGE_ACCEPT,
  KNOWLEDGE_MAX_FILE_MB,
  deleteDocument,
  getDocumentPage,
  getEmbeddingModelOptions,
  getKnowledgeBaseDetail,
  reparseDocument,
  uploadDocument,
  type DocumentQuery,
  type DocumentStatus,
  type KnowledgeBase,
  type KnowledgeDocument,
} from '@/api/knowledge'
import type { PageQuery, PageResult } from '@/types'

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

const route = useRoute()
const kbId = String(route.params.id ?? '')

const tableRef = ref<HifyTableExpose>()

// ---------------- 知识库信息 ----------------

const kb = ref<KnowledgeBase | null>(null)
const embeddingModelName = ref('')

const modelName = computed(() => embeddingModelName.value)
const canUpload = computed(
  () => Boolean(kb.value?.embeddingModelId) && kb.value?.status === 'ENABLED',
)

async function loadKb() {
  kb.value = await getKnowledgeBaseDetail(kbId)
  if (kb.value.embeddingModelId) {
    try {
      const options = await getEmbeddingModelOptions()
      embeddingModelName.value =
        options.list.find((m) => m.id === kb.value?.embeddingModelId)?.name ?? ''
    } catch {
      // 模型名仅作展示，取不到不影响主流程
    }
  }
}

// ---------------- 文档列表 ----------------

const columns = [
  { label: '文档名称', prop: 'name', slot: 'name', minWidth: 220 },
  { label: '类型', prop: 'fileType', slot: 'fileType', width: 90 },
  { label: '大小', prop: 'fileSize', slot: 'fileSize', width: 100 },
  { label: '状态', prop: 'status', slot: 'status', width: 90 },
  { label: '分段数', prop: 'segmentCount', slot: 'segmentCount', width: 100 },
  { label: '上传时间', prop: 'createTime', slot: 'createTime', width: 130 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 92 },
]

const keyword = ref('')
const statusFilter = ref<DocumentStatus | 'ALL'>('ALL')

/** 是否有文档在解析：由列表响应推导，用于启停轮询 */
const hasProcessing = ref(false)

async function fetchPage(params: PageQuery): Promise<PageResult<KnowledgeDocument>> {
  const query: DocumentQuery = {
    ...params,
    kbId,
    keyword: keyword.value || undefined,
    status: statusFilter.value === 'ALL' ? undefined : statusFilter.value,
  }
  const result = await getDocumentPage(query)
  hasProcessing.value = (result.list ?? []).some(
    (doc) => doc.status === 'PENDING' || doc.status === 'PROCESSING',
  )
  return result
}

function handleSearch() {
  tableRef.value?.search()
}

function clearKeyword() {
  keyword.value = ''
  handleSearch()
}

/** 分段数：后端 Long 序列化成字符串（"0" 是真值），比较前统一转数字；字段缺失按 0 处理 */
function segmentCountOf(row: KnowledgeDocument): number {
  const count = Number(row.segmentCount ?? 0)
  return Number.isFinite(count) ? count : 0
}

function statusClass(status: DocumentStatus): string {
  const map: Record<DocumentStatus, string> = {
    PENDING: 'pending',
    PROCESSING: 'pending',
    SUCCESS: '',
    FAILED: 'failed',
  }
  return map[status] ?? ''
}

/** 后端返回 ISO 时间，列表里只留 MM-DD HH:mm */
function formatTime(value?: string): string {
  if (!value) return '—'
  return value.slice(0, 16).replace('T', ' ').slice(5)
}

watch(statusFilter, handleSearch)

// 解析是异步的：列表里只要有 PENDING / PROCESSING 就定时刷新，全部结束后自动停
let pollTimer: number | null = null

function stopPolling() {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
}

watch(hasProcessing, (active) => {
  if (active && pollTimer === null) {
    pollTimer = window.setInterval(() => tableRef.value?.refresh(), 3000)
  } else if (!active) {
    stopPolling()
  }
})

onBeforeUnmount(stopPolling)

// ---------------- 上传 ----------------

const fileInputRef = ref<HTMLInputElement | null>(null)
const uploading = ref(false)
const uploadPercent = ref(0)

/** 上传前本地校验：格式与大小与后端一致，避免白跑一趟网络 */
function beforeUpload(file: File): boolean {
  const ext = file.name.slice(file.name.lastIndexOf('.')).toLowerCase()
  if (!KNOWLEDGE_ACCEPT.split(',').includes(ext)) {
    notifyWarning(`不支持的格式：仅支持 ${KNOWLEDGE_ACCEPT}`)
    return false
  }
  if (file.size > KNOWLEDGE_MAX_FILE_MB * 1024 * 1024) {
    notifyWarning(`文件超出大小限制：最大 ${KNOWLEDGE_MAX_FILE_MB}MB`)
    return false
  }
  if (file.size === 0) {
    notifyWarning('文件为空')
    return false
  }
  return true
}

function onFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  // 先清空，否则连续选同一个文件不会再触发 change
  input.value = ''
  if (!file || !beforeUpload(file)) return
  doUpload(file)
}

async function doUpload(file: File) {
  uploading.value = true
  uploadPercent.value = 0
  try {
    await uploadDocument(kbId, file, (percent) => {
      uploadPercent.value = percent
    })
    notifySuccess('上传成功，正在后台解析')
    tableRef.value?.search() // 回第一页，新文档排在最前且能被轮询到
  } catch {
    // 失败提示已由 request 拦截器统一处理
  } finally {
    uploading.value = false
  }
}

// ---------------- 行操作 ----------------

const segmentVisible = ref(false)
const currentDoc = ref<{ id: string; name: string }>({ id: '', name: '' })

function openSegments(row: KnowledgeDocument) {
  currentDoc.value = { id: row.id, name: row.name }
  segmentVisible.value = true
}

async function handleReparse(row: KnowledgeDocument) {
  const ok = await useConfirm(() => reparseDocument(row.id), {
    message: `确认重新解析「${row.name}」？原有分段与向量会被清除后重建`,
    confirmButtonText: '重新解析',
    successText: '已触发重新解析',
  })()
  if (ok) tableRef.value?.refresh()
}

async function handleDelete(row: KnowledgeDocument) {
  const ok = await useConfirm(() => deleteDocument(row.id), {
    message: `确认删除文档「${row.name}」？其分段与向量会一并清除`,
  })()
  if (ok) tableRef.value?.refresh()
}

onMounted(loadKb)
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

.kb-stats {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: var(--spacing-gap);
}

.text-warning {
  color: var(--color-warning);
  font-size: 15px;
}

.status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  color: var(--color-text-1);
}

.status .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--color-success);
}

.status.off .dot {
  background: var(--color-neutral-400);
}

.toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-3);
  padding: var(--space-3) var(--spacing-card);
  border-bottom: 1px solid var(--color-border);
}

.toolbar-keyword {
  position: relative;
  width: 240px;
}

.toolbar-search-icon {
  position: absolute;
  left: 10px;
  top: 50%;
  z-index: 1;
  width: 16px;
  height: 16px;
  color: var(--color-text-4);
  transform: translateY(-50%);
  pointer-events: none;
}

.toolbar-clear {
  position: absolute;
  right: 8px;
  top: 50%;
  z-index: 1;
  display: inline-flex;
  padding: 0;
  border: none;
  background: transparent;
  color: var(--color-text-4);
  transform: translateY(-50%);
  cursor: pointer;
}

.toolbar-clear:hover {
  color: var(--color-text-2);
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
  font-size: 12px;
  color: var(--color-primary);
}

.config-tip {
  margin-top: calc(-1 * (var(--spacing-gap) - var(--space-3)));
  font-size: 12px;
  color: var(--color-warning);
}

.row-actions {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  margin-left: calc(-1 * var(--space-2));
}

.cell-strong {
  display: block;
  font-size: 13.5px;
  font-weight: 550;
  color: var(--color-text-1);
}

.cell-truncate {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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

.status.pending {
  color: var(--color-text-3);
}

.status.pending .dot {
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

.text-warning {
  color: var(--color-warning);
  font-size: 13px;
}
</style>
