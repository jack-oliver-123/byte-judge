<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getStatistics } from '@/api/submissions'
import { errorAction } from '@/lib/error-action'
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
    notice.value = errorAction(error).message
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
        <el-col :span="8">
          <el-statistic title="受理提交" :value="stats.submissions" />
        </el-col>
        <el-col :span="8">
          <el-statistic title="有效 AC" :value="stats.accepted" />
        </el-col>
        <el-col :span="8">
          <el-statistic title="通过题目" :value="stats.passedProblems" />
        </el-col>
      </el-row>
      <p class="updated">统计只含有效 AC 的正式提交，不含自定义运行与管理员发布校验。</p>
      <el-card header="已通过题目 ID">
        <p v-if="!stats.passedProblemIds.length" class="hint">暂无通过题目。</p>
        <el-table v-else :data="stats.passedProblemIds.map((id) => ({ id }))" stripe>
          <el-table-column prop="id" label="题目 ID" />
        </el-table>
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
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
