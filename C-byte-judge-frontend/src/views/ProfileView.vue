<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { changePassword, getProfile, updateProfile } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import { errorMessage } from '@/lib/poll'
import type { UserProfile } from '@/types/api'

const router = useRouter()
const auth = useAuthStore()
const profile = ref<UserProfile | null>(null)
const loading = ref(false)
const savingProfile = ref(false)
const savingPassword = ref(false)
const notice = ref('')
const form = reactive({ nickname: '', bio: '', phone: '' })
const passwordForm = reactive({ oldPassword: '', newPassword: '', confirm: '' })

async function load() {
  loading.value = true
  try {
    profile.value = await getProfile()
    form.nickname = profile.value.nickname ?? ''
    form.bio = profile.value.bio ?? ''
    form.phone = profile.value.phone ?? ''
  } catch (error) {
    notice.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function saveProfile() {
  if (![...form.nickname].length || [...form.nickname].length > 30) {
    notice.value = '昵称为 1–30 个字符。'
    return
  }
  if ([...form.bio].length > 500) {
    notice.value = '简介最多 500 个字符。'
    return
  }
  if (form.phone && !/^\+?[0-9]{7,15}$/.test(form.phone.trim())) {
    notice.value = '手机号格式不正确。'
    return
  }
  savingProfile.value = true
  notice.value = ''
  try {
    profile.value = await updateProfile({
      nickname: form.nickname.trim(),
      bio: form.bio || null,
      phone: form.phone.trim() || null,
    })
    ElMessage.success('资料已保存')
  } catch (error) {
    notice.value = errorMessage(error)
  } finally {
    savingProfile.value = false
  }
}

async function savePassword() {
  const length = [...passwordForm.newPassword].length
  if (length < 8 || length > 64) {
    notice.value = '新密码为 8–64 个字符。'
    return
  }
  if (passwordForm.newPassword !== passwordForm.confirm) {
    notice.value = '两次输入的新密码不一致。'
    return
  }
  savingPassword.value = true
  notice.value = ''
  try {
    await changePassword({
      oldPassword: passwordForm.oldPassword,
      newPassword: passwordForm.newPassword,
      confirmPassword: passwordForm.confirm,
    })
    ElMessage.success('密码已修改，请重新登录')
    // 修改密码会撤销所有旧会话，本地身份与路由守卫必须同步失效。
    auth.requireLoginError()
    await router.push({ name: 'login', query: { relogin: '1' } })
  } catch (error) {
    notice.value = errorMessage(error)
  } finally {
    savingPassword.value = false
  }
}

onMounted(load)
</script>

<template>
  <div v-loading="loading">
    <h1>个人资料</h1>
    <el-alert v-if="notice" :title="notice" type="warning" show-icon class="block" />
    <el-card header="基本信息" class="block">
      <el-form label-width="80px" @submit.prevent="saveProfile">
        <el-form-item label="账号">{{ profile?.account ?? '—' }}</el-form-item>
        <el-form-item label="昵称">
          <el-input v-model="form.nickname" maxlength="30" />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="form.bio" type="textarea" :rows="3" maxlength="500" />
        </el-form-item>
        <el-form-item label="手机号">
          <el-input v-model="form.phone" placeholder="选填，7–15 位数字，可带 + 前缀" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" native-type="submit" :loading="savingProfile"
            >保存资料</el-button
          >
        </el-form-item>
      </el-form>
    </el-card>

    <el-card header="修改密码" class="block">
      <el-form label-width="100px" @submit.prevent="savePassword">
        <el-form-item label="当前密码">
          <el-input v-model="passwordForm.oldPassword" type="password" show-password />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="passwordForm.newPassword" type="password" show-password />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="passwordForm.confirm" type="password" show-password />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" native-type="submit" :loading="savingPassword"
            >修改密码</el-button
          >
          <span class="hint">修改后所有旧会话将失效。</span>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.block {
  margin-bottom: 16px;
}
.hint {
  margin-left: 12px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
