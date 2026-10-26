<template>
  <Popover>
    <PopoverTrigger as-child>
      <Button
        type="button"
        variant="outline"
        class="h-auto min-h-8 w-full justify-between py-1.5 font-normal"
        :disabled="disabled"
      >
        <span v-if="!selectedLabels.length" class="text-muted-foreground">{{ placeholder }}</span>
        <span v-else class="flex flex-wrap gap-1">
          <Badge v-for="label in selectedLabels" :key="label" variant="secondary">{{ label }}</Badge>
        </span>
        <ChevronsUpDown class="size-4 shrink-0 opacity-50" />
      </Button>
    </PopoverTrigger>
    <PopoverContent
      align="start"
      class="w-[var(--reka-popover-trigger-width)] min-w-52 p-1"
    >
      <div v-if="!options.length" class="px-2 py-1.5 text-sm text-muted-foreground">
        暂无可选项
      </div>
      <div v-else class="max-h-60 overflow-y-auto">
        <label
          v-for="opt in options"
          :key="opt.value"
          class="flex cursor-pointer items-center gap-2 rounded-sm px-2 py-1.5 text-sm hover:bg-accent"
        >
          <Checkbox
            :model-value="modelValue.includes(opt.value)"
            @update:model-value="(checked) => toggle(opt.value, checked === true)"
          />
          <span class="truncate">{{ opt.label }}</span>
        </label>
      </div>
    </PopoverContent>
  </Popover>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { ChevronsUpDown } from '@lucide/vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'

export interface MultiSelectOption {
  value: string
  label: string
}

const props = withDefaults(
  defineProps<{
    modelValue: string[]
    options: MultiSelectOption[]
    placeholder?: string
    disabled?: boolean
  }>(),
  {
    placeholder: '请选择',
    disabled: false,
  },
)

const emit = defineEmits<{ 'update:modelValue': [value: string[]] }>()

const selectedLabels = computed(() =>
  props.modelValue
    .map((value) => props.options.find((opt) => opt.value === value)?.label)
    .filter((label): label is string => Boolean(label)),
)

function toggle(value: string, checked: boolean) {
  const next = checked
    ? [...props.modelValue, value]
    : props.modelValue.filter((item) => item !== value)
  emit('update:modelValue', next)
}
</script>
