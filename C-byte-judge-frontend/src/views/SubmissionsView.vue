<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getHistoricalProblem } from '@/api/personal'
import { getSubmissions } from '@/api/submissions'
import { errorAction } from '@/lib/error-action'
import { formatTime, submissionStatusLabels, verdictLabels, verdictType } from '@/lib/format'
import { localDateTimeToUtc } from '@/lib/time-range'
import type {
  Language,
  SubmissionQuery,
  SubmissionStatus,
  SubmissionSummary,
  Verdict,
} from '@/types/api'

const router = useRouter()
const loading = ref(false)
const items = ref<SubmissionSummary[]>([])
const total = ref(0)
const fromLocal = ref('')
const toLocal = ref('')
const statusFilter = ref<SubmissionStatus | ''>('')
const query = reactive<SubmissionQuery>({
  problemId: '',
  verdict: '',
  language: '' as Language | '',
  scenario: '',
  contestId: '',
  pageNum: 1,
  pageSize: 10,
})

const verdicts: Verdict[] = ['AC', 'WA', 'CE', 'TLE', 'MLE', 'RE', 'OLE', 'SE']
const statuses: SubmissionStatus[] = ['WAITING', 'RUNNING', 'FINISHED']
const activeRangeError = computed(() => {
  if (!fromLocal.value || !toLocal.value) return ''
  return localDateTimeToUtc(fromLocal.value)! >= localDateTimeToUtc(toLocal.value)!
    ? '结束时间必须晚于开始时间'
    : ''
})

async function load() {
  if (activeRangeError.value) {
    ElMessage.warning(activeRangeError.value)
    return
  }
  loading.value = true
  try {
    const page = await getSubmissions({
      ...query,
      status: statusFilter.value,
      from: localDateTimeToUtc(fromLocal.value),
      to: localDateTimeToUtc(toLocal.value),
    })
    items.value = page.items
    total.value = page.total
  } catch (error) {
    items.value = []
    total.value = 0
    ElMessage.error(errorAction(error).message)
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  void load()
}

function reset() {
  query.problemId = ''
  query.verdict = ''
  query.language = ''
  statusFilter.value = ''
  query.scenario = ''
  query.contestId = ''
  fromLocal.value = ''
  toLocal.value = ''
  query.pageNum = 1
  void load()
}

function openSubmission(row: SubmissionSummary) {
  void router.push(`/submissions/${row.id}`)
}

async function openHistorical(row: SubmissionSummary) {
  try {
    // 先由服务端核对归属和绑定版本，再进入历史题面页读取该版本快照。
    await getHistoricalProblem(row.id)
    void router.push({ name: 'submission-historical', params: { id: row.id } })
  } catch (error) {
    ElMessage.error(errorAction(error).message)
  }
}

onMounted(load)
watch(
  () => query.pageSize,
  () => search(),
)
</script>

<template>
  <div>
    <h1>提交历史</h1>
    <el-form inline @submit.prevent="search">
      <el-form-item label="题目编号">
        <el-input
          v-model="query.problemId"
          placeholder="题目 ID"
          clearable
          style="width: 160px"
          @keyup.enter="search"
        />
      </el-form-item>
      <el-form-item label="语言">
        <el-select v-model="query.language" clearable placeholder="JAVA_21" style="width: 130px">
          <el-option label="Java 21" value="JAVA_21" />
        </el-select>
      </el-form-item>
      <el-form-item label="有效结果">
        <el-select v-model="query.verdict" clearable placeholder="全部" style="width: 130px">
          <el-option v-for="v in verdicts" :key="v" :label="verdictLabels[v]" :value="v" />
        </el-select>
      </el-form-item>
      <el-form-item label="生命周期">
        <el-select v-model="statusFilter" clearable placeholder="全部" style="width: 130px">
          <el-option v-for="s in statuses" :key="s" :label="submissionStatusLabels[s]" :value="s" />
        </el-select>
      </el-form-item>
      <el-form-item label="场景">
        <el-select v-model="query.scenario" clearable placeholder="全部" style="width: 140px">
          <el-option label="普通练习" value="PRACTICE" />
          <el-option label="正式比赛" value="CONTEST" />
          <el-option label="赛后练习" value="POST_CONTEST" />
        </el-select>
      </el-form-item>
      <el-form-item label="竞赛编号">
        <el-input
          v-model="query.contestId"
          placeholder="仅 CONTEST/POST_CONTEST"
          clearable
          style="width: 190px"
          @keyup.enter="search"
        />
      </el-form-item>
      <el-form-item label="受理时间 [起,止)">
        <el-date-picker
          v-model="fromLocal"
          type="datetime"
          placeholder="开始（北京时间）"
          value-format="YYYY-MM-DDTHH:mm"
          style="width: 190px"
        />
        <span class="range-sep">—</span>
        <el-date-picker
          v-model="toLocal"
          type="datetime"
          placeholder="结束（不含）"
          value-format="YYYY-MM-DDTHH:mm"
          style="width: 190px"
        />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="search">筛选</el-button>
        <el-button @click="reset">清空条件</el-button>
      </el-form-item>
    </el-form>
    <p v-if="activeRangeError" class="range-error">{{ activeRangeError }}</p>

    <el-table
      v-loading="loading"
      :data="items"
      stripe
      class="submission-table"
      @row-click="openSubmission"
    >
      <el-table-column prop="id" label="提交编号" min-width="170" />
      <el-table-column prop="problemId" label="题目 ID" min-width="150" />
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          {{ submissionStatusLabels[row.status as SubmissionStatus] ?? row.status }}
        </template>
      </el-table-column>
      <el-table-column label="有效结果" width="120">
        <template #default="{ row }">
          <el-tag
            v-if="row.effectiveVerdict"
            :type="verdictType(row.effectiveVerdict)"
            size="small"
          >
            {{ verdictLabels[row.effectiveVerdict as Verdict] }}
          </el-tag>
          <template v-else>—</template>
        </template>
      </el-table-column>
      <el-table-column label="场景" width="120">
        <template #default="{ row }">{{ row.scenario }}</template>
      </el-table-column>
      <el-table-column label="竞赛编号" min-width="150">
        <template #default="{ row }">{{ row.contestId ?? '—' }}</template>
      </el-table-column>
      <el-table-column label="受理时间（北京时间）" min-width="190">
        <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="历史版本" width="120">
        <template #default="{ row }">
          <el-button
            v-if="row.verifiedVersionId"
            link
            type="primary"
            @click@click.stop="openHistorical(row as SubmissionSummary)"
          >
            历史题面
          </el-button>
          <span v-else class="hint">无法确认</span>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="暂无提交记录" />
      </template>
    </el-table>

    <el-pagination
      v-model:current-page="query.pageNum"
      v-model:page-size="query.pageSize"
      :total="total"
      :page-sizes="[10, 20, 50]"
      layout="total, sizes, prev, pager, next"
      background
      class="pager"
      @current-change="load"
      @size-change="search"
    />
  </div>
</template>

<style scoped>
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
.submission-table :deep(.el-table__row) {
  cursor: pointer;
}
.range-sep {
  margin: 0 6px;
}
.range-error {
  color: var(--el-color-danger);
  font-size: 13px;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
