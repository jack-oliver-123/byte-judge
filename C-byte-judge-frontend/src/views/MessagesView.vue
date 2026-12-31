<script lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ApiError } from '@/api/http'
import * as messagesApi from '@/api/messages'
import { errorMessage } from '@/lib/poll'
import { formatTime } from '@/lib/format'
import type { MessageItem, MessageStatus } from '@/types/api'
import { defineComponent } from 'vue'

export default defineComponent({
  setup() {
    function isSafeTarget(path: string | null): boolean {
      return !!path && /^\/contests\/[1-9][0-9]{0,18}$/.test(path)
    }
    const status = ref<MessageStatus | ''>('')
    const pageNum = ref(1)
    const pageSize = ref(20)
    const total = ref(0)
    const items = ref<MessageItem[]>([])
    const unreadCount = ref<number | null>(null)
    const loading = ref(false)
    const detailOpen = ref(false)
    const active = ref<MessageItem | null>(null)
    const linkNotice = ref<string | null>(null)
    const busy = ref(false)

    const pageCount = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
    const hasContestRoute = false

    function targetMessage(item: MessageItem): string {
      if (item.eventType === 'CANCELLED') return '该竞赛已撤销发布，报名记录与成绩不受影响。'
      if (!item.targetPath) return '该目标当前不可访问，请稍后刷新查看。'
      if (!isSafeTarget(item.targetPath)) return '站内链接不可用，请从菜单自行进入对应页面。'
      if (!hasContestRoute) return '竞赛详情入口尚未开放，请稍后再试。'
      return ''
    }

    async function load(options: { preservePage?: boolean } = {}) {
      if (!options.preservePage) pageNum.value = 1
      loading.value = true
      try {
        const [page, count] = await Promise.all([
          messagesApi.getMessages({
            status: status.value,
            pageNum: pageNum.value,
            pageSize: pageSize.value,
          }),
          messagesApi.getUnreadCount(),
        ])
        items.value = page.items
        total.value = page.total
        unreadCount.value = count.unreadCount
        if (pageNum.value > 1 && items.value.length === 0) {
          pageNum.value = Math.max(1, pageNum.value - 1)
          await load({ preservePage: true })
          return
        }
        if (active.value) {
          const updated = items.value.find((item) => item.id === active.value?.id)
          if (updated) active.value = updated
          else {
            detailOpen.value = false
            active.value = null
          }
        }
      } catch (error) {
        unreadCount.value = null
        ElMessage.error(errorMessage(error))
      } finally {
        loading.value = false
      }
    }

    async function open(item: MessageItem) {
      active.value = item
      detailOpen.value = true
      linkNotice.value = targetMessage(item)
      busy.value = true
      try {
        const detail = await messagesApi.getMessage(item.id)
        active.value = detail
        linkNotice.value = targetMessage(detail)
        if (!detail.readAt) {
          const read = await messagesApi.markMessageRead(detail.id)
          active.value = read
          linkNotice.value = targetMessage(read)
          const index = items.value.findIndex((entry) => entry.id === read.id)
          if (index >= 0) items.value[index] = read
          if (unreadCount.value !== null) unreadCount.value = Math.max(0, unreadCount.value - 1)
        }
      } catch (error) {
        if (error instanceof ApiError && error.code === 40400) {
          ElMessage.error('这条消息已不存在或不可访问。')
          detailOpen.value = false
          active.value = null
          await load({ preservePage: true })
        } else {
          ElMessage.error(errorMessage(error))
        }
      } finally {
        busy.value = false
      }
    }

    async function remove(item: MessageItem) {
      try {
        await ElMessageBox.confirm(
          '删除后不再显示这条通知，也不会影响报名或成绩。确定删除吗？',
          '删除消息',
          {
            confirmButtonText: '确认删除',
            cancelButtonText: '取消',
            type: 'warning',
          },
        )
      } catch {
        return
      }
      busy.value = true
      try {
        await messagesApi.deleteMessage(item.id)
        if (detailOpen.value && active.value?.id === item.id) {
          detailOpen.value = false
          active.value = null
        }
        ElMessage.success('消息已删除')
        await load({ preservePage: true })
      } catch (error) {
        if (error instanceof ApiError && error.code === 40400) {
          ElMessage.error('这条消息已不存在或不可访问。')
          await load({ preservePage: true })
        } else {
          ElMessage.error(errorMessage(error))
        }
      } finally {
        busy.value = false
      }
    }

    watch([status, pageSize], () => {
      void load()
    })
    watch(pageNum, () => {
      void load({ preservePage: true })
    })
    onMounted(() => {
      void load()
    })

    return {
      status,
      pageNum,
      pageSize,
      total,
      items,
      unreadCount,
      loading,
      detailOpen,
      active,
      linkNotice,
      busy,
      pageCount,
      targetMessage,
      load,
      open,
      remove,
      formatTime,
    }
  },
})
</script>

