<template>
  <div class="page">
    <PageHeader>
      <template #actions>
        <Button @click="openCreate">新建知识库</Button>
      </template>
    </PageHeader>

    <div class="panel page-panel">
    <!-- 搜索 / 筛选栏 -->
    <div class="toolbar">
      <div class="toolbar-keyword">
        <Search class="toolbar-search-icon" />
        <Input
          v-model="keyword"
          placeholder="搜索知识库名称"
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
          <SelectItem value="ENABLED">启用</SelectItem>
          <SelectItem value="DISABLED">停用</SelectItem>
        </SelectContent>
      </Select>

    </div>

      <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
        <template #name="{ row }">
          <span class="cell-strong">{{ row.name }}</span>
        </template>
        <template #embeddingModel="{ row }">
          <span v-if="modelName(row.embeddingModelId)" class="mono-text">
            {{ modelName(row.embeddingModelId) }}
          </span>
          <span v-else class="unbound">未配置</span>
        </template>
        <template #chunk="{ row }">
          <span class="mono-text">{{ row.chunkSize }} / {{ row.chunkOverlap }}</span>
        </template>
        <template #retrieval="{ row }">
          <span class="mono-text">Top {{ row.topK }} · ≥ {{ row.threshold }}</span>
        </template>
        <template #status="{ row }">
          <span class="status" :class="{ off: row.status !== 'ENABLED' }">
            <span class="dot"></span>
            {{ row.status === 'ENABLED' ? '启用' : '停用' }}
          </span>
        </template>
        <template #createTime="{ row }">
          <span class="mono-text">{{ formatCreated(row.createTime) }}</span>
        </template>
        <template #actions="{ row }">
          <div class="row-actions">
            <Button variant="ghost" size="sm" class="h-7 px-2" @click="goDocuments(row)">
              文档
            </Button>
            <DropdownMenu>
              <DropdownMenuTrigger as-child>
                <Button variant="ghost" size="icon-sm" aria-label="更多操作">
                  <MoreHorizontalIcon class="size-4" />
                </Button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end" class="w-36">
                <DropdownMenuItem @select="openRetrieval(row)">检索测试</DropdownMenuItem>
                <DropdownMenuItem @select="openEdit(row)">编辑</DropdownMenuItem>
                <DropdownMenuSeparator />
                <DropdownMenuItem variant="destructive" @select="handleDelete(row)">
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

  <!-- 新建 / 编辑弹窗 -->
  <HifyFormDialog
    ref="dlgRef"
    v-model="dlgVisible"
    :title="editingId ? '编辑知识库' : '新建知识库'"
    :rules="formRules"
    label-width="110px"
    width="560px"
    :on-submit="onSubmit"
  >
    <template #default="{ model }">
      <HifyFormItem label="名称" prop="name">
        <Input v-model="model.name" placeholder="如「产品使用手册」" maxlength="64" />
      </HifyFormItem>
      <HifyFormItem label="描述" prop="description">
        <Textarea v-model="model.description" class="min-h-[56px]" maxlength="512" />
        <div class="form-counter">{{ (model.description || '').length }} / 512</div>
      </HifyFormItem>
      <HifyFormItem label="向量模型" prop="embeddingModelId">
        <Select v-model="model.embeddingModelId">
          <SelectTrigger class="w-full">
            <SelectValue placeholder="选择启用的向量化模型" />
          </SelectTrigger>
          <SelectContent position="popper">
            <SelectItem v-for="m in modelOptions" :key="m.id" :value="m.id">
              <span>{{ m.name }}</span>
              <span class="option-model-name">{{ m.modelName }}</span>
            </SelectItem>
          </SelectContent>
        </Select>
        <div v-if="!modelOptions.length" class="form-tip">
          暂无启用的向量化模型，请先到「模型接入」新增 EMBEDDING 类型模型
        </div>
        <div v-else-if="editingId" class="form-tip">
          更换向量模型后，已有文档需逐个「重新解析」才会按新模型向量化
        </div>
      </HifyFormItem>
      <HifyFormItem label="分段长度" prop="chunkSize">
        <div class="form-inline">
          <HifyNumberInput v-model="model.chunkSize" :min="100" :max="4000" :step="100" />
          <span class="form-suffix">token（估算）</span>
        </div>
      </HifyFormItem>
      <HifyFormItem label="分段重叠" prop="chunkOverlap">
        <div class="form-inline">
          <HifyNumberInput v-model="model.chunkOverlap" :min="0" :max="1000" :step="50" />
          <span class="form-suffix">token，需小于分段长度</span>
        </div>
      </HifyFormItem>
      <HifyFormItem label="检索 Top-K" prop="topK">
        <div class="form-inline">
          <HifyNumberInput v-model="model.topK" :min="1" :max="20" />
          <span class="form-suffix">每次检索召回的分段数</span>
        </div>
      </HifyFormItem>
      <HifyFormItem label="相似度阈值" prop="threshold">
        <div class="form-inline">
          <HifyNumberInput
            v-model="model.threshold"
            :min="0"
            :max="1"
            :step="0.05"
            :precision="2"
          />
          <span class="form-suffix">低于该分数的命中会被丢弃</span>
        </div>
      </HifyFormItem>
    </template>
  </HifyFormDialog>

  <!-- 检索测试 -->
  <RetrievalTestDialog v-model="retrievalVisible" :kb="retrievalKb" />
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { MoreHorizontalIcon, Search, Trash2, X } from '@lucide/vue'
import type { FormRules } from '@/components/hify-form/context'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
import HifyFormItem from '@/components/hify-form/HifyFormItem.vue'
import HifyNumberInput from '@/components/hify-form/HifyNumberInput.vue'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Textarea } from '@/components/ui/textarea'
import RetrievalTestDialog from '@/views/knowledge/components/RetrievalTestDialog.vue'
import { useConfirm } from '@/composables/useConfirm'
import { notifyError, notifySuccess } from '@/utils/notify'
import {
  createKnowledgeBase,
  deleteKnowledgeBase,
  getEmbeddingModelOptions,
  getKnowledgeBasePage,
  updateKnowledgeBase,
  type EmbeddingModelOption,
  type KnowledgeBase,
  type KnowledgeBaseQuery,
} from '@/api/knowledge'
import type { PageQuery, PageResult } from '@/types'

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

