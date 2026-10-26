<template>
  <div class="page">
    <PageHeader>
      <template #actions>
        <Button @click="openCreate">新建应用</Button>
      </template>
    </PageHeader>

    <div class="panel page-panel">
      <!-- 搜索 / 筛选栏 -->
      <div class="toolbar">
        <div class="toolbar-keyword">
          <Search class="toolbar-search-icon" />
          <Input
            v-model="keyword"
            placeholder="搜索名称 / 编码"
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
        <template #app="{ row }">
          <div class="app-cell">
            <span class="app-name">{{ row.name }}</span>
            <code class="app-code">{{ row.appCode }}</code>
          </div>
        </template>
        <template #appType="{ row }">
          <span class="app-type">
            <Workflow v-if="row.appType === 'WORKFLOW'" class="size-3.5" />
            <MessageCircle v-else class="size-3.5" />
            {{ APP_TYPE_LABEL[row.appType as AppType] ?? row.appType }}
          </span>
        </template>
        <template #model="{ row }">
          <span v-if="row.appType === 'WORKFLOW'" class="muted">—</span>
          <span v-else-if="row.modelName" class="mono-text">{{ row.modelName }}</span>
          <span v-else class="muted">未配置</span>
        </template>
        <template #kb="{ row }">
          <span v-if="row.appType === 'WORKFLOW'" class="muted">—</span>
          <span v-else-if="row.kbIds?.length" :title="kbNames(row.kbIds)" class="truncate-cell">
            {{ kbNames(row.kbIds) }}
          </span>
          <span v-else class="muted">未绑定</span>
        </template>
        <template #workflow="{ row }">
          <span v-if="row.appType !== 'WORKFLOW'" class="muted">—</span>
          <span v-else-if="workflowName(row.wfDefinitionId)" class="truncate-cell">
            {{ workflowName(row.wfDefinitionId) }}
          </span>
          <span v-else class="unbound">未绑定</span>
        </template>
        <template #status="{ row }">
          <Switch
            :model-value="row.status === 'ENABLED'"
            @update:model-value="(v: boolean) => handleToggle(row, v)"
          />
        </template>
        <template #createTime="{ row }">
          <span class="mono-text">{{ formatCreated(row.createTime) }}</span>
        </template>
        <template #actions="{ row }">
          <div class="row-actions">
            <Button variant="ghost" size="sm" class="h-7 px-2" @click="openEdit(row)">编辑</Button>
            <DropdownMenu>
              <DropdownMenuTrigger as-child>
                <Button variant="ghost" size="icon-sm" aria-label="更多操作">
                  <MoreHorizontalIcon class="size-4" />
                </Button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end" class="w-32">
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
    :title="editingId ? '编辑应用' : '新建应用'"
    :rules="formRules"
    :on-submit="onSubmit"
  >
    <template #default="{ model }">
      <HifyFormItem label="应用编码" prop="appCode">
        <Input
          v-model="model.appCode"
          :disabled="!!editingId"
          placeholder="字母开头，字母/数字/中划线，创建后不可改"
          maxlength="64"
        />
      </HifyFormItem>
      <HifyFormItem label="应用名称" prop="name">
        <Input v-model="model.name" placeholder="如「HR 问答助手」" maxlength="64" />
      </HifyFormItem>
      <HifyFormItem label="描述" prop="description">
        <Textarea v-model="model.description" class="min-h-[56px]" maxlength="512" />
        <div class="form-counter">{{ (model.description || '').length }} / 512</div>
      </HifyFormItem>
      <HifyFormItem label="应用类型" prop="appType">
        <div class="segmented">
          <Button
            type="button"
            size="sm"
            :variant="model.appType === 'CHAT' ? 'default' : 'outline'"
            :disabled="!!editingId"
            @click="model.appType = 'CHAT'"
          >
            对话型
          </Button>
          <Button
            type="button"
            size="sm"
            :variant="model.appType === 'WORKFLOW' ? 'default' : 'outline'"
            :disabled="!!editingId"
            @click="model.appType = 'WORKFLOW'"
          >
            工作流型
          </Button>
        </div>
        <div class="form-tip">
          {{
            editingId
              ? '应用类型创建后不可改（改类型等于换一个应用）'
              : '对话型 = 绑模型 + 知识库，直接问答；工作流型 = 绑一个工作流，发消息触发一次运行'
          }}
        </div>
      </HifyFormItem>
      <template v-if="model.appType === 'WORKFLOW'">
        <HifyFormItem label="绑定工作流" prop="wfDefinitionId">
          <Select
            :model-value="model.wfDefinitionId || 'NONE'"
            @update:model-value="(v) => (model.wfDefinitionId = v === 'NONE' ? '' : String(v))"
          >
            <SelectTrigger class="w-full">
              <SelectValue placeholder="选择工作流（可空，发消息时会提示未绑定）" />
            </SelectTrigger>
            <SelectContent position="popper">
              <SelectItem value="NONE">不绑定（发消息时会提示未绑定）</SelectItem>
              <SelectItem v-for="wf in workflowOptions" :key="wf.id" :value="wf.id">
                <span class="truncate">{{ wf.name }}</span>
                <Badge :variant="wfBadgeVariant(wf.status)" class="ml-auto">
                  {{ DEFINITION_STATUS_LABEL[wf.status] }}
                </Badge>
              </SelectItem>
            </SelectContent>
          </Select>
          <div class="form-tip">
            只有<strong>已发布</strong>的工作流能用于对话；草稿可在工作流画布上点「运行」调试
          </div>
        </HifyFormItem>
      </template>
      <template v-else>
        <HifyFormItem label="对话模型" prop="modelId">
          <Select
            :model-value="model.modelId || 'NONE'"
            @update:model-value="(v) => (model.modelId = v === 'NONE' ? '' : String(v))"
          >
            <SelectTrigger class="w-full">
              <SelectValue placeholder="选择启用的对话模型（可空）" />
            </SelectTrigger>
            <SelectContent position="popper">
              <SelectItem value="NONE">不选择</SelectItem>
              <SelectItem v-for="m in modelOptions" :key="m.id" :value="m.id">
                <span>{{ m.name }}</span>
                <span class="option-model-name">{{ m.modelName }}</span>
              </SelectItem>
            </SelectContent>
          </Select>
          <div v-if="!modelOptions.length" class="form-tip">
            暂无启用的对话模型，请先到「模型接入」配置
          </div>
        </HifyFormItem>
        <HifyFormItem label="知识库" prop="kbIds">
          <HifyMultiSelect
            :model-value="model.kbIds ?? []"
            :options="kbSelectOptions"
            placeholder="选择知识库（可空，空 = 不启用 RAG）"
            @update:model-value="(value) => (model.kbIds = value)"
          />
          <div class="form-tip">
            绑定的知识库会在对话时先检索，命中内容作为资料拼进提示词并返回引用；未绑定则走普通对话
          </div>
        </HifyFormItem>
        <HifyFormItem label="提示词模板" prop="promptTemplate">
          <Textarea
            v-model="model.promptTemplate"
            class="min-h-[140px]"
            maxlength="8000"
            placeholder="系统提示词，对话时拼装在消息前；可空"
          />
          <div class="form-counter">{{ (model.promptTemplate || '').length }} / 8000</div>
        </HifyFormItem>
      </template>
    </template>
  </HifyFormDialog>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import type { FormRules } from '@/components/hify-form/context'
