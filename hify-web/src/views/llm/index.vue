<template>
  <PageHeader>
    <template #actions>
      <el-button type="primary" @click="openCreate">添加提供商</el-button>
    </template>
  </PageHeader>

  <div class="card">
    <!-- 搜索 / 筛选栏 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索名称"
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
      <template #keyHint="{ row }">
        <code class="key-hint">{{ row.keyHint || '—' }}</code>
      </template>
      <template #status="{ row }">
        <el-tag :type="row.status === 'ENABLED' ? 'success' : 'info'" effect="light">
          {{ row.status === 'ENABLED' ? '启用' : '停用' }}
        </el-tag>
      </template>
      <template #actions="{ row }">
        <el-button link type="primary" @click="openModels(row)">模型</el-button>
        <el-button link type="primary" :loading="testingId === row.id" @click="handleTest(row)">
          测试连接
        </el-button>
        <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
        <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
      </template>
    </HifyTable>
  </div>

  <!-- 新建 / 编辑提供商弹窗 -->
  <HifyFormDialog
    ref="dlgRef"
    v-model="dlgVisible"
    :title="editingId ? '编辑提供商' : '添加提供商'"
    :rules="formRules"
    :on-submit="onSubmit"
  >
    <template #default="{ model, isEdit }">
      <el-form-item label="名称" prop="name">
        <el-input v-model="model.name" placeholder="如 DeepSeek / 阿里百炼 / Moonshot" maxlength="128" />
      </el-form-item>
      <el-form-item label="接口地址" prop="baseUrl">
        <el-input v-model="model.baseUrl" placeholder="https://api.deepseek.com/v1" maxlength="512" />
        <div class="field-tip">
          主流端点：
          <el-link
            v-for="p in PROVIDER_PRESETS"
            :key="p.baseUrl"
            type="primary"
            :underline="false"
            class="preset-link"
            @click="model.baseUrl = p.baseUrl"
          >
            {{ p.name }}
          </el-link>
        </div>
      </el-form-item>
      <el-form-item label="API Key" prop="apiKey">
        <el-input
          v-model="model.apiKey"
          type="password"
          show-password
          :placeholder="isEdit ? '留空则不修改' : 'sk-...'"
        />
      </el-form-item>
    </template>
  </HifyFormDialog>

  <!--
    模型管理弹窗。

    destroy-on-close + HifyTable 上的 :key 都是必需的：el-dialog 默认不销毁内容，
    里面 HifyTable 只在首次打开时 onMounted 拉一次数据；换一个提供商再打开时它只是被重新显示，
    不会再请求，于是永远显示第一个提供商的模型。:key 换 id 强制重建（确定性），
    destroy-on-close 顺带清掉关闭动画期间重开的边界情况。同 knowledge 的 SegmentDrawer。
  -->
  <el-dialog
    v-model="modelsVisible"
    :title="`模型管理 - ${modelsProvider?.name ?? ''}`"
    width="900px"
    align-center
    destroy-on-close
  >
    <div class="toolbar">
      <el-input
        v-model="modelKeyword"
        placeholder="搜索展示名 / 调用名"
        clearable
        class="toolbar-keyword"
        @keyup.enter="handleModelSearch"
        @clear="handleModelSearch"
      />
      <el-select v-model="modelTypeFilter" placeholder="全部类型" clearable class="toolbar-type">
        <el-option value="CHAT" label="对话" />
        <el-option value="EMBEDDING" label="向量" />
      </el-select>
      <el-button @click="handleModelSearch">搜索</el-button>
      <el-button type="primary" @click="openModelCreate">添加模型</el-button>
    </div>
    <HifyTable
      ref="modelTableRef"
      :key="modelsProvider?.id"
      :columns="modelColumns"
      :api="fetchModelPage"
      :show-pagination="false"
    >
      <template #modelType="{ row }">
        <el-tag :type="row.modelType === 'CHAT' ? 'primary' : 'warning'" effect="light">
          {{ MODEL_TYPE_LABEL[row.modelType as ModelType] }}
        </el-tag>
      </template>
      <template #prices="{ row }">
        <span class="price-cell">
          {{ row.inputUnitPrice }} / {{ row.outputUnitPrice }}
          <span class="price-unit">元/百万 token</span>
        </span>
      </template>
      <template #modelActions="{ row }">
        <el-button link type="primary" @click="openModelEdit(row)">编辑</el-button>
        <el-button link type="danger" @click="handleModelDelete(row)">删除</el-button>
      </template>
    </HifyTable>
  </el-dialog>

  <!-- 新建 / 编辑模型弹窗 -->
  <HifyFormDialog
    ref="modelDlgRef"
    v-model="modelDlgVisible"
    :title="editingModelId ? '编辑模型' : '添加模型'"
    :rules="modelFormRules"
    :on-submit="onModelSubmit"
  >
    <template #default="{ model }">
      <el-form-item label="展示名" prop="name">
        <el-input v-model="model.name" placeholder="如「DeepSeek 对话」" maxlength="128" />
      </el-form-item>
      <el-form-item label="调用名" prop="modelName">
        <el-input v-model="model.modelName" placeholder="如 deepseek-chat / text-embedding-v3" maxlength="128" />
      </el-form-item>
      <el-form-item label="类型" prop="modelType">
        <el-select v-model="model.modelType" placeholder="选择类型" style="width: 100%">
          <el-option value="CHAT" label="对话模型" />
          <el-option value="EMBEDDING" label="向量模型（知识库向量化用）" />
        </el-select>
      </el-form-item>
      <el-form-item label="上下文窗口" prop="contextWindow">
        <el-input-number v-model="model.contextWindow" :min="1" :max="10000000" style="width: 100%" />
        <div class="field-tip">token 数，如 65536 / 128000</div>
      </el-form-item>
      <el-form-item label="输入单价" prop="inputUnitPrice">
        <el-input-number v-model="model.inputUnitPrice" :min="0" :step="0.01" style="width: 100%" />
        <div class="field-tip">元/百万 token，与厂商报价单一致（如 2 = 0.000002 元/token）</div>
      </el-form-item>
      <el-form-item label="输出单价" prop="outputUnitPrice">
        <el-input-number v-model="model.outputUnitPrice" :min="0" :step="0.01" style="width: 100%" />
        <div class="field-tip">元/百万 token；向量模型填 0</div>
      </el-form-item>
    </template>
  </HifyFormDialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
