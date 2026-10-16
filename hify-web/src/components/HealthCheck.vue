<template>
  <div class="health-check">
    <el-tag v-if="status === 'ok'" type="success" effect="light">后端已连接：Hify is running</el-tag>
    <el-tag v-else-if="status === 'fail'" type="danger" effect="light">后端未连接</el-tag>
    <el-tag v-else type="info" effect="light">检查后端连接中…</el-tag>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getHealth } from '@/api/health'

type Status = 'loading' | 'ok' | 'fail'

const status = ref<Status>('loading')

onMounted(async () => {
  try {
    await getHealth()
    status.value = 'ok'
  } catch {
    status.value = 'fail'
  }
})
</script>

<style scoped>
.health-check {
  display: flex;
  align-items: center;
}
</style>
