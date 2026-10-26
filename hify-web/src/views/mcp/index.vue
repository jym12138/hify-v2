<template>
  <div class="page">
    <PageHeader>
      <template #actions>
        <Button @click="openCreate">接入 MCP 服务器</Button>
      </template>
    </PageHeader>

    <div class="panel page-panel">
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
          <div class="cell-strong">{{ row.name }}</div>
          <div v-if="row.description" class="cell-desc">{{ row.description }}</div>
        </template>
        <template #endpointUrl="{ row }">
          <span class="mono-text cell-truncate" :title="row.endpointUrl">
            {{ row.endpointUrl }}
          </span>
          <div class="cell-desc">{{ transportLabel(row.transport) }}</div>
        </template>
        <template #authType="{ row }">
          <span v-if="row.authType === 'NONE'" class="cell-text muted">无认证</span>
          <span v-else class="cell-text">{{ row.authHeaderName || '认证头' }}</span>
        </template>
        <template #status="{ row }">
          <span class="status" :class="{ off: row.status !== 'ENABLED' }">
            <span class="dot"></span>
            {{ row.status === 'ENABLED' ? '启用' : '停用' }}
          </span>
        </template>
        <template #toolCount="{ row }">
          <Button variant="ghost" size="sm" class="h-7 px-2" @click="openTools(row)">
            {{ row.toolCount }} 个
            <span
              v-if="Number(row.enabledToolCount) < Number(row.toolCount)"
              class="cell-muted"
            >
              启用 {{ row.enabledToolCount }}
            </span>
          </Button>
        </template>
        <template #lastSync="{ row }">
          <template v-if="row.lastSyncTime">
            <span class="status" :class="{ failed: row.lastSyncStatus !== 'SUCCESS' }">
              <span class="dot"></span>
              {{ row.lastSyncStatus === 'SUCCESS' ? '成功' : '失败' }}
            </span>
            <div class="cell-desc mono-text">{{ formatTime(row.lastSyncTime) }}</div>
            <Tooltip v-if="row.lastSyncError">
              <TooltipTrigger as-child>
                <div class="cell-desc cell-error">{{ row.lastSyncError }}</div>
              </TooltipTrigger>
              <TooltipContent class="max-w-80 break-all">{{ row.lastSyncError }}</TooltipContent>
            </Tooltip>
          </template>
          <span v-else class="cell-text muted">尚未同步</span>
        </template>
        <template #actions="{ row }">
          <div class="row-actions">
            <Button variant="ghost" size="sm" class="h-7 px-2" @click="openTools(row)">
              工具
            </Button>
            <DropdownMenu>
              <DropdownMenuTrigger as-child>
                <Button variant="ghost" size="icon-sm" aria-label="更多操作">
                  <Loader2
                    v-if="testingId === row.id || syncingId === row.id"
                    class="size-4 animate-spin"
                  />
                  <MoreHorizontalIcon v-else class="size-4" />
                </Button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end" class="w-36">
                <DropdownMenuItem
                  :disabled="testingId === row.id"
                  @select="handleTest(row)"
                >
                  测试连接
                </DropdownMenuItem>
                <DropdownMenuItem
                  :disabled="syncingId === row.id"
                  @select="handleSync(row)"
                >
                  同步工具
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

  <!-- 新建 / 编辑 -->
  <HifyFormDialog
    ref="dlgRef"
    v-model="dlgVisible"
    :title="editingId ? '编辑 MCP 服务器' : '接入 MCP 服务器'"
    width="560px"
    :rules="formRules"
    :on-submit="onSubmit"
  >
    <template #default="{ model }">
      <HifyFormItem label="名称" prop="name">
        <Input v-model="model.name" placeholder="如「内部工单系统」" maxlength="64" />
      </HifyFormItem>
      <HifyFormItem label="用途说明" prop="description">
        <Input
          v-model="model.description"
          placeholder="选填，说明这个服务器提供什么工具"
          maxlength="512"
        />
      </HifyFormItem>
      <HifyFormItem label="端点地址" prop="endpointUrl">
        <Input v-model="model.endpointUrl" placeholder="http://10.0.0.8:8000/mcp" maxlength="512" />
        <div class="form-hint">MCP 服务器的 HTTP 端点。只支持远程 HTTP，不支持 stdio 类本地服务器。</div>
      </HifyFormItem>
      <HifyFormItem label="传输方式" prop="transport">
        <Select v-model="model.transport">
          <SelectTrigger class="w-full">
            <SelectValue placeholder="选择传输方式" />
          </SelectTrigger>
          <SelectContent position="popper">
            <SelectItem value="STREAMABLE_HTTP">
              Streamable HTTP（2025-03-26 起，推荐）
            </SelectItem>
            <!-- 老版握手（GET 建流 → 读 endpoint 事件 → 响应从流上回来）尚未实现，选它会被后端拒绝，
                 所以直接禁用，避免选得出来却用不了 -->
            <SelectItem value="HTTP_SSE" disabled>
              HTTP + SSE（老版 2024-11-05，暂不支持）
            </SelectItem>
          </SelectContent>
        </Select>
        <div class="form-hint">当前只支持 Streamable HTTP（POST 到端点）。老版 HTTP+SSE 传输尚未实现。</div>
      </HifyFormItem>
      <HifyFormItem label="认证方式" prop="authType">
        <Select v-model="model.authType">
          <SelectTrigger class="w-full">
            <SelectValue placeholder="选择认证方式" />
          </SelectTrigger>
          <SelectContent position="popper">
            <SelectItem value="NONE">无认证</SelectItem>
            <SelectItem value="HEADER">固定请求头</SelectItem>
          </SelectContent>
        </Select>
      </HifyFormItem>
      <template v-if="model.authType === 'HEADER'">
        <HifyFormItem label="认证头名称" prop="authHeaderName">
          <Input
            v-model="model.authHeaderName"
            placeholder="Authorization 或 X-Api-Key"
            maxlength="128"
          />
        </HifyFormItem>
        <HifyFormItem label="认证头取值" prop="authHeaderValue">
          <Input
            v-model="model.authHeaderValue"
            type="password"
            :placeholder="editingId && hasStoredAuth ? '留空 = 不修改已保存的值' : '如 Bearer sk-xxxx'"
            maxlength="1024"
          />
          <div class="form-hint">
            取值经 AES-256-GCM 加密落库，保存后任何接口都不再回显（包括编辑页）。
          </div>
        </HifyFormItem>
      </template>
      <HifyFormItem label="状态" prop="status">
        <div class="form-inline">
          <Switch
            :model-value="model.status === 'ENABLED'"
            @update:model-value="(v: boolean) => (model.status = v ? 'ENABLED' : 'DISABLED')"
          />
          <span class="form-hint-inline">停用后其下所有工具都无法被工作流调用。</span>
        </div>
      </HifyFormItem>
    </template>
  </HifyFormDialog>

  <!-- 工具清单抽屉 -->
  <McpToolDrawer ref="drawerRef" @changed="() => tableRef?.refresh()" />
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Loader2, MoreHorizontalIcon, Search, Trash2, X } from '@lucide/vue'
import type { FormRules } from '@/components/hify-form/context'
import PageHeader from '@/components/PageHeader.vue'
import HifyTable from '@/components/HifyTable.vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
import HifyFormItem from '@/components/hify-form/HifyFormItem.vue'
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
import { Switch } from '@/components/ui/switch'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import McpToolDrawer from './components/McpToolDrawer.vue'
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess, notifyWarning } from '@/utils/notify'
import {
  createMcpServer,
  deleteMcpServer,
  getMcpServerPage,
  syncMcpTools,
  testMcpServer,
  updateMcpServer,
  MCP_TRANSPORT_LABEL,
  type McpServer,
  type McpServerPayload,
  type McpServerQuery,
  type McpStatus,
  type McpTransport,
} from '@/api/mcp'
import type { PageQuery, PageResult } from '@/types'