import { useConfirm } from '@/composables/useConfirm'
import { notifyError, notifySuccess } from '@/utils/notify'
import {
  MODEL_TYPE_LABEL,
  PROVIDER_PRESETS,
  createModel,
  createProvider,
  deleteModel,
  deleteProvider,
  getModelPage,
  getProviderPage,
  testProviderConnection,
  updateModel,
  updateProvider,
  type LlmModel,
  type ModelPayload,
  type ModelType,
  type Provider,
  type ProviderPayload,
} from '@/api/llm/provider'
import type { PageQuery, PageResult } from '@/types'

const tableRef = ref<HifyTableExpose>()

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

const columns = [
  { label: '名称', prop: 'name', minWidth: 140 },
  { label: '接口地址', prop: 'baseUrl', minWidth: 260 },
  { label: 'Key', prop: 'keyHint', slot: 'keyHint', minWidth: 130 },
  { label: '模型数', prop: 'modelCount', width: 80 },
  { label: '状态', prop: 'status', slot: 'status', width: 80 },
  { label: '创建时间', prop: 'createTime', width: 170 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 230 },
]

// 搜索 / 筛选
const keyword = ref('')
const statusFilter = ref<'' | 'ENABLED' | 'DISABLED'>('')

function fetchPage(params: PageQuery): Promise<PageResult<Provider>> {
  return getProviderPage({
    ...params,
    keyword: keyword.value || undefined,
    status: statusFilter.value || undefined,
  })
}

function handleSearch() {
  tableRef.value?.search()
}

// 提供商 新建 / 编辑
const dlgRef = ref<HifyFormDialogExpose>()

interface HifyFormDialogExpose {
  open: (data?: Record<string, any>) => void
}
const dlgVisible = ref(false)
const editingId = ref<string | null>(null)

const formRules = computed<FormRules>(() => ({
  name: [{ required: true, message: '请输入名称', trigger: 'blur' }],
  baseUrl: [
    { required: true, message: '请输入接口地址', trigger: 'blur' },
    { pattern: /^https?:\/\/.+/, message: '须以 http(s):// 开头', trigger: 'blur' },
  ],
  apiKey: editingId.value
    ? []
    : [{ required: true, message: '请输入 API Key', trigger: 'blur' }],
}))

function openCreate() {
  editingId.value = null
  dlgRef.value?.open()
}

function openEdit(row: Provider) {
  editingId.value = row.id
  dlgRef.value?.open({ name: row.name, baseUrl: row.baseUrl, apiKey: '' })
}

function toPayload(model: Record<string, any>): ProviderPayload {
  return {
    name: model.name,
    baseUrl: model.baseUrl,
    apiKey: model.apiKey || undefined,
  }
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  if (editingId.value) {
    await updateProvider(editingId.value, toPayload(model))
    notifySuccess('保存成功')
  } else {
    await createProvider(toPayload(model))
    notifySuccess('创建成功')
  }
  tableRef.value?.refresh()
}

