<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getContests, registerContest } from '@/api/contests'
import { errorAction } from '@/lib/error-action'
import { useAuthStore } from '@/stores/auth'
import type { ContestCategory, ContestSummary, ContestTimeStatus } from '@/types/api'

const router = useRouter()
const auth = useAuthStore()
const loading = ref(false)
const error = ref('')
const items = ref<ContestSummary[]>([])
const total = ref(0)
const busyId = ref('')
const query = reactive({
  keyword: '',
  status: '' as ContestTimeStatus | '',
  category: 'ALL' as ContestCategory,
  from: '',
  to: '',
  pageNum: 1,
  pageSize: 20,
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    const page = await getContests({
      keyword: query.keyword || undefined,
      status: query.status || undefined,
      category: query.category,
      from: query.from ? new Date(query.from).toISOString() : undefined,
      to: query.to ? new Date(query.to).toISOString() : undefined,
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

function search() {
  query.pageNum = 1
  void load()
}

function reset() {
  query.keyword = ''
  query.status = ''
  query.category = 'ALL'
  query.from = ''
  query.to = ''
  query.pageNum = 1
  void load()
}

function setCategory(value: string | number | boolean | undefined) {
  const category = value as ContestCategory
  query.category = category
  query.status = ''
  search()
}

async function register(row: ContestSummary) {
  if (!auth.identity) {
    await router.push({ name: 'login', query: { redirect: `/contests/${row.contestId}` } })
    return
  }
  busyId.value = row.contestId
  try {
    await registerContest(row.contestId)
    ElMessage.success('报名成功，已发送站内通知')
    await load()
  } catch (failure) {
    ElMessage.error(errorAction(failure).message)
    await load()
  } finally {
    busyId.value = ''
  }
}

function open(row: ContestSummary) {
  void router.push(`/contests/${row.contestId}`)
}

onMounted(load)
watch(
  () => auth.identity?.userId,
  () => {
    query.pageNum = 1
    void load()
  },
)
</script>

<template>
  <div>
    <h1>竞赛</h1>
    <el-radio-group :model-value="query.category" @change="setCategory">
      <el-radio-button value="ALL">全部</el-radio-button>
      <el-radio-button value="RECOMMENDED">推荐竞赛</el-radio-button>
      <el-radio-button value="HISTORY">历史竞赛</el-radio-button>
    </el-radio-group>
    <el-form inline style="margin-top: 12px" @submit.prevent="search">
      <el-form-item>
        <el-input
          v-model="query.keyword"
          placeholder="按名称搜索"
          clearable
          style="width: 220px"
          @keyup.enter="search"
        />
      </el-form-item>
      <el-form-item>
        <el-select v-model="query.status" placeholder="时间状态" clearable style="width: 140px">
          <el-option label="未开赛" value="UPCOMING" />
          <el-option label="进行中" value="RUNNING" />
          <el-option label="已结束" value="ENDED" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="search">搜索</el-button>
        <el-button @click="reset">清空条件</el-button>
      </el-form-item>
    </el-form>
    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" />
    <el-table v-else v-loading="loading" :data="items" empty-text="暂无符合条件的赛事">
      <el-table-column prop="name" label="赛事名称" min-width="180" />
      <el-table-column label="赛程" min-width="220">
        <template #default="{ row }">
          {{ (row as ContestSummary).startAt }} ～ {{ (row as ContestSummary).endAt }}
        </template>
      </el-table-column>
      <el-table-column prop="registrationCount" label="报名人数" width="100" />
      <el-table-column label="状态" width="180">
        <template #default="{ row }">
          <el-tag>{{ (row as ContestSummary).actionLabel }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="240">
        <template #default="{ row }">
          <el-button
            v-if="
              (row as ContestSummary).timeStatus === 'UPCOMING' &&
              !(row as ContestSummary).registered
            "
            type="primary"
            link
            :loading="busyId === (row as ContestSummary).contestId"
            @click="register(row as ContestSummary)"
          >
            报名
          </el-button>
          <el-button type="primary" link @click="open(row as ContestSummary)">
            {{ (row as ContestSummary).timeStatus === 'ENDED' ? '练习与排名' : '查看详情' }}
          </el-button>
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
