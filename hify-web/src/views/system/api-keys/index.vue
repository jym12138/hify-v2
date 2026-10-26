<template>
  <div class="page">
    <PageHeader>
      <template #actions>
        <Button @click="openCreate">生成 Key</Button>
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
          class="h-8 pl-8"
          @keyup.enter="handleSearch"
        />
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
        <template #keyHint="{ row }">
          <span class="mono-text">{{ row.keyHint }}</span>
        </template>
        <template #appName="{ row }">
          <span v-if="row.appId" class="cell-text">{{ appName(row.appId) }}</span>
          <span v-else class="cell-text muted">未绑定</span>
        </template>
        <template #status="{ row }">
          <Switch
            :model-value="row.status === 'ENABLED'"
            @update:model-value="(v: boolean) => handleToggle(row, v)"
          />
        </template>
        <template #expiresAt="{ row }">
          <span v-if="row.expiresAt" class="mono-text">{{ formatMoment(row.expiresAt) }}</span>
          <span v-else class="cell-text muted">永不过期</span>
        </template>
        <template #lastUsedAt="{ row }">
          <span v-if="row.lastUsedAt" class="mono-text">{{ formatMoment(row.lastUsedAt) }}</span>
          <span v-else class="cell-text muted">—</span>
        </template>
        <template #createTime="{ row }">
          <span class="mono-text">{{ formatMoment(row.createTime) }}</span>
        </template>
        <template #actions="{ row }">
          <div class="row-actions">
            <Button variant="ghost" size="sm" class="h-7 px-2" @click="openEdit(row)">
              编辑
            </Button>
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
    :title="editingId ? '编辑 Key' : '生成 Key'"
    :rules="formRules"
    :on-submit="onSubmit"
  >
    <template #default="{ model }">
      <HifyFormItem label="名称" prop="name">
        <Input v-model="model.name" placeholder="如「IM机器人用」" maxlength="64" />
      </HifyFormItem>
      <HifyFormItem label="归属应用" prop="appId">
        <Select
          :model-value="model.appId || 'NONE'"
          @update:model-value="(v) => (model.appId = v === 'NONE' ? '' : String(v))"
        >
          <SelectTrigger class="w-full">
            <SelectValue placeholder="不绑定（仅能调 /v1/open/ping）" />
          </SelectTrigger>
          <SelectContent position="popper">
            <SelectItem value="NONE">不绑定（仅能调 /v1/open/ping）</SelectItem>
            <SelectItem v-for="a in apps" :key="a.id" :value="a.id">{{ a.name }}</SelectItem>
          </SelectContent>
        </Select>
        <div class="form-hint">
          对话接口按归属应用决定用哪个应用的模型 / 提示词 / 知识库，成本也记在该应用上；不绑定则调对话接口报 6005。
        </div>
      </HifyFormItem>
      <HifyFormItem label="过期时间" prop="expiresAt">
        <Input v-model="model.expiresAt" type="datetime-local" step="60" />
        <div class="form-hint">留空 = 永不过期</div>
      </HifyFormItem>
    </template>
  </HifyFormDialog>

  <!-- 一次性明文展示：仅此一次，关闭后不可再查 -->
  <Dialog v-model:open="secretVisible">
    <DialogContent class="sm:max-w-[560px]" @interact-outside.prevent>
      <DialogHeader>
        <DialogTitle>Key 已生成</DialogTitle>
        <DialogDescription class="sr-only">Key 已生成</DialogDescription>
      </DialogHeader>

      <Alert
        class="border-[var(--color-amber-400)] bg-[var(--color-warning-subtle)] text-[var(--color-warning-subtle-foreground)]"
      >
        <AlertTriangle class="size-4" />
        <AlertDescription>
          完整 Key 只显示这一次，请立即复制保存，关闭后无法再次查看。
        </AlertDescription>
      </Alert>

      <div class="secret-body">
        <div class="secret-row">
          <Input v-model="secretKey" readonly class="font-mono" />
          <Button variant="outline" @click="copySecret">复制</Button>
        </div>
        <div class="secret-example">
          <div class="secret-example-title">验证连通性：</div>
          <code>curl -H "Authorization: Bearer {{ secretKey }}" {{ origin }}/v1/open/ping</code>
        </div>
        <div class="secret-example">
          <div class="secret-example-title">
            对话（OpenAI 兼容；stream 传 true 为流式，model 字段被忽略、以归属应用绑定的模型为准）：
          </div>
          <code
            >curl -N -X POST {{ origin }}/v1/open/chat/completions -H "Authorization: Bearer
            {{ secretKey }}" -H "Content-Type: application/json" -d
            '{"messages":[{"role":"user","content":"你好"}],"stream":true}'</code
          >
        </div>
      </div>

      <DialogFooter>
        <Button @click="secretVisible = false">我已保存</Button>
      </DialogFooter>
    </DialogContent>
  </Dialog>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { AlertTriangle, MoreHorizontalIcon, Search, Trash2 } from '@lucide/vue'
import type { FormRules } from '@/components/hify-form/context'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
import HifyFormItem from '@/components/hify-form/HifyFormItem.vue'
import { Alert, AlertDescription } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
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
import { Switch } from '@/components/ui/switch'
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess } from '@/utils/notify'
import {
  changeApiKeyStatus,
  createApiKey,
  deleteApiKey,
  getApiKeyPage,
  updateApiKey,
  type ApiKey,
  type ApiKeyPayload,
  type ApiKeyStatus,
} from '@/api/system/apiKey'
import { getAppPage, type App } from '@/api/system/app'
import type { PageQuery, PageResult } from '@/types'

