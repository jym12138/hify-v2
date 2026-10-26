<template>
  <div class="hify-table">
    <div class="table-scroll">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead
              v-for="col in columns"
              :key="col.prop"
              :style="columnStyle(col)"
            >
              {{ col.label }}
            </TableHead>
          </TableRow>
        </TableHeader>

        <TableBody>
          <TableEmpty v-if="!loading && data.length === 0" :colspan="columns.length">
            <span class="text-sm text-muted-foreground">暂无数据</span>
          </TableEmpty>

          <template v-else>
            <TableRow v-for="(row, index) in data" :key="rowKeyOf(row, index)">
              <TableCell
                v-for="col in columns"
                :key="col.prop"
                :style="columnStyle(col)"
              >
                <slot
                  v-if="col.slot"
                  :name="col.slot"
                  :row="row"
                  :index="index"
                />
                <template v-else>{{ cellValue(row, col.prop) }}</template>
              </TableCell>
            </TableRow>
          </template>
        </TableBody>
      </Table>

      <!-- 加载遮罩：替代 v-loading，避免引入指令 -->
      <div v-if="loading" class="loading-overlay">
        <Loader2 class="size-5 animate-spin text-muted-foreground" />
      </div>
    </div>

    <div v-if="showPagination && total > 0" class="hify-table-pagination">
      <div class="pagination-summary">
        共 {{ total }} 条
        <select v-model.number="pageSize" class="page-size-select" @change="handleSizeChange">
          <option v-for="size in pageSizes" :key="size" :value="size">{{ size }} 条/页</option>
        </select>
      </div>

      <Pagination
        :total="total"
        :items-per-page="pageSize"
        :page="page"
        :sibling-count="1"
        show-edges
        class="w-auto justify-end"
        @update:page="handleCurrentChange"
      >
        <PaginationContent v-slot="{ items }">
          <PaginationPrevious class="gap-1 px-2">
            <ChevronLeft class="size-4" />
            <span class="hidden sm:block">上一页</span>
          </PaginationPrevious>
          <template v-for="(item, index) in items" :key="index">
            <PaginationItem
              v-if="item.type === 'page'"
              :value="item.value"
              :is-active="item.value === page"
            >
              {{ item.value }}
            </PaginationItem>
            <PaginationEllipsis v-else :index="index" />
          </template>
          <PaginationNext class="gap-1 px-2">
            <span class="hidden sm:block">下一页</span>
            <ChevronRight class="size-4" />
          </PaginationNext>
        </PaginationContent>
      </Pagination>
    </div>
  </div>
</template>

