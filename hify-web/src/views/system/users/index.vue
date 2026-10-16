<template>
  <PageHeader>
    <template #actions>
      <el-button type="primary" @click="openCreate">新建用户</el-button>
    </template>
  </PageHeader>

  <div class="card">
    <!-- 搜索 / 筛选栏 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索用户名 / 昵称"
        clearable
        class="toolbar-keyword"
        @keyup.enter="handleSearch"
        @clear="handleSearch"
      />
      <el-select v-model="roleFilter" placeholder="全部角色" clearable class="toolbar-role">
        <el-option v-for="opt in ROLE_OPTIONS" :key="opt.value" :value="opt.value" :label="opt.label" />
      </el-select>
      <el-button @click="handleSearch">搜索</el-button>
    </div>

    <HifyTable ref="tableRef" :columns="columns" :api="fetchPage">
      <template #role="{ row }">
        <el-tag :type="roleTagType(row.role)" effect="light">{{ ROLE_LABEL[row.role as UserRole] }}</el-tag>
      </template>
      <template #enabled="{ row }">
        <el-switch :model-value="row.enabled" disabled />
      </template>
      <template #actions="{ row }">
        <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
        <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
      </template>
    </HifyTable>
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
      <el-form-item label="登录名" prop="username">
        <el-input v-model="model.username" placeholder="登录账号" :disabled="isEdit" />
      </el-form-item>
      <el-form-item label="显示名" prop="nickname">
        <el-input v-model="model.nickname" placeholder="姓名 / 昵称" />
      </el-form-item>
      <el-form-item label="角色" prop="role">
        <el-select v-model="model.role" placeholder="选择角色" style="width: 100%">
          <el-option v-for="opt in ROLE_OPTIONS" :key="opt.value" :value="opt.value" :label="opt.label" />
        </el-select>
      </el-form-item>
      <el-form-item label="邮箱" prop="email">
        <el-input v-model="model.email" placeholder="选填" />
      </el-form-item>
      <el-form-item label="密码" prop="password">
        <el-input
          v-model="model.password"
          type="password"
          show-password
          :placeholder="isEdit ? '留空则不修改' : '初始密码'"
        />
      </el-form-item>
      <el-form-item label="启用" prop="enabled">
        <el-switch
          :model-value="model.enabled ?? true"
          @update:model-value="(v: boolean | string | number) => (model.enabled = v)"
        />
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
  { label: '登录名', prop: 'username', minWidth: 140 },
  { label: '显示名', prop: 'nickname', minWidth: 140 },
  { label: '邮箱', prop: 'email', minWidth: 220 },
  { label: '角色', prop: 'role', slot: 'role', width: 100 },
  { label: '状态', prop: 'enabled', slot: 'enabled', width: 80 },
  { label: '操作', prop: 'actions', slot: 'actions', width: 120 },
]

// 搜索 / 筛选
const keyword = ref('')
const roleFilter = ref<UserRole | ''>('')

function fetchPage(params: PageQuery): Promise<PageResult<User>> {
  return getUserPage({
    ...params,
    keyword: keyword.value || undefined,
    role: roleFilter.value || undefined,
  })
}

function handleSearch() {
  tableRef.value?.search()
}

function roleTagType(role: UserRole): 'primary' | 'success' | 'info' {
  if (role === 'ADMIN') return 'primary'
  if (role === 'MEMBER') return 'success'
  return 'info'
}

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
.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--spacing-gap);
}

.toolbar-keyword {
  width: 240px;
}

.toolbar-role {
  width: 160px;
}
</style>