interface HifyFormDialogExpose {
  open: (data?: Record<string, any>) => void
}

const router = useRouter()
const tableRef = ref<HifyTableExpose>()

const columns = [
  { label: '名称', prop: 'name', slot: 'name', minWidth: 180 },
  { label: '描述', prop: 'description', minWidth: 190 },
  { label: '向量模型', prop: 'embeddingModelId', slot: 'embeddingModel', minWidth: 160 },
  { label: '分段/重叠', prop: 'chunkSize', slot: 'chunk', width: 112 },
  { label: '检索参数', prop: 'topK', slot: 'retrieval', width: 128 },
  { label: '状态', prop: 'status', slot: 'status', width: 76 },
  { label: '创建', prop: 'createTime', slot: 'createTime', width: 112 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 92 },
]

// 搜索 / 筛选
const keyword = ref('')
const statusFilter = ref<KnowledgeBase['status'] | 'ALL'>('ALL')

function fetchPage(params: PageQuery): Promise<PageResult<KnowledgeBase>> {
  const query: KnowledgeBaseQuery = {
    ...params,
    keyword: keyword.value || undefined,
    status: statusFilter.value === 'ALL' ? undefined : statusFilter.value,
  }
  return getKnowledgeBasePage(query)
}

function handleSearch() {
  tableRef.value?.search()
}

function clearKeyword() {
  keyword.value = ''
  handleSearch()
}

watch(statusFilter, handleSearch)

function formatCreated(value?: string): string {
  if (!value) return '—'
  return value.slice(0, 16).replace('T', ' ').slice(5)
}

// 向量模型下拉（llm 模块：启用中的 EMBEDDING 模型）
const modelOptions = ref<EmbeddingModelOption[]>([])

/** 后端 VO 只存 embeddingModelId，模型名在前端用下拉数据回填展示 */
function modelName(modelId?: string): string {
  if (!modelId) return ''
  return modelOptions.value.find((m) => m.id === modelId)?.name ?? ''
}

onMounted(async () => {
  try {
    const result = await getEmbeddingModelOptions()
    modelOptions.value = result.list ?? []
  } catch {
    // 下拉加载失败不阻塞列表，表单中展示空态提示
  }
})

// 新建 / 编辑
const dlgRef = ref<HifyFormDialogExpose>()
const dlgVisible = ref(false)
const editingId = ref<string | null>(null)