import { MessageCircle, MoreHorizontalIcon, Search, Trash2, Workflow, X } from '@lucide/vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Switch } from '@/components/ui/switch'
import { Textarea } from '@/components/ui/textarea'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
import HifyFormItem from '@/components/hify-form/HifyFormItem.vue'
import HifyMultiSelect from '@/components/hify-form/HifyMultiSelect.vue'
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess } from '@/utils/notify'
import {
  APP_TYPE_LABEL,
  changeAppStatus,
  createApp,
  deleteApp,
  getAppDetail,
  getAppPage,
  getChatModelOptions,
  updateApp,
  type App,
  type AppType,
  type ChatModelOption,
} from '@/api/system/app'
import { getKnowledgeBasePage, type KnowledgeBase } from '@/api/knowledge'
import {
  DEFINITION_STATUS_LABEL,
  getWorkflowDefinitionPage,
  type WorkflowDefinition,
} from '@/api/workflow'
import type { PageQuery, PageResult } from '@/types'

const tableRef = ref<HifyTableExpose>()

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

const columns = [
  { label: '应用', prop: 'name', slot: 'app', minWidth: 220 },
  { label: '类型', prop: 'appType', slot: 'appType', width: 104 },
  { label: '对话模型', prop: 'modelId', slot: 'model', minWidth: 132 },
  { label: '知识库', prop: 'kbIds', slot: 'kb', minWidth: 168 },
  { label: '绑定工作流', prop: 'wfDefinitionId', slot: 'workflow', minWidth: 176 },
  { label: '状态', prop: 'status', slot: 'status', width: 76 },
  { label: '创建', prop: 'createTime', slot: 'createTime', width: 112 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 96 },
]

