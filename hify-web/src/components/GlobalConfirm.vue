<template>
  <AlertDialog :open="confirmState.open" @update:open="handleOpenChange">
    <AlertDialogContent class="max-w-md">
      <AlertDialogHeader>
        <AlertDialogTitle class="flex items-center gap-2">
          <component :is="confirmState.icon" class="size-5" :class="iconClass" />
          {{ confirmState.title }}
        </AlertDialogTitle>
        <AlertDialogDescription class="whitespace-pre-line">
          {{ confirmState.message }}
        </AlertDialogDescription>
      </AlertDialogHeader>
      <AlertDialogFooter>
        <AlertDialogCancel @click="resolveConfirm(false)">
          {{ confirmState.cancelButtonText }}
        </AlertDialogCancel>
        <AlertDialogAction :class="actionClass" @click="resolveConfirm(true)">
          {{ confirmState.confirmButtonText }}
        </AlertDialogAction>
      </AlertDialogFooter>
    </AlertDialogContent>
  </AlertDialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import { confirmState, resolveConfirm } from '@/composables/confirm'

const iconClass = computed(() => {
  if (confirmState.type === 'error') return 'text-[var(--color-danger)]'
  if (confirmState.type === 'warning') return 'text-[var(--color-warning)]'
  if (confirmState.type === 'success') return 'text-[var(--color-success)]'
  return 'text-[var(--color-info)]'
})

const actionClass = computed(() =>
  confirmState.type === 'warning' || confirmState.type === 'error'
    ? 'bg-destructive text-white hover:bg-destructive/90'
    : '',
)

function handleOpenChange(open: boolean) {
  if (!open && confirmState.open) resolveConfirm(false)
}
</script>