// 测试连接
const testingId = ref<string | null>(null)

async function handleTest(row: Provider) {
  testingId.value = row.id
  try {
    const result = await testProviderConnection(row.id)
    // probeTarget 说明这次到底测了什么（模型实测 / 列表接口兜底），失败时同样回显
    const probe = result.probeTarget ? `（${result.probeTarget}）` : ''
    if (result.success) {
      notifySuccess(`连接成功${probe}，耗时 ${result.latencyMs}ms`)
    } else {
      notifyError(`连接失败${probe}：${result.errorMessage ?? '未知错误'}`)
    }
  } finally {
    testingId.value = null
  }
}

// 删除
async function handleDelete(row: Provider) {
  const ok = await useConfirm(() => deleteProvider(row.id), {
    message: `确认删除提供商「${row.name}」？名下有模型时将被拒绝`,
  })()
  if (ok) tableRef.value?.refresh()
}

// 模型管理
const modelsVisible = ref(false)
const modelsProvider = ref<Provider | null>(null)
const modelTableRef = ref<HifyTableExpose>()
const modelKeyword = ref('')
const modelTypeFilter = ref<'' | ModelType>('')

const modelColumns = [
  { label: '展示名', prop: 'name', minWidth: 140 },
  { label: '调用名', prop: 'modelName', minWidth: 160 },
  { label: '类型', prop: 'modelType', slot: 'modelType', width: 80 },
  { label: '上下文窗口', prop: 'contextWindow', width: 110 },
  { label: '输入/输出单价', prop: 'prices', slot: 'prices', width: 160 },
  { label: '操作', prop: 'modelActions', slot: 'modelActions', width: 120 },
]

function openModels(row: Provider) {
  modelsProvider.value = row
  modelKeyword.value = ''
  modelTypeFilter.value = ''
  modelsVisible.value = true
}

function fetchModelPage(params: PageQuery): Promise<PageResult<LlmModel>> {
  return getModelPage({
    ...params,
    providerId: modelsProvider.value!.id,
    keyword: modelKeyword.value || undefined,
    modelType: modelTypeFilter.value || undefined,
  })
}

function handleModelSearch() {
  modelTableRef.value?.search()
}

// 模型 新建 / 编辑
const modelDlgRef = ref<HifyFormDialogExpose>()
const modelDlgVisible = ref(false)
const editingModelId = ref<string | null>(null)

const modelFormRules: FormRules = {
  name: [{ required: true, message: '请输入展示名', trigger: 'blur' }],
  modelName: [{ required: true, message: '请输入调用名', trigger: 'blur' }],
  modelType: [{ required: true, message: '请选择类型', trigger: 'change' }],
  inputUnitPrice: [{ required: true, message: '请输入输入单价', trigger: 'blur' }],
  outputUnitPrice: [{ required: true, message: '请输入输出单价', trigger: 'blur' }],
}

function openModelCreate() {
  editingModelId.value = null
  modelDlgRef.value?.open({ modelType: 'CHAT', inputUnitPrice: 0, outputUnitPrice: 0 })
}

function openModelEdit(row: LlmModel) {
  editingModelId.value = row.id
  modelDlgRef.value?.open({ ...row })
}

function toModelPayload(model: Record<string, any>): ModelPayload {
  return {
    name: model.name,
    modelName: model.modelName,
    modelType: model.modelType,
    contextWindow: model.contextWindow ?? undefined,
    inputUnitPrice: model.inputUnitPrice ?? 0,
    outputUnitPrice: model.outputUnitPrice ?? 0,
  }
}

async function onModelSubmit(model: Record<string, any>): Promise<void> {
  if (editingModelId.value) {
    await updateModel(editingModelId.value, toModelPayload(model))
    notifySuccess('保存成功')
  } else {
    await createModel(modelsProvider.value!.id, toModelPayload(model))
    notifySuccess('创建成功')
  }
  modelTableRef.value?.refresh()
  tableRef.value?.refresh()
}

async function handleModelDelete(row: LlmModel) {
  const ok = await useConfirm(() => deleteModel(row.id), {
    message: `确认删除模型「${row.name}」？`,
  })()
  if (ok) {
    modelTableRef.value?.refresh()
    tableRef.value?.refresh()
  }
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

.toolbar-type {
  width: 140px;
}

.key-hint {
  font-family: var(--font-mono, monospace);
  font-size: 13px;
}

.field-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.5;
  margin-top: 4px;
}

.preset-link {
  font-size: 12px;
  margin-right: var(--space-2);
}

.price-cell {
  font-variant-numeric: tabular-nums;
}

.price-unit {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-left: 4px;
}
</style>
