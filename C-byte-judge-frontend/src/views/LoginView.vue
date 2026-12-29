<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { errorAction } from '@/lib/error-action'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const busy = ref(false)
const serverError = ref('')
const form = reactive({ account: '', password: '' })

onMounted(async () => {
  if (!auth.ready) await auth.restore()
  if (auth.identity && !route.query.relogin) await router.replace('/problems')
})

function validate(): string | null {
  const account = form.account.trim()
  if (!/^[A-Za-z0-9_]{4,32}$/.test(account)) return '账号为 4–32 位字母、数字或下划线。'
  const passwordLength = [...form.password].length
  if (passwordLength < 8 || passwordLength > 64) return '密码为 8–64 个字符。'
  return null
}

async function submit() {
  const problem = validate()
  if (problem) {
    serverError.value = problem
    return
  }
  serverError.value = ''
  busy.value = true
  try {
    await auth.login(form.account.trim(), form.password)
    ElMessage.success('登录成功')
    const redirect = route.query.redirect
    await router.replace(
      typeof redirect === 'string' && redirect.startsWith('/') && !redirect.startsWith('//')
        ? redirect
        : '/problems',
    )
  } catch (error) {
    serverError.value = errorAction(error).message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <el-card class="auth-card">
      <template #header>
        <div>
          <h2>Byte Judge 登录</h2>
          <p class="subtitle">使用账户密码登录，或注册新的普通用户账户。</p>
        </div>
      </template>
      <el-form label-width="80px" @submit.prevent="submit">
        <el-form-item label="账号">
          <el-input
            v-model="form.account"
            autocomplete="username"
            placeholder="4–32 位字母、数字或下划线"
          />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            type="password"
            autocomplete="current-password"
            show-password
          />
        </el-form-item>
        <el-alert v-if="serverError" type="error" :closable="false" show-icon class="error-alert">
          {{ serverError }}
        </el-alert>
        <el-form-item>
          <el-button type="primary" native-type="submit" :loading="busy" class="submit-btn">
            登录
          </el-button>
        </el-form-item>
        <div class="register-link">
          还没有账户？<router-link to="/register">注册普通用户</router-link>
        </div>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.auth-page {
  display: flex;
  justify-content: center;
  padding: 48px 16px;
}
.auth-card {
  width: 100%;
  max-width: 420px;
}
.auth-card h2 {
  margin: 0;
  font-size: 20px;
}
.subtitle {
  margin: 4px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.error-alert {
  margin-bottom: 16px;
}
.submit-btn {
  width: 100%;
}
.register-link {
  text-align: center;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.register-link a {
  color: var(--el-color-primary);
  text-decoration: none;
  margin-left: 4px;
}
</style>
