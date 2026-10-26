<template>
  <div class="page">
    <PageHeader>
      <template #actions>
        <Button @click="openCreate">新建工作流</Button>
      </template>
    </PageHeader>

    <div class="panel page-panel">
    <!-- 搜索 / 筛选栏 -->
    <div class="toolbar">
      <Select v-model="appFilter">
        <SelectTrigger class="toolbar-app">
          <SelectValue placeholder="全部应用" />
        </SelectTrigger>
        <SelectContent position="popper">
          <SelectItem value="ALL">全部应用</SelectItem>
          <SelectItem v-for="app in apps" :key="app.id" :value="app.id">
            {{ app.name }}
          </SelectItem>
        </SelectContent>
      </Select>

      <div class="toolbar-keyword">
        <Search class="toolbar-search-icon" />
        <Input
          v-model="keyword"
          placeholder="搜索工作流名称"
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
            v-for="(label, value) in DEFINITION_STATUS_LABEL"
            :key="value"
            :value="value"
          >
            {{ label }}
          </SelectItem>
        </SelectContent>
      </Select>
    </div>

      <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
        <template #name="{ row }">
          <span class="cell-strong">{{ row.name }}</span>
        </template>
        <template #appName="{ row }">
          <span v-if="appName(row.appId)" class="cell-text">{{ appName(row.appId) }}</span>
          <span v-else class="unbound">应用已删除</span>
        </template>
        <template #version="{ row }">
          <span class="mono-text">v{{ row.version }}</span>
        </template>
        <template #status="{ row }">
          <span class="status" :class="{ draft: row.status !== 'PUBLISHED' }">
            <span class="dot"></span>
            {{ DEFINITION_STATUS_LABEL[row.status as WorkflowDefinitionStatus] || row.status }}
          </span>
        </template>
        <template #updateTime="{ row }">
          <span class="mono-text">{{ formatTime(row.updateTime) }}</span>
        </template>
        <template #actions="{ row }">
          <div class="row-actions">
            <Button variant="ghost" size="sm" class="h-7 px-2" @click="goCanvas(row)">
              编排
            </Button>
            <DropdownMenu>
              <DropdownMenuTrigger as-child>
                <Button variant="ghost" size="icon-sm" aria-label="更多操作">
                  <MoreHorizontalIcon class="size-4" />
                </Button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end" class="w-36">
                <DropdownMenuItem @select="goHistory(row)">运行历史</DropdownMenuItem>
                <DropdownMenuItem
                  v-if="row.status === 'DRAFT'"
                  @select="handlePublish(row, 'PUBLISHED')"
                >
                  发布
                </DropdownMenuItem>
                <DropdownMenuItem v-else @select="handlePublish(row, 'DRAFT')">
                  转为草稿
                </DropdownMenuItem>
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

  <!-- 新建弹窗：只填归属应用与名称，画布在详情页编排 -->
  <HifyFormDialog
    ref="dlgRef"
    v-model="dlgVisible"
    title="新建工作流"
    :rules="formRules"
    label-width="90px"
    width="520px"
    :on-submit="onSubmit"
  >
    <template #default="{ model }">
      <HifyFormItem label="归属应用" prop="appId">
        <Select v-model="model.appId">
          <SelectTrigger class="w-full">
            <SelectValue placeholder="选择工作流所属的应用" />
          </SelectTrigger>
          <SelectContent position="popper">
            <SelectItem v-for="app in apps" :key="app.id" :value="app.id">
              <span>{{ app.name }}</span>
              <span class="option-code">{{ app.appCode }}</span>
            </SelectItem>
          </SelectContent>
        </Select>
        <div class="form-tip">工作流挂在应用下，供该应用编排流程时使用。</div>
      </HifyFormItem>
      <HifyFormItem label="名称" prop="name">
        <Input v-model="model.name" placeholder="如「文档问答流程」" maxlength="128" />
      </HifyFormItem>
    </template>
  </HifyFormDialog>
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
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess } from '@/utils/notify'
import { getAppPage, type App } from '@/api/system/app'
import {
  DEFINITION_STATUS_LABEL,
  createWorkflowDefinition,
  deleteWorkflowDefinition,
  getWorkflowDefinitionPage,
  updateWorkflowDefinition,
  type WorkflowDefinition,
  type WorkflowDefinitionQuery,
  type WorkflowDefinitionStatus,
} from '@/api/workflow'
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
  { label: '名称', prop: 'name', slot: 'name', minWidth: 200 },
  { label: '归属应用', prop: 'appId', slot: 'appName', minWidth: 150 },
  { label: '版本', prop: 'version', slot: 'version', width: 76 },
  { label: '状态', prop: 'status', slot: 'status', width: 84 },
  { label: '更新时间', prop: 'updateTime', slot: 'updateTime', width: 140 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 92 },
]