<template>
  <section class="messages-page">
    <header class="messages-header">
      <div>
        <h1>我的消息</h1>
        <p class="messages-subtitle">
          报名、赛程变更、结算与成绩更正通知
          <span v-if="unreadCount !== null" class="unread-pill">{{ unreadCount }} 条未读</span>
          <span v-else class="unread-pill is-unknown">未读状态待刷新</span>
        </p>
      </div>
      <el-button :disabled="loading" @click="load({ preservePage: true })">刷新</el-button>
    </header>

    <div class="messages-toolbar">
      <el-radio-group v-model="status" aria-label="按已读状态筛选">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button value="UNREAD">未读</el-radio-button>
        <el-radio-button value="READ">已读</el-radio-button>
      </el-radio-group>
      <el-select v-model="pageSize" aria-label="每页条数" class="page-size">
        <el-option :value="10" label="每页 10 条" />
        <el-option :value="20" label="每页 20 条" />
        <el-option :value="50" label="每页 50 条" />
      </el-select>
    </div>

    <div v-if="loading && items.length === 0" class="message-state" role="status">
      正在加载消息…
    </div>
    <div v-else-if="items.length === 0" class="message-state" role="status">
      {{
        status === 'UNREAD'
          ? '当前没有未读消息。'
          : status === 'READ'
            ? '当前没有已读消息。'
            : '还没有系统消息。'
      }}
    </div>
    <ul v-else class="message-list">
      <li v-for="item in items" :key="item.id" class="message-row">
        <button type="button" class="message-open" @click="open(item)">
          <span class="message-title">{{ item.title }}</span>
          <span class="message-summary">{{ item.summary }}</span>
          <span class="message-meta">
            <span class="read-tag" :class="{ 'is-unread': !item.readAt }">
              {{ item.readAt ? '已读' : '未读' }}
            </span>
            <time :datetime="item.createdAt">{{ formatTime(item.createdAt) }}</time>
          </span>
        </button>
        <el-button
          type="danger"
          text
          :disabled="busy"
          :aria-label="`删除消息：${item.title}`"
          @click="remove(item)"
        >
          删除
        </el-button>
      </li>
    </ul>

    <div v-if="total > 0" class="messages-pagination">
      <el-pagination
        v-model:current-page="pageNum"
        :page-size="pageSize"
        :total="total"
        layout="prev, pager, next"
        background
      />
      <span class="page-summary">共 {{ total }} 条，第 {{ pageNum }} / {{ pageCount }} 页</span>
    </div>

    <el-dialog v-model="detailOpen" :title="active?.title ?? '消息详情'" width="min(560px, 92vw)">
      <div v-if="active" class="detail-body">
        <p class="detail-summary">{{ active.summary }}</p>
        <p class="detail-meta">
          {{ formatTime(active.createdAt) }}
          <span :class="{ 'is-unread': !active.readAt }">{{
            active.readAt ? '已读' : '未读'
          }}</span>
        </p>
        <p v-if="linkNotice" class="link-notice" role="status">{{ linkNotice }}</p>
        <p v-else-if="busy" class="link-notice" role="status">正在确认消息状态…</p>
      </div>
      <template #footer>
        <el-button @click="detailOpen = false">关闭</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.messages-page {
  display: flex;
  flex-direction: column;
  gap: 20px;
}
.messages-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
}
.messages-header h1 {
  margin: 0;
  font-size: 1.5rem;
  line-height: 1.3;
}
.messages-subtitle {
  margin: 6px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 0.9rem;
}
.unread-pill {
  margin-left: 10px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-weight: 600;
}
.unread-pill.is-unknown,
.detail-meta .is-unread {
  color: var(--el-color-warning-dark);
}
.messages-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.page-size {
  width: 140px;
}
.message-state {
  padding: 40px 16px;
  border: 1px dashed var(--el-border-color);
  border-radius: 8px;
  text-align: center;
  color: var(--el-text-color-secondary);
}
.message-list {
  margin: 0;
  padding: 0;
  list-style: none;
  border-top: 1px solid var(--el-border-color-lighter);
}
.message-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 4px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.message-row:has(.is-unread) {
  background: var(--el-color-primary-light-9);
}
.message-open {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  padding: 0;
  border: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
}
.message-open:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 3px;
}
.message-title {
  font-size: 1rem;
  font-weight: 600;
}
.message-summary {
  color: var(--el-text-color-regular);
  font-size: 0.9rem;
  line-height: 1.5;
  overflow-wrap: anywhere;
}
.message-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--el-text-color-secondary);
  font-size: 0.8rem;
}
.read-tag {
  color: var(--el-text-color-secondary);
}
.read-tag.is-unread {
  font-weight: 600;
}
.messages-pagination {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.page-summary {
  color: var(--el-text-color-secondary);
  font-size: 0.85rem;
}
.detail-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.detail-summary {
  margin: 0;
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.detail-meta {
  margin: 0;
  display: flex;
  gap: 12px;
  color: var(--el-text-color-secondary);
  font-size: 0.85rem;
}
.link-notice {
  margin: 0;
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-regular);
  font-size: 0.9rem;
}
@media (max-width: 640px) {
  .messages-header {
    align-items: flex-start;
    flex-direction: column;
  }
  .message-open {
    gap: 6px;
  }
}
</style>
