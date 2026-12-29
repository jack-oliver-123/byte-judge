<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { register } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import { errorAction } from '@/lib/error-action'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const busy = ref(false)
const serverError = ref('')
const form = reactive({ account: '', password: '', confirmation: '' })

onMounted(async () => {
  if (!auth.ready) await auth.restore()
  if (auth.identity && !route.query.relogin) await router.replace('/problems')
})

function validate(): string | null {
  const account = form.account.trim()
  if (!/^[A-Za-z0-9_]{4,32}$/.test(account)) return '账号为 4–32 位字母、数字或下划线。'
  const passwordLength = [...form.password].length
  if (passwordLength < 8 || passwordLength > 64) return '密码为 8–64 个字符。'
  if (form.password !== form.confirmation) return '两次输入的密码不一致。'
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
    await register(form.account.trim(), form.password, form.confirmation)
    ElMessage.success('注册成功，请登录')
    await router.replace('/login')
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
          <h2>注册普通用户</h2>
          <p class="subtitle">注册成功后返回登录页，使用新账户登录。</p>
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
            autocomplete="new-password"
            show-password
          />
        </el-form-item>
        <el-form-item label="确认密码">
          <el-input
            v-model="form.confirmation"
            type="password"
            autocomplete="new-password"
            show-password
          />
        </el-form-item>
        <el-alert v-if="serverError" type="error" :closable="false" show-icon class="error-alert">
          {{ serverError }}
        </el-alert>
        <el-form-item>
          <el-button type="primary" native-type="submit" :loading="busy" class="submit-btn">
            注册
          </el-button>
        </el-form-item>
        <div class="auth-link">
          已有账户？<router-link to="/login">返回登录</router-link>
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
.auth-link {
  text-align: center;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.auth-link a {
  color: var(--el-color-primary);
  text-decoration: none;
  margin-left: 4px;
}
</style>
