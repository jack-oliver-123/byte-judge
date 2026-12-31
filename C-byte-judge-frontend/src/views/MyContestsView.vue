<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getMyContests } from '@/api/contests'
import { errorAction } from '@/lib/error-action'
import type { MyContestItem } from '@/types/api'

const router = useRouter()
const loading = ref(false)
const error = ref('')
const items = ref<MyContestItem[]>([])
const total = ref(0)
const query = reactive({ status: '', pageNum: 1, pageSize: 20 })

async function load() {
  loading.value = true
  error.value = ''
  try {
    const page = await getMyContests({
      status: (query.status || undefined) as 'UPCOMING' | 'RUNNING' | 'ENDED' | undefined,
      pageNum: query.pageNum,
      pageSize: query.pageSize,
    })
    items.value = page.items
    total.value = page.total
  } catch (failure) {
    items.value = []
    total.value = 0
    error.value = errorAction(failure).message
  } finally {
    loading.value = false
  }
}

function open(item: MyContestItem) {
  void router.push(`/contests/${item.contest.contestId}`)
}

onMounted(load)
</script>

<template>
  <div>
    <h1>我的竞赛</h1>
    <el-form inline @submit.prevent="load">
      <el-form-item>
        <el-select
          v-model="query.status"
          placeholder="时间状态"
          clearable
          style="width: 140px"
          @change="load"
        >
          <el-option label="未开赛" value="UPCOMING" />
          <el-option label="进行中" value="RUNNING" />
          <el-option label="已结束" value="ENDED" />
        </el-select>
      </el-form-item>
    </el-form>
    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" />
    <el-table v-else v-loading="loading" :data="items" empty-text="暂无已报名赛事">
      <el-table-column prop="contest.name" label="赛事名称" min-width="180" />
      <el-table-column label="赛程" min-width="220">
        <template #default="{ row }">
          {{ (row as MyContestItem).contest.startAt }} ～ {{ (row as MyContestItem).contest.endAt }}
        </template>
      </el-table-column>
      <el-table-column label="状态" width="170">
        <template #default="{ row }">
          <el-tag>{{ (row as MyContestItem).contest.actionLabel }}</el-tag>
          <div v-if="(row as MyContestItem).cancellationNotice" class="notice">
            {{ (row as MyContestItem).cancellationNotice }}
          </div>
        </template>
      </el-table-column>
      <el-table-column label="正式成绩" width="160">
        <template #default="{ row }">
          <span v-if="(row as MyContestItem).participation">{{
            (row as MyContestItem).participation
          }}</span>
          <span v-else>第 {{ (row as MyContestItem).rank }} 名</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220">
        <template #default="{ row }">
          <el-button
            v-if="(row as MyContestItem).contest.timeStatus === 'ENDED'"
            type="primary"
            link
            @click="open(row as MyContestItem)"
          >
            竞赛练习 / 竞赛排名
          </el-button>
          <el-button
            v-else-if="(row as MyContestItem).contest.actionLabel !== '已撤销发布'"
            type="primary"
            link
            @click="open(row as MyContestItem)"
          >
            {{
              (row as MyContestItem).contest.actionLabel === '开始答题' ? '开始答题' : '查看详情'
            }}
          </el-button>
          <span v-else class="notice">题面保持受限</span>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="query.pageNum"
      :page-size="query.pageSize"
      :total="total"
      layout="prev, pager, next"
      @current-change="load"
    />
  </div>
</template>

<style scoped>
.notice {
  color: var(--el-color-danger);
  font-size: 0.8rem;
}
</style>