const tableRef = ref<HifyTableExpose>()
const drawerRef = ref<McpToolDrawerExpose>()

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

interface McpToolDrawerExpose {
  open: (server: McpServer) => void
}

const columns = [
  { label: '名称', prop: 'name', slot: 'name', minWidth: 170 },
  { label: '端点', prop: 'endpointUrl', slot: 'endpointUrl', minWidth: 220 },
  { label: '认证', prop: 'authType', slot: 'authType', width: 120 },
  { label: '状态', prop: 'status', slot: 'status', width: 84 },
  { label: '工具', prop: 'toolCount', slot: 'toolCount', width: 120 },
  { label: '上次同步', prop: 'lastSync', slot: 'lastSync', width: 160 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 92 },
]

// 搜索 / 筛选
const keyword = ref('')
const statusFilter = ref<McpStatus | 'ALL'>('ALL')

function fetchPage(params: PageQuery): Promise<PageResult<McpServer>> {
  const query: McpServerQuery = {
    ...params,
    keyword: keyword.value || undefined,
    status: statusFilter.value === 'ALL' ? undefined : statusFilter.value,
  }
  return getMcpServerPage(query)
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

// 新建 / 编辑
const dlgRef = ref<HifyFormDialogExpose>()
const dlgVisible = ref(false)
const editingId = ref<string | null>(null)
const hasStoredAuth = ref(false)

interface HifyFormDialogExpose {
  open: (data?: Record<string, any>) => void
}

const formRules = computed<FormRules>(() => ({
  name: [
    { required: true, message: '请输入名称', trigger: 'blur' },
    { max: 64, message: '名称最长 64 字符', trigger: 'blur' },
  ],
  endpointUrl: [
    { required: true, message: '请输入端点地址', trigger: 'blur' },
    {
      // 与后端 McpHttpClient.parseUri 的校验保持一致：只允许 http/https，且不带 user:pass@
      pattern: /^https?:\/\/[^\s/]+/i,
      message: '须以 http:// 或 https:// 开头',
      trigger: 'blur',
    },
  ],
  authHeaderName: [{ required: true, message: '请输入认证头名称', trigger: 'blur' }],
  authHeaderValue: [
    {
      // 不能简单写 required：编辑态下留空是合法输入（= 沿用已存的认证值，因为后端从不回传它）
      validator: (_rule, value: string, callback: (error?: Error) => void) => {
        if (value) return callback()
        if (editingId.value && hasStoredAuth.value) return callback()
        callback(new Error(editingId.value ? '该服务器尚未配置认证值，请输入' : '请输入认证头取值'))
      },
      trigger: 'blur',
    },
  ],
}))

function openCreate() {
  editingId.value = null
  hasStoredAuth.value = false
  dlgRef.value?.open({
    name: '',
    description: '',
    endpointUrl: '',
    transport: 'STREAMABLE_HTTP',
    protocolVersion: '',
    authType: 'NONE',
    authHeaderName: '',
    authHeaderValue: '',
    status: 'ENABLED',
  })
}

function openEdit(row: McpServer) {
  editingId.value = row.id
  hasStoredAuth.value = row.hasAuth
  // authHeaderValue 刻意不回填：后端从不回传该值，留空即「不修改」
  dlgRef.value?.open({
    name: row.name,
    description: row.description ?? '',
    endpointUrl: row.endpointUrl,
    transport: row.transport,
    protocolVersion: row.protocolVersion,
    authType: row.authType,
    authHeaderName: row.authHeaderName ?? '',
    authHeaderValue: '',
    status: row.status,
  })
}

function toPayload(model: Record<string, any>): McpServerPayload {
  return {
    name: model.name,
    description: model.description || undefined,
    endpointUrl: model.endpointUrl,
    transport: model.transport,
    protocolVersion: model.protocolVersion || undefined,
    authType: model.authType,
    authHeaderName: model.authType === 'HEADER' ? model.authHeaderName || undefined : undefined,
    authHeaderValue: model.authType === 'HEADER' ? model.authHeaderValue || undefined : undefined,
    status: model.status,
  }
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  if (editingId.value) {
    await updateMcpServer(editingId.value, toPayload(model))
    notifySuccess('保存成功')
    tableRef.value?.refresh()
    return
  }
  const created = await createMcpServer(toPayload(model))
  tableRef.value?.refresh()
  notifySuccess(`已接入「${created.name}」，建议接着点「测试」验证连通性`)
}

// 测试连接
const testingId = ref<string | null>(null)

async function handleTest(row: McpServer) {
  testingId.value = row.id
  try {
    const result = await testMcpServer(row.id)
    if (result.success) {
      notifySuccess(
        `连通成功（${result.latencyMs}ms）：${result.serverName ?? '未知服务器'} ${result.serverVersion ?? ''}，` +
          `协议 ${result.protocolVersion}，发现 ${result.toolCount} 个工具`,
        { duration: 6000 },
      )
    } else {
      notifyWarning(`连接失败：${result.errorMessage ?? '未知原因'}`, { duration: 8000 })
    }
  } finally {
    testingId.value = null
  }
}

// 同步工具
const syncingId = ref<string | null>(null)

async function handleSync(row: McpServer) {
  syncingId.value = row.id
  try {
    const result = await syncMcpTools(row.id)
    if (result.success) {
      notifySuccess(
        `同步完成：新增 ${result.added}、刷新 ${result.updated}、移除 ${result.removed}，共 ${result.total} 个工具`,
        { duration: 6000 },
      )
      tableRef.value?.refresh()
    } else {
      // 失败原因同时写进了 last_sync_error，刷新后表格上也能看到
      notifyWarning(`同步失败：${result.errorMessage ?? '未知原因'}`, { duration: 8000 })
      tableRef.value?.refresh()
    }
  } finally {
    syncingId.value = null
  }
}

/** 表格插槽里的 row 是 any，直接拿它索引 Record<McpTransport, string> 过不了类型检查 */
function transportLabel(transport: McpTransport): string {
  return MCP_TRANSPORT_LABEL[transport] ?? transport
}

function openTools(row: McpServer) {
  drawerRef.value?.open(row)
}

async function handleDelete(row: McpServer) {
  const ok = await useConfirm(() => deleteMcpServer(row.id), {
    message: `确认删除 MCP 服务器「${row.name}」？其工具清单缓存会一并删除，引用了这些工具的工作流节点将运行失败`,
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

.cell-strong {
  font-size: 13.5px;
  font-weight: 550;
  color: var(--color-text-1);
}

.cell-text {
  font-size: 12.5px;
  color: var(--color-text-2);
}

.cell-text.muted,
.cell-muted {
  color: var(--color-text-3);
  font-size: 11.5px;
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

.cell-desc {
  color: var(--color-text-3);
  font-size: 12px;
  line-height: 1.5;
  margin-top: 2px;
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

.status.failed {
  color: var(--color-text-3);
}

.status.failed .dot {
  background: var(--color-danger);
}

.cell-error {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  color: var(--color-danger);
}

.form-inline {
  display: flex;
  align-items: center;
  width: 100%;
}

.form-hint {
  width: 100%;
  color: var(--color-text-3);
  font-size: 12px;
  line-height: 1.5;
  margin-top: 4px;
}

.form-hint-inline {
  color: var(--color-text-3);
  font-size: 12px;
  margin-left: var(--space-3);
}
</style>
