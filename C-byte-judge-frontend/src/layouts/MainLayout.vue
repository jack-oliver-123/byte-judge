<script setup lang="ts">
import { computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { errorMessage } from '@/lib/poll'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const unreadLabel = computed(() =>
  auth.unreadCount === null ? '' : auth.unreadCount > 99 ? '99+' : String(auth.unreadCount),
)
watch(
  () => route.fullPath,
  (path) => {
    if (path.startsWith('/messages') && auth.identity) void auth.refreshUnreadCount()
  },
  { immediate: true },
)

async function onCommand(command: string) {
  if (command === 'profile') {
    await router.push('/profile')
    return
  }
  if (command !== 'logout') return
  try {
    await auth.logout()
    ElMessage.success('已退出登录')
    await router.push('/login')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  }
}
</script>

<template>
  <el-container class="app-shell">
    <el-header class="app-header">
      <el-menu mode="horizontal" router :default-active="$route.path" class="app-menu">
        <el-menu-item index="/problems">题库</el-menu-item>
        <el-menu-item index="/contests">竞赛</el-menu-item>
        <el-menu-item v-if="auth.identity" index="/my-contests">我的竞赛</el-menu-item>
        <el-menu-item v-if="auth.identity" index="/submissions">提交历史</el-menu-item>
        <el-menu-item v-if="auth.identity" index="/messages">
          我的消息
          <span v-if="unreadLabel" class="unread-badge" :aria-label="`${auth.unreadCount} 条未读`">
            {{ unreadLabel }}
          </span>
        </el-menu-item>
        <el-menu-item v-if="auth.identity" index="/statistics">学习统计</el-menu-item>
      </el-menu>
      <div class="header-actions">
        <el-dropdown v-if="auth.identity" trigger="click" @command="onCommand">
          <span class="user-entry">{{ auth.identity.account }}</span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="profile">个人资料</el-dropdown-item>
              <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button v-else type="primary" @click="router.push('/login')">登录</el-button>
      </div>
    </el-header>
    <el-main class="app-main">
      <router-view />
    </el-main>
  </el-container>
</template>

<style scoped>
.app-shell {
  min-height: 100vh;
}
.app-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
  border-bottom: 1px solid var(--el-border-color);
}
.app-menu {
  flex: 1;
  border-bottom: none;
}
.header-actions {
  display: flex;
  align-items: center;
}
.unread-badge {
  margin-left: 6px;
  padding: 0 6px;
  border-radius: 999px;
  background: var(--el-color-danger);
  color: #fff;
  font-size: 0.72rem;
  line-height: 18px;
}
.user-entry {
  cursor: pointer;
  color: var(--el-color-primary);
  outline: none;
}
.app-main {
  max-width: 1180px;
  width: 100%;
  margin: 0 auto;
  padding: 24px 20px 48px;
}
</style>