<script setup lang="ts" generic="T extends Record<string, any> = Record<string, any>">
import { onMounted, ref } from 'vue'
import { ChevronLeft, ChevronRight, Loader2 } from '@lucide/vue'
import {
  Table,
  TableBody,
  TableCell,
  TableEmpty,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import {
  Pagination,
  PaginationContent,
  PaginationEllipsis,
  PaginationItem,
  PaginationNext,
  PaginationPrevious,
} from '@/components/ui/pagination'
import type { PageQuery, PageResult } from '@/types'

/** 表格列配置 */
interface Column {
  /** 列标题 */
  label: string
  /** 字段名（对应行数据 key） */
  prop: string
  /** 列宽（px 或百分比）；与 minWidth 二选一 */
  width?: string | number
  /** 最小列宽（px），剩余空间按各 minWidth 比例分摊 */
  minWidth?: string | number
  /** 自定义单元格插槽名（插槽 scope：{ row, index }） */
  slot?: string
}

interface Props {
  columns: Column[]
  /** 分页数据接口，返回 PageResult<T> */
  api: (params: PageQuery) => Promise<PageResult<T>>
  /** 是否显示分页 */
  showPagination?: boolean
  /** 行 key 字段 */
  rowKey?: string
  /** 每页条数选项 */
  pageSizes?: number[]
  /** 默认每页条数 */
  defaultPageSize?: number
}

const props = withDefaults(defineProps<Props>(), {
  showPagination: true,
  rowKey: 'id',
  pageSizes: () => [10, 20, 50, 100],
  defaultPageSize: 20,
})

const loading = ref(false)
const data = ref<T[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(props.defaultPageSize)

function columnStyle(col: Column) {
  const toSize = (v?: string | number) =>
    typeof v === 'number' ? `${v}px` : v

  return {
    width: toSize(col.width),
    minWidth: toSize(col.minWidth),
  }
}

function rowKeyOf(row: Record<string, any>, index: number): string | number {
  const key = row[props.rowKey]
  return key ?? index
}

function cellValue(row: Record<string, any>, prop: string) {
  const value = row[prop]
  return value === null || value === undefined ? '' : value
}

async function fetchData() {
  loading.value = true
  try {
    const res = await props.api({ page: page.value, pageSize: pageSize.value })
    data.value = res.list ?? []
    // 后端 Long 统一序列化为字符串（防雪花 ID 丢精度），total 也会是 "3" 这类字符串
    total.value = Number(res.total ?? 0)
  } catch {
    // 失败提示已由 request 拦截器统一处理
    data.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function handleSizeChange() {
  page.value = 1
  fetchData()
}

function handleCurrentChange(p: number) {
  page.value = p
  fetchData()
}

/** 刷新当前页（外部增删改后调用） */
function refresh() {
  fetchData()
}

/** 回到第一页并刷新（搜索 / 筛选条件变化后调用） */
function search() {
  page.value = 1
  fetchData()
}

onMounted(fetchData)

defineExpose({ refresh, search })
</script>

<style scoped>
.hify-table {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}

/* 表格区：面板内横向可滚，表头在滚动区内自适应宽度 */
.table-scroll {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow: auto;
}

/* 表头：小号、字距、弱色，白底，粘在顶部 */
.hify-table :deep([data-slot='table-head']) {
  position: sticky;
  top: 0;
  z-index: 1;
  height: 40px;
  padding: 10px 12px;
  background-color: var(--table-header-bg);
  border-bottom: 1px solid var(--color-border);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.01em;
  color: var(--table-header-fg);
  white-space: nowrap;
}

.hify-table :deep([data-slot='table-head']:first-child),
.hify-table :deep([data-slot='table-cell']:first-child) {
  padding-left: var(--spacing-card);
}

.hify-table :deep([data-slot='table-head']:last-child),
.hify-table :deep([data-slot='table-cell']:last-child) {
  padding-right: var(--spacing-card);
}

.hify-table :deep(tbody [data-slot='table-row']) {
  border-bottom: 1px solid var(--color-neutral-100);
  transition: background-color var(--duration-fast) var(--ease-out);
}

.hify-table :deep(tbody [data-slot='table-row']:hover) {
  background-color: var(--table-row-hover-bg);
}

.hify-table :deep(tbody [data-slot='table-row']:last-child) {
  border-bottom: 0;
}

.hify-table :deep([data-slot='table-cell']) {
  height: 54px;
  padding: 8px 12px;
  font-size: 13px;
  color: var(--color-text-2);
  vertical-align: middle;
}

/* 分页：面板底部一条，带 1px 分隔 */
.hify-table-pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--spacing-gap);
  margin-top: auto;
  padding: var(--space-2-5) var(--spacing-card);
  border-top: 1px solid var(--color-border);
  background-color: var(--color-surface);
}

.pagination-summary {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  font-size: 12px;
  color: var(--color-text-3);
  white-space: nowrap;
}

.page-size-select {
  height: 28px;
  padding: 0 var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background-color: var(--color-surface);
  color: var(--color-text-2);
  font-family: inherit;
  font-size: 12px;
  outline: none;
  cursor: pointer;
  transition: var(--transition-colors);
}

.page-size-select:hover {
  border-color: var(--color-border-strong);
}

.page-size-select:focus {
  border-color: var(--color-primary);
  box-shadow: 0 0 0 3px var(--color-ring-fade, rgb(109 104 243 / 0.14));
}

.loading-overlay {
  position: absolute;
  inset: 0;
  z-index: 2;
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding-top: 72px;
  background-color: color-mix(in srgb, var(--color-surface) 55%, transparent);
}
</style>
