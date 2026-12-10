<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getSubmissions } from '@/api/submissions'
import { errorAction } from '@/lib/error-action'
import type { SubmissionQuery, SubmissionSummary, Verdict } from '@/types/api'

const router = useRouter()
const loading = ref(false)
const items = ref<SubmissionSummary[]>([])
const total = ref(0)
const query = reactive<SubmissionQuery>({ verdict: '', pageNum: 1, pageSize: 10 })

const verdicts: Verdict[] = ['AC', 'WA', 'CE', 'TLE', 'MLE', 'RE', 'OLE', 'SE']

async function load() {
  loading.value = true
  try {
    const page = await getSubmissions(query)
    items.value = page.items
    total.value = page.total
  } catch (error) {
    ElMessage.error(errorAction(error).message)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div>
    <h1>提交历史</h1>
    <el-form inline>
      <el-form-item label="结果">
        <el-select v-model="query.verdict" clearable placeholder="全部" style="width: 130px" @change="query.pageNum = 1; load()">
          <el-option v-for="v in verdicts" :key="v" :label="v" :value="v" />
        </el-select>
      </el-form-item>
    </el-form>
    <el-table :data="items" v-loading="loading" stripe @row-click="(row: SubmissionSummary) => router.push(`/submissions/${row.id}`)">
      <el-table-column prop="id" label="提交编号" min-width="180" />
      <el-table-column label="题目" min-width="180">
        <template #default="{ row }">{{ row.problemNo }}. {{ row.problemTitle }}</template>
      </el-table-column>
      <el-table-column prop="language" label="语言" width="100" />
      <el-table-column prop="status" label="状态" width="110" />
      <el-table-column label="有效结果" width="110">
        <template #default="{ row }">{{ row.effectiveVerdict ?? '—' }}</template>
      </el-table-column>
      <el-table-column prop="acceptedAt" label="受理时间" min-width="180" />
    </el-table>
    <el-pagination
      v-model:current-page="query.pageNum"
      :page-size="query.pageSize"
      :total="total"
      layout="total, prev, pager, next"
      background
      class="pager"
      @current-change="load"
    />
  </div>
</template>

<style scoped>
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
:deep(.el-table__row) {
  cursor: pointer;
}
</style>
