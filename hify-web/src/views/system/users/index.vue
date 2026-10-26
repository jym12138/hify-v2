<template>
  <div class="page">
    <PageHeader>
      <template #actions>
        <Button @click="openCreate">新建用户</Button>
      </template>
    </PageHeader>

    <div class="panel page-panel">
    <!-- 搜索 / 筛选栏 -->
    <div class="toolbar">
      <div class="toolbar-keyword">
        <Search class="toolbar-search-icon" />
        <Input
          v-model="keyword"
          placeholder="搜索用户名 / 昵称"
          class="h-8 pl-8"
          @keyup.enter="handleSearch"
        />
      </div>
      <Select v-model="roleFilter">
        <SelectTrigger class="toolbar-role">
          <SelectValue placeholder="全部角色" />
        </SelectTrigger>
        <SelectContent position="popper">
          <SelectItem value="ALL">全部角色</SelectItem>
          <SelectItem v-for="opt in ROLE_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </SelectItem>
        </SelectContent>
      </Select>
    </div>

      <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
        <template #username="{ row }">
          <span class="mono-text">{{ row.username }}</span>
        </template>
        <template #nickname="{ row }">
          <span class="cell-strong">{{ row.nickname || '—' }}</span>
        </template>
        <template #email="{ row }">
          <span class="cell-text">{{ row.email || '—' }}</span>
        </template>
        <template #role="{ row }">
          <span class="cell-text">{{ ROLE_LABEL[row.role as UserRole] }}</span>
        </template>
        <template #enabled="{ row }">
          <span class="status" :class="{ off: !row.enabled }">
            <span class="dot"></span>
            {{ row.enabled ? '启用' : '停用' }}
          </span>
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
    :title="editingId ? '编辑用户' : '新建用户'"
    :rules="formRules"
    :on-submit="onSubmit"
  >
    <template #default="{ model, isEdit }">
      <HifyFormItem label="登录名" prop="username">
        <Input v-model="model.username" placeholder="登录账号" :disabled="isEdit" />
      </HifyFormItem>
      <HifyFormItem label="显示名" prop="nickname">
        <Input v-model="model.nickname" placeholder="姓名 / 昵称" />
      </HifyFormItem>
      <HifyFormItem label="角色" prop="role">
        <Select v-model="model.role">
          <SelectTrigger class="w-full">
            <SelectValue placeholder="选择角色" />
          </SelectTrigger>
          <SelectContent>
            <SelectItem v-for="opt in ROLE_OPTIONS" :key="opt.value" :value="opt.value">
              {{ opt.label }}
            </SelectItem>
          </SelectContent>
        </Select>
      </HifyFormItem>
      <HifyFormItem label="邮箱" prop="email">
        <Input v-model="model.email" placeholder="选填" />
      </HifyFormItem>
      <HifyFormItem label="密码" prop="password">
        <Input
          v-model="model.password"
          type="password"
          autocomplete="new-password"
          :placeholder="isEdit ? '留空则不修改' : '初始密码'"
        />
      </HifyFormItem>
      <HifyFormItem label="启用" prop="enabled">
        <Switch
          :model-value="model.enabled ?? true"
          @update:model-value="(v: boolean) => (model.enabled = v)"
        />
      </HifyFormItem>
    </template>
  </HifyFormDialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { MoreHorizontalIcon, Search, Trash2 } from '@lucide/vue'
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
import { useConfirm } from '@/composables/useConfirm'
import { notifySuccess } from '@/utils/notify'
import {
  ROLE_LABEL,
  ROLE_OPTIONS,
  createUser,
  deleteUser,
  getUserPage,
  updateUser,
  type User,
  type UserPayload,
  type UserRole,
} from '@/api/system/user'
import type { PageQuery, PageResult } from '@/types'

const tableRef = ref<HifyTableExpose>()

interface HifyTableExpose {
  refresh: () => void
  search: () => void
}

const columns = [
  { label: '登录名', prop: 'username', slot: 'username', minWidth: 140 },
  { label: '显示名', prop: 'nickname', slot: 'nickname', minWidth: 140 },
  { label: '邮箱', prop: 'email', slot: 'email', minWidth: 220 },
  { label: '角色', prop: 'role', slot: 'role', width: 96 },
  { label: '状态', prop: 'enabled', slot: 'enabled', width: 84 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 92 },
]

// 搜索 / 筛选
const keyword = ref('')
const roleFilter = ref<UserRole | 'ALL'>('ALL')

function fetchPage(params: PageQuery): Promise<PageResult<User>> {
  return getUserPage({
    ...params,
    keyword: keyword.value || undefined,
    role: roleFilter.value === 'ALL' ? undefined : roleFilter.value,
  })
}

function handleSearch() {
  tableRef.value?.search()
}

watch(roleFilter, handleSearch)

// 弹窗
const dlgRef = ref<HifyFormDialogExpose>()

interface HifyFormDialogExpose {
  open: (data?: Record<string, any>) => void
}
const dlgVisible = ref(false)
const editingId = ref<string | null>(null)

const formRules = computed<FormRules>(() => ({
  username: [
    { required: true, message: '请输入登录名', trigger: 'blur' },
    { min: 3, max: 32, message: '登录名长度 3~32 位', trigger: 'blur' },
  ],
  nickname: [{ required: true, message: '请输入显示名', trigger: 'blur' }],
  role: [{ required: true, message: '请选择角色', trigger: 'change' }],
  email: [{ type: 'email', message: '邮箱格式不正确', trigger: 'blur' }],
  password: editingId.value
    ? [{ min: 6, message: '密码至少 6 位', trigger: 'blur' }]
    : [
        { required: true, message: '请输入初始密码', trigger: 'blur' },
        { min: 6, message: '密码至少 6 位', trigger: 'blur' },
      ],
}))

function openCreate() {
  editingId.value = null
  dlgRef.value?.open()
}

function openEdit(row: User) {
  editingId.value = row.id
  dlgRef.value?.open({ ...row, password: '' })
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  const payload: UserPayload = {
    username: model.username,
    nickname: model.nickname,
    role: model.role,
    email: model.email || undefined,
    password: model.password || undefined,
    enabled: model.enabled ?? true,
  }

  if (editingId.value) {
    await updateUser(editingId.value, payload)
    notifySuccess('保存成功')
  } else {
    await createUser(payload)
    notifySuccess('创建成功')
  }
  tableRef.value?.refresh()
}

async function handleDelete(row: User) {
  const ok = await useConfirm(() => deleteUser(row.id), {
    message: `确认删除用户「${row.nickname || row.username}」？`,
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

.toolbar-role {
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

.status.off {
  color: var(--color-text-3);
}

.status.off .dot {
  background: var(--color-neutral-400);
}
</style>
