<template>
  <div class="page">
    <PageHeader>
      <template #actions>
        <Button @click="openCreate">添加提供商</Button>
      </template>
    </PageHeader>

    <div class="panel page-panel">
    <!-- 搜索 / 筛选栏 -->
    <div class="toolbar">
      <div class="toolbar-keyword">
        <Search class="toolbar-search-icon" />
        <Input
          v-model="keyword"
          placeholder="搜索名称"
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
        <template #baseUrl="{ row }">
          <span class="mono-text cell-truncate" :title="row.baseUrl">{{ row.baseUrl }}</span>
        </template>
        <template #keyHint="{ row }">
          <span class="mono-text">{{ row.keyHint || '—' }}</span>
        </template>
        <template #modelCount="{ row }">
          <span class="cell-text">{{ row.modelCount ?? 0 }} 个</span>
        </template>
        <template #status="{ row }">
          <span class="status" :class="{ off: row.status !== 'ENABLED' }">
            <span class="dot"></span>
            {{ row.status === 'ENABLED' ? '启用' : '停用' }}
          </span>
        </template>
        <template #createTime="{ row }">
          <span class="mono-text">{{ formatTime(row.createTime) }}</span>
        </template>
        <template #actions="{ row }">
          <div class="row-actions">
            <Button variant="ghost" size="sm" class="h-7 px-2" @click="openModels(row)">
              模型
            </Button>
            <DropdownMenu>
              <DropdownMenuTrigger as-child>
                <Button variant="ghost" size="icon-sm" aria-label="更多操作">
                  <Loader2 v-if="testingId === row.id" class="size-4 animate-spin" />
                  <MoreHorizontalIcon v-else class="size-4" />
                </Button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end" class="w-40">
                <DropdownMenuItem
                  :disabled="testingId === row.id"
                  @select="handleTest(row)"
                >
                  测试连接
                </DropdownMenuItem>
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

  <!-- 新建 / 编辑提供商弹窗 -->
  <HifyFormDialog
    ref="dlgRef"
    v-model="dlgVisible"
    :title="editingId ? '编辑提供商' : '添加提供商'"
    :rules="formRules"
    :on-submit="onSubmit"
  >
    <template #default="{ model, isEdit }">
      <HifyFormItem label="名称" prop="name">
        <Input v-model="model.name" placeholder="如 DeepSeek / 阿里百炼 / Moonshot" maxlength="128" />
      </HifyFormItem>
      <HifyFormItem label="接口地址" prop="baseUrl">
        <Input v-model="model.baseUrl" placeholder="https://api.deepseek.com/v1" maxlength="512" />
        <div class="field-tip">
          主流端点：
          <Button
            v-for="p in PROVIDER_PRESETS"
            :key="p.baseUrl"
            type="button"
            variant="link"
            size="sm"
            class="preset-link"
            @click="model.baseUrl = p.baseUrl"
          >
            {{ p.name }}
          </Button>
        </div>
      </HifyFormItem>
      <HifyFormItem label="API Key" prop="apiKey">
        <Input
          v-model="model.apiKey"
          type="password"
          :placeholder="isEdit ? '留空则不修改' : 'sk-...'"
        />
      </HifyFormItem>
    </template>
  </HifyFormDialog>

  <!--
    模型管理弹窗。

    Reka 的 Dialog 关闭即卸载内容，HifyTable 每次打开都会重新挂载拉数据；
    :key 仍保留（换提供商时强制重建），避免以后改成 forceMount 时又踩回「永远显示第一个提供商的模型」。
  -->
  <Dialog v-model:open="modelsVisible">
    <DialogContent
      class="flex max-h-[calc(100vh-4rem)] w-[900px] max-w-[calc(100vw-2rem)] flex-col overflow-hidden sm:max-w-[900px]"
    >
      <DialogHeader class="shrink-0">
        <DialogTitle>模型管理 - {{ modelsProvider?.name ?? '' }}</DialogTitle>
        <DialogDescription class="sr-only">模型管理</DialogDescription>
      </DialogHeader>

      <div class="models-body">
        <div class="toolbar">
          <div class="toolbar-keyword">
            <Search class="toolbar-search-icon" />
            <Input
              v-model="modelKeyword"
              placeholder="搜索展示名 / 调用名"
              class="h-8 pl-8 pr-8"
              @keyup.enter="handleModelSearch"
            />
            <button
              v-if="modelKeyword"
              type="button"
              class="toolbar-clear"
              aria-label="清空搜索"
              @click="clearModelKeyword"
            >
              <X class="size-3.5" />
            </button>
          </div>

          <Select v-model="modelTypeFilter">
            <SelectTrigger class="toolbar-type">
              <SelectValue placeholder="全部类型" />
            </SelectTrigger>
            <SelectContent position="popper">
              <SelectItem value="ALL">全部类型</SelectItem>
              <SelectItem value="CHAT">对话</SelectItem>
              <SelectItem value="EMBEDDING">向量</SelectItem>
            </SelectContent>
          </Select>

          <Button class="ml-auto" @click="openModelCreate">添加模型</Button>
        </div>

        <HifyTable
          ref="modelTableRef"
          :key="modelsProvider?.id"
          :columns="modelColumns"
          :api="fetchModelPage"
          :show-pagination="false"
        >
          <template #modelName="{ row }">
            <span class="mono-text">{{ row.modelName }}</span>
          </template>
          <template #modelType="{ row }">
            <span class="cell-text">{{ MODEL_TYPE_LABEL[row.modelType as ModelType] }}</span>
          </template>
          <template #contextWindow="{ row }">
            <span class="mono-text">{{ row.contextWindow ?? '—' }}</span>
          </template>
          <template #prices="{ row }">
            <span class="price-cell mono-text">
              {{ row.inputUnitPrice }} / {{ row.outputUnitPrice }}
              <span class="price-unit">元/百万 token</span>
            </span>
          </template>
          <template #modelActions="{ row }">
            <div class="row-actions">
              <Button variant="ghost" size="sm" class="h-7 px-2" @click="openModelEdit(row)">
                编辑
              </Button>
              <DropdownMenu>
                <DropdownMenuTrigger as-child>
                  <Button variant="ghost" size="icon-sm" aria-label="更多操作">
                    <MoreHorizontalIcon class="size-4" />
                  </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end" class="w-32">
                  <DropdownMenuItem variant="destructive" @select="handleModelDelete(row)">
                    <Trash2 class="size-4" />
                    删除
                  </DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenu>
            </div>
          </template>
        </HifyTable>
      </div>
    </DialogContent>
  </Dialog>

  <!-- 新建 / 编辑模型弹窗 -->
  <HifyFormDialog
    ref="modelDlgRef"
    v-model="modelDlgVisible"
    :title="editingModelId ? '编辑模型' : '添加模型'"
    :rules="modelFormRules"
    :on-submit="onModelSubmit"
  >
    <template #default="{ model }">
      <HifyFormItem label="展示名" prop="name">
        <Input v-model="model.name" placeholder="如「DeepSeek 对话」" maxlength="128" />
      </HifyFormItem>
      <HifyFormItem label="调用名" prop="modelName">
        <Input
          v-model="model.modelName"
          placeholder="如 deepseek-chat / text-embedding-v3"
          maxlength="128"
        />
      </HifyFormItem>
      <HifyFormItem label="类型" prop="modelType">
        <Select v-model="model.modelType">
          <SelectTrigger class="w-full">
            <SelectValue placeholder="选择类型" />
          </SelectTrigger>
          <SelectContent position="popper">
            <SelectItem value="CHAT">对话模型</SelectItem>
            <SelectItem value="EMBEDDING">向量模型（知识库向量化用）</SelectItem>
          </SelectContent>
        </Select>
      </HifyFormItem>
      <HifyFormItem label="上下文窗口" prop="contextWindow">
        <HifyNumberInput
          v-model="model.contextWindow"
          :min="1"
          :max="10000000"
          class="w-full"
        />
        <div class="field-tip">token 数，如 65536 / 128000</div>
      </HifyFormItem>
      <HifyFormItem label="输入单价" prop="inputUnitPrice">
        <HifyNumberInput v-model="model.inputUnitPrice" :min="0" :step="0.01" class="w-full" />
        <div class="field-tip">元/百万 token，与厂商报价单一致（如 2 = 0.000002 元/token）</div>
      </HifyFormItem>
      <HifyFormItem label="输出单价" prop="outputUnitPrice">
        <HifyNumberInput v-model="model.outputUnitPrice" :min="0" :step="0.01" class="w-full" />
        <div class="field-tip">元/百万 token；向量模型填 0</div>
      </HifyFormItem>
    </template>
  </HifyFormDialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Loader2, MoreHorizontalIcon, Search, Trash2, X } from '@lucide/vue'
