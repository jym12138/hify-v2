<template>
  <PageHeader :title="kb?.name || '知识库文档'" :description="kb?.description || ''">
    <template #actions>
      <el-button @click="goBack">返回列表</el-button>
      <el-upload
        :show-file-list="false"
        :accept="KNOWLEDGE_ACCEPT"
        :before-upload="beforeUpload"
        :http-request="doUpload"
        :disabled="uploading || !canUpload"
      >
        <el-button type="primary" :loading="uploading" :disabled="!canUpload">
          {{ uploading ? `上传中 ${uploadPercent}%` : '上传文档' }}
        </el-button>
      </el-upload>
    </template>
  </PageHeader>

  <!-- 知识库配置概览 -->
  <div class="card">
    <el-descriptions :column="4" size="small">
      <el-descriptions-item label="向量模型">
        <el-tag v-if="modelName" size="small" type="info">{{ modelName }}</el-tag>
        <span v-else class="text-warning">未配置（无法上传与检索）</span>
      </el-descriptions-item>
      <el-descriptions-item label="分段长度/重叠">
        {{ kb ? `${kb.chunkSize} / ${kb.chunkOverlap}` : '—' }}
      </el-descriptions-item>
      <el-descriptions-item label="检索参数">
        {{ kb ? `Top ${kb.topK} · 阈值 ${kb.threshold}` : '—' }}
      </el-descriptions-item>
      <el-descriptions-item label="状态">
        <el-tag v-if="kb" size="small" :type="kb.status === 'ENABLED' ? 'success' : 'info'">
          {{ kb.status === 'ENABLED' ? '启用' : '停用' }}
        </el-tag>
        <span v-else>—</span>
      </el-descriptions-item>
    </el-descriptions>
    <div v-if="kb && !kb.embeddingModelId" class="config-tip">
      该知识库尚未绑定向量化模型，请先在列表页「编辑」中配置，之后才能上传文档与检索。
    </div>
  </div>

  <!-- 文档列表 -->
  <div class="card">
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索文档名称"
        clearable
        class="toolbar-keyword"
        @keyup.enter="handleSearch"
        @clear="handleSearch"
      />
      <el-select v-model="statusFilter" placeholder="全部状态" clearable class="toolbar-status">
        <el-option
          v-for="(label, value) in DOCUMENT_STATUS_LABEL"
          :key="value"
          :value="value"
          :label="label"
        />
      </el-select>
      <el-button @click="handleSearch">搜索</el-button>
      <span v-if="hasProcessing" class="polling-tip">
        <el-icon class="is-loading"><Loading /></el-icon>
        解析中，每 3 秒自动刷新
      </span>
      <span class="toolbar-hint">支持 {{ KNOWLEDGE_ACCEPT }}，单文件 ≤ {{ KNOWLEDGE_MAX_FILE_MB }}MB</span>
    </div>

    <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
      <template #fileType="{ row }">
        <el-tag size="small" effect="plain">{{ row.fileType }}</el-tag>
      </template>
      <template #fileSize="{ row }">
        <span class="text-secondary">{{ formatFileSize(row.fileSize) }}</span>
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
        <el-tag v-else size="small" :type="DOCUMENT_STATUS_TAG[row.status as DocumentStatus]">
          {{ DOCUMENT_STATUS_LABEL[row.status as DocumentStatus] || row.status }}
        </el-tag>
      </template>
      <template #segmentCount="{ row }">
        <!-- 分段数为 0 或后端未返回（旧版本）时也允许点开，抽屉内会给出空态 -->
        <el-button link type="primary" @click="openSegments(row)">
          {{ segmentCountOf(row) > 0 ? `${segmentCountOf(row)} 段` : '查看' }}
        </el-button>
      </template>
      <template #actions="{ row }">
        <el-button link type="primary" @click="openSegments(row)">分段</el-button>
        <el-button
          link
          type="primary"
          :disabled="row.status === 'PROCESSING'"
          @click="handleReparse(row)"
        >
          重新解析
        </el-button>
        <el-button
          link
          type="danger"
          :disabled="row.status === 'PROCESSING'"
          @click="handleDelete(row)"
        >
          删除
        </el-button>
      </template>
    </HifyTable>
  </div>

  <!-- 分段预览抽屉 -->
  <SegmentDrawer v-model="segmentVisible" :document-id="currentDoc.id" :document-name="currentDoc.name" />
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Loading } from '@element-plus/icons-vue'
import type { UploadRequestOptions } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import SegmentDrawer from '@/views/knowledge/components/SegmentDrawer.vue'
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess, notifyWarning } from '@/utils/notify'
import { formatFileSize } from '@/utils/format'
import {
  DOCUMENT_STATUS_LABEL,
  DOCUMENT_STATUS_TAG,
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
const router = useRouter()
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

function goBack() {
  router.push('/knowledge')
}

// ---------------- 文档列表 ----------------

const columns = [
  { label: '文档名称', prop: 'name', minWidth: 220 },
  { label: '类型', prop: 'fileType', slot: 'fileType', width: 90 },
  { label: '大小', prop: 'fileSize', slot: 'fileSize', width: 100 },
  { label: '状态', prop: 'status', slot: 'status', width: 90 },
  { label: '分段数', prop: 'segmentCount', slot: 'segmentCount', width: 100 },
  { label: '上传时间', prop: 'createTime', width: 170 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 200 },
]

const keyword = ref('')
const statusFilter = ref<DocumentStatus | ''>('')

/** 是否有文档在解析：由列表响应推导，用于启停轮询 */
const hasProcessing = ref(false)

async function fetchPage(params: PageQuery): Promise<PageResult<KnowledgeDocument>> {
  const query: DocumentQuery = {
    ...params,
    kbId,
    keyword: keyword.value || undefined,
    status: statusFilter.value || undefined,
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

/** 分段数：后端 Long 序列化成字符串（"0" 是真值），比较前统一转数字；字段缺失按 0 处理 */
function segmentCountOf(row: KnowledgeDocument): number {
  const count = Number(row.segmentCount ?? 0)
  return Number.isFinite(count) ? count : 0
}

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

async function doUpload(options: UploadRequestOptions) {
  uploading.value = true
  uploadPercent.value = 0
  try {
    await uploadDocument(kbId, options.file as File, (percent) => {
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
.card + .card {
  margin-top: var(--spacing-gap);
}

.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--spacing-gap);
}

.toolbar-keyword {
  width: 240px;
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

.config-tip {
  margin-top: var(--space-3);
  font-size: 12px;
  color: var(--el-color-warning);
}

.text-secondary {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.text-warning {
  color: var(--el-color-warning);
  font-size: 13px;
}
</style>
