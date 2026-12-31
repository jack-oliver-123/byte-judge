<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getPersonalProblems } from '@/api/personal'
import { getProblems } from '@/api/problems'
import { errorAction } from '@/lib/error-action'
import { difficultyLabels } from '@/lib/format'
import { useAuthStore } from '@/stores/auth'
import type { Difficulty, PracticeStatus, ProblemSummary } from '@/types/api'

const router = useRouter()
const auth = useAuthStore()
const loading = ref(false)
const items = ref<ProblemSummary[]>([])
const total = ref(0)
const query = reactive({
  keyword: '',
  difficulty: '' as Difficulty | '',
  tags: '',
  practiceStatus: '' as PracticeStatus | '',
  pageNum: 1,
  pageSize: 20,
})

const practiceLabels: Record<PracticeStatus, string> = {
  UNTRIED: '未尝试',
  ATTEMPTED: '已尝试（未 AC）',
  PASSED: '已通过',
}

async function load() {
  loading.value = true
  try {
    // 游客走公开题库，绝不传个人状态字段或展示个人列。
    const page = auth.identity
      ? await getPersonalProblems({ ...query })
      : await getProblems({ ...query })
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
  query.tags = ''
  query.practiceStatus = ''
  query.pageNum = 1
  void load()
}

function openProblem(row: ProblemSummary) {
  void router.push(`/problems/${row.id}`)
}

onMounted(load)
watch(
  () => auth.identity?.userId,
  () => {
    if (!auth.identity) query.practiceStatus = ''
    query.pageNum = 1
    void load()
  },
)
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
        <el-input
          v-model="query.tags"
          placeholder="标签，多个用逗号分隔"
          clearable
          style="width: 180px"
        />
      </el-form-item>
      <el-form-item v-if="auth.identity" label="练习状态">
        <el-select v-model="query.practiceStatus" clearable placeholder="全部" style="width: 160px">
          <el-option
            v-for="(label, status) in practiceLabels"
            :key="status"
            :label="label"
            :value="status"
          />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="search">搜索</el-button>
        <el-button @click="reset">重置</el-button>
      </el-form-item>
    </el-form>

    <el-table
      v-loading="loading"
      :data="items"
      stripe
      class="problem-table"
      @row-click="openProblem"
    >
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
      <el-table-column v-if="auth.identity" label="练习状态" width="150">
        <template #default="{ row }">
          <el-tag v-if="row.practiceStatus === 'PASSED'" type="success" size="small">
            已通过
          </el-tag>
          <el-tag v-else-if="row.practiceStatus === 'ATTEMPTED'" type="warning" size="small">
            已尝试（未 AC）
          </el-tag>
          <el-tag v-else type="info" size="small">未尝试</el-tag>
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
