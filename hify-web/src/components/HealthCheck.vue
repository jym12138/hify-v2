<template>
  <div class="health-check">
    <Badge v-if="status === 'ok'" variant="success">后端已连接：Hify is running</Badge>
    <Badge v-else-if="status === 'fail'" variant="destructive">后端未连接</Badge>
    <Badge v-else variant="secondary">检查后端连接中…</Badge>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { Badge } from '@/components/ui/badge'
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