const formRules = computed<FormRules>(() => ({
  name: [
    { required: true, message: '请输入知识库名称', trigger: 'blur' },
    { max: 64, message: '名称最长 64 字符', trigger: 'blur' },
  ],
  embeddingModelId: [{ required: true, message: '请选择向量化模型', trigger: 'change' }],
  chunkSize: [{ required: true, message: '请输入分段长度', trigger: 'blur' }],
  chunkOverlap: [{ required: true, message: '请输入分段重叠长度', trigger: 'blur' }],
  topK: [{ required: true, message: '请输入 Top-K', trigger: 'blur' }],
  threshold: [{ required: true, message: '请输入相似度阈值', trigger: 'blur' }],
}))

function openCreate() {
  editingId.value = null
  // 带默认值打开（HifyFormDialog 不传 data 时表单为空对象，数字输入会拿不到初值）
  dlgRef.value?.open({
    name: '',
    description: '',
    embeddingModelId: modelOptions.value.length === 1 ? modelOptions.value[0].id : '',
    chunkSize: 500,
    chunkOverlap: 100,
    topK: 5,
    threshold: 0.5,
  })
}

function openEdit(row: KnowledgeBase) {
  editingId.value = row.id
  // 列表出参已含全部可编辑字段，直接用行数据回显；description 为 null 时转空串
  dlgRef.value?.open({
    name: row.name,
    description: row.description ?? '',
    embeddingModelId: row.embeddingModelId ?? '',
    chunkSize: row.chunkSize,
    chunkOverlap: row.chunkOverlap,
    topK: row.topK,
    threshold: row.threshold,
  })
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  // 跨字段校验：HifyFormDialog 的 rules 校验器只能看到本字段值，取不到同表单的 chunkSize，故放这里
  if (Number(model.chunkOverlap) >= Number(model.chunkSize)) {
    notifyError('分段重叠需小于分段长度')
    throw new Error('分段重叠需小于分段长度') // 抛出：HifyFormDialog 捕获后保持弹窗打开
  }

  const payload = {
    name: model.name,
    description: model.description || undefined,
    embeddingModelId: model.embeddingModelId,
    chunkSize: model.chunkSize,
    chunkOverlap: model.chunkOverlap,
    topK: model.topK,
    threshold: model.threshold,
  }
  if (editingId.value) {
    await updateKnowledgeBase(editingId.value, payload)
    notifySuccess('保存成功')
  } else {
    await createKnowledgeBase(payload)
    notifySuccess('创建成功')
  }
  tableRef.value?.refresh()
}

// 行操作
function goDocuments(row: KnowledgeBase) {
  router.push(`/knowledge/${row.id}`)
}

async function handleDelete(row: KnowledgeBase) {
  const ok = await useConfirm(() => deleteKnowledgeBase(row.id), {
    message: `确认删除知识库「${row.name}」？其下文档与分段会一并清除（磁盘文件保留）`,
  })()
  if (ok) tableRef.value?.refresh()
}

// 检索测试
const retrievalVisible = ref(false)
const retrievalKb = ref<KnowledgeBase | null>(null)

function openRetrieval(row: KnowledgeBase) {
  if (!row.embeddingModelId) {
    notifyError('该知识库未配置向量化模型，无法检索')
    return
  }
  retrievalKb.value = row
  retrievalVisible.value = true
}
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
  color: var(--color-text-3);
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
  color: var(--color-text-3);
  transform: translateY(-50%);
  cursor: pointer;
}

.toolbar-clear:hover {
  color: var(--color-text-2);
}

.toolbar-status {
  width: 160px;
}

.row-actions {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  margin-left: calc(-1 * var(--space-2));
}

.cell-strong {
  font-size: 13.5px;
  font-weight: 550;
  color: var(--color-text-1);
}

.mono-text {
  font-family: var(--font-mono, monospace);
  font-size: 11.5px;
  color: var(--color-text-2);
}

.unbound {
  font-size: 12.5px;
  color: var(--color-warning-subtle-foreground);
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

.status.off {
  color: var(--color-text-3);
}

.status.off .dot {
  background: var(--color-neutral-400);
}

.option-model-name {
  margin-left: auto;
  color: var(--color-text-3);
  font-size: 12px;
}

.form-tip {
  width: 100%;
  font-size: 12px;
  color: var(--color-text-3);
  line-height: 1.5;
}

.form-inline {
  display: flex;
  align-items: center;
  width: 100%;
}

.form-suffix {
  margin-left: var(--space-2);
  font-size: 12px;
  color: var(--color-text-3);
}

.form-counter {
  margin-top: 4px;
  color: var(--color-text-3);
  font-size: 12px;
  text-align: right;
}
</style>
