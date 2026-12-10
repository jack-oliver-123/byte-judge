<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getProblems } from '@/api/problems'
import { useAuthStore } from '@/stores/auth'
import { errorAction } from '@/lib/error-action'
import { difficultyLabels, practiceStatusLabels } from '@/lib/format'
import type { Difficulty, PracticeStatus, ProblemSummary } from '@/types/api'

const router = useRouter()
const auth = useAuthStore()
const loading = ref(false)
const items = ref<ProblemSummary[]>([])
const total = ref(0)
const query = reactive({
  keyword: '',
  difficulty: '' as Difficulty | '',
  tag: '',
  status: '' as PracticeStatus | '',
  pageNum: 1,
  pageSize: 20,
})

async function load() {
  loading.value = true
  try {
    const page = await getProblems({
      ...query,
      status: auth.identity ? query.status : '',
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
  query.keyword = ''
  query.difficulty = ''
  query.tag = ''
  query.status = ''
  query.pageNum = 1
  void load()
}

function openProblem(row: ProblemSummary) {
  void router.push(`/problems/${row.id}`)
}

onMounted(load)
</script>

<template>
  <div>
    <h1>题库</h1>
    <el-form inline @submit.prevent="search">
      <el-form-item>
        <el-input
          v-model="query.keyword"
          placeholder="搜索题号、标题或题面"
          clearable
          style="width: 220px"
          @keyup.enter="search"
        />
      </el-form-item>
      <el-form-item>
        <el-select v-model="query.difficulty" placeholder="难度" clearable style="width: 120px">
          <el-option label="简单" value="EASY" />
          <el-option label="中等" value="MEDIUM" />
          <el-option label="困难" value="HARD" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-input v-model="query.tag" placeholder="标签" clearable style="width: 140px" />
      </el-form-item>
      <el-form-item v-if="auth.identity">
        <el-select v-model="query.status" placeholder="我的状态" clearable style="width: 130px">
          <el-option label="未尝试" value="NOT_TRIED" />
          <el-option label="已尝试" value="TRIED" />
          <el-option label="已通过" value="PASSED" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="search">搜索</el-button>
        <el-button @click="reset">重置</el-button>
      </el-form-item>
    </el-form>

    <el-table v-loading="loading" :data="items" stripe class="problem-table" @row-click="openProblem">
      <el-table-column prop="problemNo" label="题号" width="90" />
      <el-table-column prop="title" label="标题" min-width="240" />
      <el-table-column label="难度" width="100">
        <template #default="{ row }">
          {{ row.difficulty ? difficultyLabels[row.difficulty as Difficulty] : '—' }}
        </template>
      </el-table-column>
      <el-table-column label="标签" min-width="160">
        <template #default="{ row }">
          <el-tag v-for="tag in row.tags ?? []" :key="tag" size="small" class="tag-item">
            {{ tag }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column v-if="auth.identity" label="我的状态" width="110">
        <template #default="{ row }">
          {{ row.practiceStatus ? practiceStatusLabels[row.practiceStatus as PracticeStatus] : '—' }}
        </template>
      </el-table-column>
      <template #empty>
        <el-empty description="没有符合条件的题目" />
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
.tag-item {
  margin-right: 4px;
}
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
.problem-table :deep(.el-table__row) {
  cursor: pointer;
}
</style>
