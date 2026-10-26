<template>
  <HifyFormDialog
    v-model="visible"
    title="修改密码"
    width="420px"
    label-width="90px"
    :rules="rules"
    :on-submit="onSubmit"
  >
    <template #default="{ model }">
      <HifyFormItem label="原密码" prop="oldPassword">
        <div class="password-field">
          <Input
            v-model="model.oldPassword"
            :type="show.old ? 'text' : 'password'"
            placeholder="请输入原密码"
            class="pr-9"
          />
          <button
            type="button"
            class="password-toggle"
            :aria-label="show.old ? '隐藏密码' : '显示密码'"
            @click="show.old = !show.old"
          >
            <EyeOff v-if="show.old" class="size-4" />
            <Eye v-else class="size-4" />
          </button>
        </div>
      </HifyFormItem>

      <HifyFormItem label="新密码" prop="newPassword">
        <div class="password-field">
          <Input
            v-model="model.newPassword"
            :type="show.next ? 'text' : 'password'"
            placeholder="至少 6 位"
            class="pr-9"
          />
          <button
            type="button"
            class="password-toggle"
            :aria-label="show.next ? '隐藏密码' : '显示密码'"
            @click="show.next = !show.next"
          >
            <EyeOff v-if="show.next" class="size-4" />
            <Eye v-else class="size-4" />
          </button>
        </div>
      </HifyFormItem>

      <HifyFormItem label="确认新密码" prop="confirmPassword">
        <div class="password-field">
          <Input
            v-model="model.confirmPassword"
            :type="show.confirm ? 'text' : 'password'"
            placeholder="再次输入新密码"
            class="pr-9"
          />
          <button
            type="button"
            class="password-toggle"
            :aria-label="show.confirm ? '隐藏密码' : '显示密码'"
            @click="show.confirm = !show.confirm"
          >
            <EyeOff v-if="show.confirm" class="size-4" />
            <Eye v-else class="size-4" />
          </button>
        </div>
      </HifyFormItem>
    </template>
  </HifyFormDialog>
</template>

<script setup lang="ts">
import { reactive } from 'vue'
import { useRouter } from 'vue-router'
import { Eye, EyeOff } from '@lucide/vue'
import HifyFormDialog from '@/components/HifyFormDialog.vue'
import HifyFormItem from '@/components/hify-form/HifyFormItem.vue'
import type { FormRules } from '@/components/hify-form/context'
import { Input } from '@/components/ui/input'
import { changePassword } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { notifyError, notifySuccess } from '@/utils/notify'

/**
 * 修改密码弹窗：改完后端会踢掉全部会话，所以成功后清本地凭证并回登录页。
 *
 * <p>三个密码框各自带显隐开关（与登录页同一套交互）。</p>
 */
const visible = defineModel<boolean>({ default: false })
const router = useRouter()
const userStore = useUserStore()

/** 每个密码框独立的显隐状态，避免「点一个全亮」 */
const show = reactive({ old: false, next: false, confirm: false })

const rules: FormRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, message: '新密码至少 6 位', trigger: 'blur' },
  ],
  confirmPassword: [{ required: true, message: '请再次输入新密码', trigger: 'blur' }],
}

async function onSubmit(model: Record<string, any>): Promise<void> {
  // 跨字段校验：HifyFormDialog 的规则校验器只能看到本字段值，取不到 newPassword，故放这里
  if (model.confirmPassword !== model.newPassword) {
    notifyError('两次输入的密码不一致')
    throw new Error('两次输入的密码不一致') // 抛出：HifyFormDialog 捕获后保持弹窗打开
  }

  await changePassword({ oldPassword: model.oldPassword, newPassword: model.newPassword })
  // 后端已踢掉全部会话，清本地凭证并跳登录页重新登录
  notifySuccess('密码修改成功，请重新登录')
  userStore.logout()
  visible.value = false
  router.push('/login')
}
</script>

<style scoped>
.password-field {
  position: relative;
  width: 100%;
}

.password-toggle {
  position: absolute;
  top: 50%;
  right: 8px;
  display: inline-flex;
  padding: 0;
  border: none;
  background: transparent;
  color: var(--color-text-4);
  transform: translateY(-50%);
  cursor: pointer;
}

.password-toggle:hover {
  color: var(--color-text-2);
}
</style>
