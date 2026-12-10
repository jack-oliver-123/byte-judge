<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { errorAction } from '@/lib/error-action'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const mode = ref<'login' | 'register'>('login')
const busy = ref(false)
const serverError = ref('')
const form = reactive({ account: '', password: '', confirm: '' })

onMounted(async () => {
  if (!auth.ready) await auth.restore()
  if (auth.identity && !route.query.relogin) await router.replace('/problems')
})

function validate(): string | null {
  const account = form.account.trim()
  if (!/^[A-Za-z0-9_]{4,32}$/.test(account)) return '账号为 4–32 位字母、数字或下划线。'
  const passwordLength = [...form.password].length
  if (passwordLength < 8 || passwordLength > 64) return '密码为 8–64 个字符。'
  if (mode.value === 'register' && form.password !== form.confirm) {
    return '两次输入的密码不一致。'
  }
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
    if (mode.value === 'login') {
      await auth.login(form.account.trim(), form.password)
    } else {
      await auth.register(form.account.trim(), form.password, form.confirm)
    }
    ElMessage.success(mode.value === 'login' ? '登录成功' : '注册成功')
    const redirect = route.query.redirect
    await router.replace(
      typeof redirect === 'string' && redirect.startsWith('/') ? redirect : '/problems',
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
      <template #header><h2>Byte Judge</h2></template>
      <el-tabs v-model="mode">
        <el-tab-pane label="登录" name="login" />
        <el-tab-pane label="注册" name="register" />
      </el-tabs>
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
            :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
            show-password
          />
        </el-form-item>
        <el-form-item v-if="mode === 'register'" label="确认密码">
          <el-input v-model="form.confirm" type="password" autocomplete="new-password" show-password />
        </el-form-item>
        <el-alert v-if="serverError" type="error" :closable="false" show-icon class="error-alert">
          {{ serverError }}
        </el-alert>
        <el-form-item>
          <el-button type="primary" native-type="submit" :loading="busy" class="submit-btn">
            {{ mode === 'login' ? '登录' : '注册' }}
          </el-button>
        </el-form-item>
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
.error-alert {
  margin-bottom: 16px;
}
.submit-btn {
  width: 100%;
}
</style>
