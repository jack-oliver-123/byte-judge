<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getStatistics } from '@/api/submissions'
import { errorMessage } from '@/lib/poll'
import { formatTime } from '@/lib/format'
import type { Statistics } from '@/types/api'

const stats = ref<Statistics | null>(null)
const loading = ref(false)
const notice = ref('')

async function load() {
  loading.value = true
  notice.value = ''
  try {
    stats.value = await getStatistics()
  } catch (error) {
    notice.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div v-loading="loading">
    <h1>学习统计</h1>
    <el-alert v-if="notice" :title="notice" type="warning" show-icon class="block" />
    <template v-if="stats">
      <el-row :gutter="16" class="block">
        <el-col :span="6">
          <el-statistic title="受理提交" :value="stats.submissionCount" />
        </el-col>
        <el-col :span="6">
          <el-statistic title="有效 AC" :value="stats.acceptedCount" />
        </el-col>
        <el-col :span="6">
          <el-statistic title="通过题目" :value="stats.solvedProblemCount" />
        </el-col>
      </el-row>
      <p v-if="stats.updatedAt" class="updated">最近更新：{{ formatTime(stats.updatedAt) }}</p>
      <p class="updated">统计只含正式提交，不含自定义运行与管理员发布校验。</p>
      <el-card header="已通过题目">
        <el-table :data="stats.solvedProblems ?? []" stripe>
          <el-table-column prop="problemNo" label="题号" width="90" />
          <el-table-column prop="title" label="标题" />
        </el-table>
        <p v-if="!stats.solvedProblems?.length">暂无通过题目。</p>
      </el-card>
    </template>
  </div>
</template>

<style scoped>
.block {
  margin-bottom: 16px;
}
.updated {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: -8px;
}
</style>