// 搜索 / 筛选
const keyword = ref('')
const statusFilter = ref<App['status'] | 'ALL'>('ALL')

function fetchPage(params: PageQuery): Promise<PageResult<App>> {
  return getAppPage({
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

// 状态下拉改了立即筛选，不再需要单独的「搜索」按钮
watch(statusFilter, handleSearch)

// 对话模型下拉（llm 模块：启用中的 CHAT 模型）
const modelOptions = ref<ChatModelOption[]>([])

// 知识库下拉（knowledge 模块：启用中的知识库）+ id → 名称映射（列表列展示用）
const kbOptions = ref<KnowledgeBase[]>([])
const kbNameMap = computed(() => new Map(kbOptions.value.map((kb) => [kb.id, kb.name])))
const kbSelectOptions = computed(() =>
  kbOptions.value.map((kb) => ({ value: kb.id, label: kb.name })),
)

function kbName(id: string): string {
  return kbNameMap.value.get(id) ?? `已删除(${id})`
}

function kbNames(ids: string[]): string {
  return ids.map(kbName).join('、')
}

// 列表里只保留到分钟，完整时间交给 title
function formatCreated(value?: string): string {
  if (!value) return '—'
  return value.slice(0, 16).replace('T', ' ').slice(5)
}

// 工作流下拉（workflow 模块：所有定义，含草稿——草稿也要能绑，只是不能用于对话）+ id → 名称映射
const workflowOptions = ref<WorkflowDefinition[]>([])
const workflowNameMap = computed(() => new Map(workflowOptions.value.map((wf) => [wf.id, wf.name])))

function workflowName(id?: string): string {
  if (!id) return ''
  return workflowNameMap.value.get(id) ?? `已删除(${id})`
}

function wfBadgeVariant(status: WorkflowDefinition['status']): 'success' | 'secondary' {
  return status === 'PUBLISHED' ? 'success' : 'secondary'
}

onMounted(async () => {
  try {
    const result = await getChatModelOptions()
    modelOptions.value = result.list
  } catch {
    // 下拉加载失败不阻塞页面，表单中展示空态提示
  }
  try {
    const result = await getKnowledgeBasePage({ page: 1, pageSize: 100, status: 'ENABLED' })
    kbOptions.value = result.list
  } catch {
    // 同上：知识库列表拉取失败不影响应用管理主流程
  }
  try {
    const result = await getWorkflowDefinitionPage({ page: 1, pageSize: 100 })
    workflowOptions.value = result.list
  } catch {
    // 同上：工作流列表拉取失败不影响应用管理主流程
  }
})

// 新建 / 编辑弹窗
const dlgRef = ref<HifyFormDialogExpose>()

interface HifyFormDialogExpose {
  open: (data?: Record<string, any>) => void
}
const dlgVisible = ref(false)
const editingId = ref<string | null>(null)

const formRules = computed<FormRules>(() => ({
  appCode: [
    { required: true, message: '请输入应用编码', trigger: 'blur' },
    {
      pattern: /^[a-zA-Z][a-zA-Z0-9-]{1,63}$/,
      message: '字母开头，仅含字母/数字/中划线，2-64 位',
      trigger: 'blur',
    },
  ],
  name: [
    { required: true, message: '请输入应用名称', trigger: 'blur' },
    { max: 64, message: '应用名称最长 64 字符', trigger: 'blur' },
  ],
}))

function openCreate() {
  editingId.value = null
  dlgRef.value?.open({ appType: 'CHAT' })
}

async function openEdit(row: App) {
  editingId.value = row.id
  // 详情回显 promptTemplate 与 kbIds（后端更新为全量语义，字段必须完整带回，否则会被清空）
  const detail = await getAppDetail(row.id)
  dlgRef.value?.open({
    appCode: detail.appCode,
    name: detail.name,
    description: detail.description ?? '',
    appType: detail.appType,
    modelId: detail.modelId || '',
    kbIds: detail.kbIds ?? [],
    promptTemplate: detail.promptTemplate ?? '',
    wfDefinitionId: detail.wfDefinitionId || '',
  })
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  // 工作流型应用不涉及模型/知识库/提示词：更新是全量语义，不显式清空会把上一次的配置留着，
  // 让「这个应用到底走哪条链路」变得看不出来
  const isWorkflow = model.appType === 'WORKFLOW'
  const kbIds: string[] = isWorkflow ? [] : (model.kbIds ?? [])
  if (editingId.value) {
    await updateApp(editingId.value, {
      name: model.name,
      description: model.description || undefined,
      modelId: isWorkflow ? undefined : model.modelId || undefined,
      promptTemplate: isWorkflow ? undefined : model.promptTemplate || undefined,
      kbIds,
      wfDefinitionId: isWorkflow ? model.wfDefinitionId || undefined : undefined,
    })
    notifySuccess('保存成功')
    tableRef.value?.refresh()
    return
  }
  await createApp({
    appCode: model.appCode,
    name: model.name,
    description: model.description || undefined,
    appType: model.appType as AppType,
    modelId: isWorkflow ? undefined : model.modelId || undefined,
    promptTemplate: isWorkflow ? undefined : model.promptTemplate || undefined,
    kbIds,
    wfDefinitionId: isWorkflow ? model.wfDefinitionId || undefined : undefined,
  })
  notifySuccess('创建成功')
  tableRef.value?.refresh()
}

// 启用 / 停用
async function handleToggle(row: App, value: boolean | string | number) {
  const target: App['status'] = value ? 'ENABLED' : 'DISABLED'
  await changeAppStatus(row.id, target)
  notifySuccess(target === 'ENABLED' ? '已启用' : '已停用')
  tableRef.value?.refresh()
}

// 删除
async function handleDelete(row: App) {
  const ok = await useConfirm(() => deleteApp(row.id), {
    message: `确认删除应用「${row.name}」？删除后可通过相同编码重建`,
  })()
  if (ok) tableRef.value?.refresh()
}
</script>

<style scoped>
/* 页面撑满内容区：表格卡片占满剩余高度，分页贴底 */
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

.row-actions {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  margin-left: calc(-1 * var(--space-2));
}

/* 应用名 + 编码两行，编码等宽弱化 */
.app-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.app-name {
  font-size: 13.5px;
  font-weight: 550;
  line-height: 1.3;
  color: var(--color-text-1);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.app-code {
  font-family: var(--font-mono, monospace);
  font-size: 10.5px;
  letter-spacing: -0.01em;
  line-height: 1.3;
  color: var(--color-text-3);
}

/* 类型用图标 + 文字，颜色交给状态，不给类型上色 */
.app-type {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--color-neutral-700);
  white-space: nowrap;
}

.app-type svg {
  color: var(--color-text-3);
}

.muted {
  font-size: 12.5px;
  color: var(--color-text-3);
}

.mono-text {
  font-family: var(--font-mono, monospace);
  font-size: 11.5px;
  color: var(--color-text-2);
}

.truncate-cell {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.unbound {
  font-size: 12.5px;
  color: var(--color-warning-subtle-foreground);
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

.form-counter {
  margin-top: 4px;
  color: var(--color-text-4);
  font-size: 12px;
  text-align: right;
}

.segmented {
  display: flex;
  gap: var(--space-2);
}

</style>