const tableRef = ref<HifyTableExpose>()

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

const columns = [
  { label: '名称', prop: 'name', slot: 'name', minWidth: 150 },
  { label: 'Key', prop: 'keyHint', slot: 'keyHint', minWidth: 180 },
  { label: '归属应用', prop: 'appName', slot: 'appName', minWidth: 140 },
  { label: '状态', prop: 'status', slot: 'status', width: 72 },
  { label: '过期时间', prop: 'expiresAt', slot: 'expiresAt', width: 130 },
  { label: '最近使用', prop: 'lastUsedAt', slot: 'lastUsedAt', width: 130 },
  { label: '创建时间', prop: 'createTime', slot: 'createTime', width: 130 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 92 },
]

// 归属应用下拉 + id→名称（照 views/app/index.vue 的 kbName 模式，兜底显示 id）
const apps = ref<App[]>([])

function appName(id?: string): string {
  if (!id) return '未绑定'
  return apps.value.find((a) => a.id === id)?.name ?? `已删除(${id})`
}

onMounted(async () => {
  // 拉失败不阻塞页面（名字回落到显示 id）；pageSize=100 是分页插件上限
  try {
    apps.value = (await getAppPage({ page: 1, pageSize: 100 })).list ?? []
  } catch {
    apps.value = []
  }
})

// 搜索 / 筛选
const keyword = ref('')
const statusFilter = ref<ApiKeyStatus | 'ALL'>('ALL')

function fetchPage(params: PageQuery): Promise<PageResult<ApiKey>> {
  return getApiKeyPage({
    ...params,
    keyword: keyword.value || undefined,
    status: statusFilter.value === 'ALL' ? undefined : statusFilter.value,
  })
}

function handleSearch() {
  tableRef.value?.search()
}

watch(statusFilter, handleSearch)

/** 后端时间为 `YYYY-MM-DD HH:mm:ss`，表格里只留到分钟 */
function formatMoment(value?: string): string {
  if (!value) return '—'
  return value.slice(0, 16)
}

// 新建 / 编辑弹窗
const dlgRef = ref<HifyFormDialogExpose>()

interface HifyFormDialogExpose {
  open: (data?: Record<string, any>) => void
}
const dlgVisible = ref(false)
const editingId = ref<string | null>(null)

const formRules = computed<FormRules>(() => ({
  name: [
    { required: true, message: '请输入名称', trigger: 'blur' },
    { max: 64, message: '名称最长 64 字符', trigger: 'blur' },
  ],
}))

/** 后端格式 `YYYY-MM-DD HH:mm:ss` ←→ datetime-local 的 `YYYY-MM-DDTHH:mm` */
function toLocalInput(value?: string): string {
  if (!value) return ''
  return value.replace(' ', 'T').slice(0, 16)
}

function fromLocalInput(value?: string): string | undefined {
  if (!value) return undefined
  return `${value.replace('T', ' ')}:00`
}

function openCreate() {
  editingId.value = null
  dlgRef.value?.open({ appId: '', expiresAt: '' })
}

function openEdit(row: ApiKey) {
  editingId.value = row.id
  dlgRef.value?.open({
    name: row.name,
    appId: row.appId ?? '',
    expiresAt: toLocalInput(row.expiresAt),
  })
}

function toPayload(model: Record<string, any>): ApiKeyPayload {
  return {
    name: model.name,
    appId: model.appId || undefined,
    expiresAt: fromLocalInput(model.expiresAt),
  }
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  if (editingId.value) {
    await updateApiKey(editingId.value, toPayload(model))
    notifySuccess('保存成功')
    tableRef.value?.refresh()
    return
  }
  // 创建成功：弹出一次性明文展示
  const created = await createApiKey(toPayload(model))
  tableRef.value?.refresh()
  showSecret(created.apiKey)
}

// 启用 / 停用
async function handleToggle(row: ApiKey, value: boolean) {
  const target: ApiKeyStatus = value ? 'ENABLED' : 'DISABLED'
  await changeApiKeyStatus(row.id, target)
  notifySuccess(target === 'ENABLED' ? '已启用' : '已停用，立即失效')
  tableRef.value?.refresh()
}

// 删除
async function handleDelete(row: ApiKey) {
  const ok = await useConfirm(() => deleteApiKey(row.id), {
    message: `确认删除 Key「${row.name}」？删除后立即失效，不可恢复`,
  })()
  if (ok) tableRef.value?.refresh()
}

// 一次性明文
const secretVisible = ref(false)
const secretKey = ref('')
const origin = window.location.origin

function showSecret(plaintext: string) {
  secretKey.value = plaintext
  secretVisible.value = true
}

async function copySecret() {
  await navigator.clipboard.writeText(secretKey.value)
  notifySuccess('已复制')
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
  color: var(--color-text-4);
  transform: translateY(-50%);
  pointer-events: none;
}

.toolbar-status {
  width: 160px;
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

.cell-text.muted {
  color: var(--color-text-3);
}

.mono-text {
  font-family: var(--font-mono, monospace);
  font-size: 11.5px;
  color: var(--color-text-2);
}

.form-hint {
  margin-top: 4px;
  color: var(--color-text-3);
  font-size: 12px;
  line-height: 1.5;
}

.secret-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.secret-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.secret-example {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  background: var(--color-neutral-50);
  font-size: 12px;
}

.secret-example-title {
  margin-bottom: 4px;
  color: var(--color-text-3);
}

.secret-example code {
  font-family: var(--font-mono, monospace);
  word-break: break-all;
}

.row-actions {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  margin-left: calc(-1 * var(--space-2));
}
</style>
