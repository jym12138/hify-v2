<template>
  <PageHeader>
    <template #actions>
      <el-button type="primary" @click="openCreate">新建知识库</el-button>
    </template>
  </PageHeader>

  <div class="card">
    <!-- 搜索 / 筛选栏 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索知识库名称"
        clearable
        class="toolbar-keyword"
        @keyup.enter="handleSearch"
        @clear="handleSearch"
      />
      <el-select v-model="statusFilter" placeholder="全部状态" clearable class="toolbar-status">
        <el-option value="ENABLED" label="启用" />
        <el-option value="DISABLED" label="停用" />
      </el-select>
      <el-button @click="handleSearch">搜索</el-button>
    </div>

    <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
      <template #embeddingModel="{ row }">
        <el-tag v-if="modelName(row.embeddingModelId)" size="small" type="info">
          {{ modelName(row.embeddingModelId) }}
        </el-tag>
        <span v-else class="text-warning">未配置</span>
      </template>
      <template #chunk="{ row }">
        <span class="text-secondary">{{ row.chunkSize }} / {{ row.chunkOverlap }}</span>
      </template>
      <template #retrieval="{ row }">
        <span class="text-secondary">Top {{ row.topK }} · ≥ {{ row.threshold }}</span>
      </template>
      <template #status="{ row }">
        <el-tag size="small" :type="row.status === 'ENABLED' ? 'success' : 'info'">
          {{ row.status === 'ENABLED' ? '启用' : '停用' }}
        </el-tag>
      </template>
      <template #actions="{ row }">
        <el-button link type="primary" @click="goDocuments(row)">文档</el-button>
        <el-button link type="primary" @click="openRetrieval(row)">检索测试</el-button>
        <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
        <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
      </template>
    </HifyTable>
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
      <el-form-item label="名称" prop="name">
        <el-input v-model="model.name" placeholder="如「产品使用手册」" maxlength="64" />
      </el-form-item>
      <el-form-item label="描述" prop="description">
        <el-input
          v-model="model.description"
          type="textarea"
          :rows="2"
          maxlength="512"
          show-word-limit
        />
      </el-form-item>
      <el-form-item label="向量模型" prop="embeddingModelId">
        <el-select
          v-model="model.embeddingModelId"
          placeholder="选择启用的向量化模型"
          filterable
          style="width: 100%"
        >
          <el-option v-for="m in modelOptions" :key="m.id" :value="m.id" :label="m.name">
            <span>{{ m.name }}</span>
            <span class="option-model-name">{{ m.modelName }}</span>
          </el-option>
        </el-select>
        <div v-if="!modelOptions.length" class="form-tip">
          暂无启用的向量化模型，请先到「模型接入」新增 EMBEDDING 类型模型
        </div>
        <div v-else-if="editingId" class="form-tip">
          更换向量模型后，已有文档需逐个「重新解析」才会按新模型向量化
        </div>
      </el-form-item>
      <el-form-item label="分段长度" prop="chunkSize">
        <el-input-number v-model="model.chunkSize" :min="100" :max="4000" :step="100" />
        <span class="form-suffix">token（估算）</span>
      </el-form-item>
      <el-form-item label="分段重叠" prop="chunkOverlap">
        <el-input-number v-model="model.chunkOverlap" :min="0" :max="1000" :step="50" />
        <span class="form-suffix">token，需小于分段长度</span>
      </el-form-item>
      <el-form-item label="检索 Top-K" prop="topK">
        <el-input-number v-model="model.topK" :min="1" :max="20" />
        <span class="form-suffix">每次检索召回的分段数</span>
      </el-form-item>
      <el-form-item label="相似度阈值" prop="threshold">
        <el-input-number v-model="model.threshold" :min="0" :max="1" :step="0.05" :precision="2" />
        <span class="form-suffix">低于该分数的命中会被丢弃</span>
      </el-form-item>
    </template>
  </HifyFormDialog>

  <!-- 检索测试 -->
  <RetrievalTestDialog v-model="retrievalVisible" :kb="retrievalKb" />
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import type { FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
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
  { label: '名称', prop: 'name', minWidth: 180 },
  { label: '描述', prop: 'description', minWidth: 200 },
  { label: '向量模型', prop: 'embeddingModelId', slot: 'embeddingModel', minWidth: 150 },
  { label: '分段长度/重叠', prop: 'chunkSize', slot: 'chunk', width: 140 },
  { label: '检索参数', prop: 'topK', slot: 'retrieval', width: 140 },
  { label: '状态', prop: 'status', slot: 'status', width: 80 },
  { label: '创建时间', prop: 'createTime', width: 170 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 230 },
]

// 搜索 / 筛选
const keyword = ref('')
const statusFilter = ref<KnowledgeBase['status'] | ''>('')

function fetchPage(params: PageQuery): Promise<PageResult<KnowledgeBase>> {
  const query: KnowledgeBaseQuery = {
    ...params,
    keyword: keyword.value || undefined,
    status: statusFilter.value || undefined,
  }
  return getKnowledgeBasePage(query)
}

function handleSearch() {
  tableRef.value?.search()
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
  // 带默认值打开（HifyFormDialog 不传 data 时表单为空对象，el-input-number 会拿不到初值）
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
  // 列表出参已含全部可编辑字段，直接用行数据回显；description 为 null 时转空串，避免 el-input 收到 null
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
  width: 160px;
}

.text-secondary {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.text-warning {
  color: var(--el-color-warning);
  font-size: 13px;
}

.option-model-name {
  float: right;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.form-tip {
  width: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.5;
}

.form-suffix {
  margin-left: var(--space-2);
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
