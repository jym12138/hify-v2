<template>
  <div class="hify-table">
    <el-table v-loading="loading" :data="data" :row-key="rowKey">
      <el-table-column
        v-for="col in columns"
        :key="col.prop"
        :label="col.label"
        :prop="col.prop"
        :width="col.width"
        :min-width="col.minWidth"
      >
        <template v-if="col.slot" #default="scope">
          <!--
            只渲染真实行（$index >= 0）。

            el-table-column 为了收集「嵌套列」会<b>探测性地</b>用 {row:{}, column:{}, $index:-1}
            调一次 default 插槽（element-plus table-column/render-helper）。这不是真实行，
            所以任何对 row 字段做非空假设的单元格插槽都会在这里抛（如 shortId(row.id) →
            undefined.length），而报错栈指向 el-table-column 内部，极难定位。
            这里统一挡掉，省得每个页面各自踩一遍。
          -->
          <slot v-if="scope.$index >= 0" :name="col.slot" :row="scope.row" :index="scope.$index" />
        </template>
      </el-table-column>

      <template #empty>
        <el-empty description="暂无数据" :image-size="80" />
      </template>
    </el-table>

    <div v-if="showPagination && total > 0" class="hify-table-pagination">
      <el-pagination
        :current-page="page"
        :page-size="pageSize"
        :page-sizes="pageSizes"
        :total="total"
        layout="total, sizes, prev, pager, next, jumper"
        @size-change="handleSizeChange"
        @current-change="handleCurrentChange"
      />
    </div>
  </div>
</template>

<script setup lang="ts" generic="T extends Record<string, any> = Record<string, any>">
import { onMounted, ref } from 'vue'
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

async function fetchData() {
  loading.value = true
  try {
    const res = await props.api({ page: page.value, pageSize: pageSize.value })
    data.value = res.list ?? []
    // 后端 Long 统一序列化为字符串（防雪花 ID 丢精度），total 也会是 "3" 这类字符串；
    // el-pagination 的 total 是 Number 类型，这里显式转一次，避免分页按字符串参与计算
    total.value = Number(res.total ?? 0)
  } catch {
    // 失败提示已由 request 拦截器统一处理
    data.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function handleSizeChange(size: number) {
  pageSize.value = size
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
.hify-table-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--spacing-gap);
}
</style>