import type { FormRules } from '@/components/hify-form/context'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
import HifyFormItem from '@/components/hify-form/HifyFormItem.vue'
import HifyNumberInput from '@/components/hify-form/HifyNumberInput.vue'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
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
  { label: '名称', prop: 'name', slot: 'name', minWidth: 150 },
  { label: '接口地址', prop: 'baseUrl', slot: 'baseUrl', minWidth: 240 },
  { label: 'Key', prop: 'keyHint', slot: 'keyHint', minWidth: 120 },
  { label: '模型数', prop: 'modelCount', slot: 'modelCount', width: 76 },
  { label: '状态', prop: 'status', slot: 'status', width: 84 },
  { label: '创建时间', prop: 'createTime', slot: 'createTime', width: 140 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 92 },
]

// 搜索 / 筛选
const keyword = ref('')
const statusFilter = ref<'ALL' | 'ENABLED' | 'DISABLED'>('ALL')

function fetchPage(params: PageQuery): Promise<PageResult<Provider>> {
  return getProviderPage({
    ...params,
    keyword: keyword.value || undefined,
    status: statusFilter.value === 'ALL' ? undefined : statusFilter.value,
  })
}

function handleSearch() {
  tableRef.value?.search()
}

function clearKeyword() {
  keyword.value = ''
  handleSearch()
}