// ---------------- 搜索 / 筛选 ----------------

const keyword = ref('')
const statusFilter = ref<WorkflowDefinitionStatus | 'ALL'>('ALL')
/** 应用筛选用 'ALL' 哨兵：shadcn Select 没有 clearable */
const appFilter = ref<string>('ALL')

function fetchPage(params: PageQuery): Promise<PageResult<WorkflowDefinition>> {
  const query: WorkflowDefinitionQuery = {
    ...params,
    appId: appFilter.value === 'ALL' ? undefined : appFilter.value,
    keyword: keyword.value || undefined,
    status: statusFilter.value === 'ALL' ? undefined : statusFilter.value,
  }
  return getWorkflowDefinitionPage(query)
}

function handleSearch() {
  tableRef.value?.search()
}

function clearKeyword() {
  keyword.value = ''
  handleSearch()
}

watch(statusFilter, handleSearch)
watch(appFilter, handleSearch)

function formatTime(value?: string): string {
  if (!value) return '—'
  return value.slice(0, 16).replace('T', ' ').slice(5)
}

// ---------------- 应用下拉（同时用于列表里的归属应用展示） ----------------

const apps = ref<App[]>([])

function appName(appId: string): string {
  return apps.value.find((a) => a.id === appId)?.name ?? ''
}

onMounted(async () => {
  try {
    // 内部平台应用数量有限，一次拉满即可（后端 pageSize 上限 100）
    const result = await getAppPage({ page: 1, pageSize: 100 })
    apps.value = result.list ?? []
  } catch {
    // 应用列表仅用于下拉与名称展示，加载失败不阻塞工作流列表
  }
})

// ---------------- 新建 ----------------

const dlgRef = ref<HifyFormDialogExpose>()
const dlgVisible = ref(false)

const formRules = computed<FormRules>(() => ({
  appId: [{ required: true, message: '请选择归属应用', trigger: 'change' }],
  name: [
    { required: true, message: '请输入工作流名称', trigger: 'blur' },
    { max: 128, message: '名称最长 128 字符', trigger: 'blur' },
  ],
}))

function openCreate() {
  dlgRef.value?.open({
    // 列表已按应用筛选时，默认沿用该应用；只有一个应用时直接选中
    appId:
      appFilter.value !== 'ALL'
        ? appFilter.value
        : apps.value.length === 1
          ? apps.value[0].id
          : '',
    name: '',
  })
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  const created = await createWorkflowDefinition({ appId: model.appId, name: model.name })
  notifySuccess('创建成功，去画布上编排节点')
  // 新建后画布是空的，直接进编排页，省一次点击
  router.push(`/workflow/${created.id}`)
}

// ---------------- 行操作 ----------------

function goCanvas(row: WorkflowDefinition) {
  router.push(`/workflow/${row.id}`)
}

function goHistory(row: WorkflowDefinition) {
  router.push(`/workflow/${row.id}/history`)
}

async function handlePublish(row: WorkflowDefinition, status: WorkflowDefinitionStatus) {
  const publishing = status === 'PUBLISHED'
  const ok = await useConfirm(
    () => updateWorkflowDefinition(row.id, { name: row.name, status }),
    {
      message: publishing
        ? `确认发布工作流「${row.name}」？`
        : `确认把「${row.name}」转为草稿？转草稿后不可被运行。`,
      confirmButtonText: publishing ? '发布' : '转为草稿',
      successText: publishing ? '已发布' : '已转为草稿',
    },
  )()
  if (ok) tableRef.value?.refresh()
}

async function handleDelete(row: WorkflowDefinition) {
  const ok = await useConfirm(() => deleteWorkflowDefinition(row.id), {
    message: `确认删除工作流「${row.name}」？其运行历史会一并删除。`,
  })()
  if (ok) tableRef.value?.refresh()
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

.toolbar-app {
  width: 180px;
}

.toolbar-keyword {
  position: relative;
  width: 220px;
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

.cell-text {
  font-size: 12.5px;
  color: var(--color-text-2);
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

.status.draft {
  color: var(--color-text-3);
}

.status.draft .dot {
  background: var(--color-neutral-400);
}

.option-code {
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
</style>