watch(statusFilter, handleSearch)

function formatTime(value?: string): string {
  if (!value) return '—'
  return value.slice(0, 16).replace('T', ' ').slice(5)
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
const modelTypeFilter = ref<'ALL' | ModelType>('ALL')

const modelColumns = [
  { label: '展示名', prop: 'name', minWidth: 130 },
  { label: '调用名', prop: 'modelName', slot: 'modelName', minWidth: 150 },
  { label: '类型', prop: 'modelType', slot: 'modelType', width: 76 },
  { label: '上下文窗口', prop: 'contextWindow', slot: 'contextWindow', width: 100 },
  { label: '输入/输出单价', prop: 'prices', slot: 'prices', width: 180 },
  { label: '操作', prop: 'modelActions', slot: 'modelActions', width: 92 },
]

function openModels(row: Provider) {
  modelsProvider.value = row
  modelKeyword.value = ''
  modelTypeFilter.value = 'ALL'
  modelsVisible.value = true
}

function fetchModelPage(params: PageQuery): Promise<PageResult<LlmModel>> {
  return getModelPage({
    ...params,
    providerId: modelsProvider.value!.id,
    keyword: modelKeyword.value || undefined,
    modelType: modelTypeFilter.value === 'ALL' ? undefined : modelTypeFilter.value,
  })
}

function handleModelSearch() {
  modelTableRef.value?.search()
}

function clearModelKeyword() {
  modelKeyword.value = ''
  handleModelSearch()
}

watch(modelTypeFilter, handleModelSearch)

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

.models-body .toolbar {
  padding-bottom: 0;
  border-bottom: none;
  margin-bottom: var(--spacing-gap);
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
  width: 160px;
}

.toolbar-type {
  width: 140px;
}

.models-body {
  min-height: 0;
  flex: 1;
  overflow-y: auto;
  padding-right: 2px;
}

.cell-strong {
  font-size: 13.5px;
  font-weight: 550;
  color: var(--color-text-1);
}

.cell-text {
  font-size: 12.5px;
  color: var(--color-text-2);
}

.mono-text {
  font-family: var(--font-mono, monospace);
  font-size: 11.5px;
  color: var(--color-text-2);
}

.cell-truncate {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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

.status.off {
  color: var(--color-text-3);
}

.status.off .dot {
  background: var(--color-neutral-400);
}

.field-tip {
  width: 100%;
  font-size: 12px;
  color: var(--color-text-3);
  line-height: 1.5;
  margin-top: 4px;
}

.preset-link {
  height: auto;
  padding: 0;
  font-size: 12px;
  margin-right: var(--space-2);
}

.price-cell {
  font-variant-numeric: tabular-nums;
}

.price-unit {
  color: var(--color-text-3);
  font-size: 12px;
  margin-left: 4px;
}
</style>
