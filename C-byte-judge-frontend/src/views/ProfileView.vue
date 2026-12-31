<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { changePassword, getProfile, updateProfile } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import { errorAction, hasApiCode, ApiCode } from '@/lib/error-action'
import { errorMessage } from '@/lib/poll'
import { ApiError } from '@/api/http'
import type { UserProfile } from '@/types/api'

/** 40900 在自助资料/密码流程中表示并发旧修订，不是“请先退出登录”。 */
function profileError(error: unknown): string {
  if (hasApiCode(error, ApiCode.Conflict)) return '资料或密码已在其他会话被修改，请刷新后重试。'
  if (error instanceof ApiError && error.code !== 0) return errorAction(error).message
  return errorMessage(error)
}

const router = useRouter()
const auth = useAuthStore()
const profile = ref<UserProfile | null>(null)
const loading = ref(false)
const savingProfile = ref(false)
const savingPassword = ref(false)
const notice = ref('')
const form = reactive({ nickname: '', bio: '', phone: '' })
// 后端字段叫 confirmation；本地仍显示“确认新密码”。
const passwordForm = reactive({ oldPassword: '', newPassword: '', confirmation: '' })

async function load() {
  loading.value = true
  try {
    profile.value = await getProfile()
    form.nickname = profile.value.nickname ?? ''
    form.bio = profile.value.bio ?? ''
    form.phone = profile.value.phone ?? ''
  } catch (error) {
    notice.value = profileError(error)
  } finally {
    loading.value = false
  }
}

async function saveProfile() {
  const length = [...form.nickname.trim()].length
  if (length < 1 || length > 30) {
    notice.value = '昵称为 1–30 个字符。'
    return
  }
  if ([...form.bio].length > 500) {
    notice.value = '简介最多 500 个字符。'
    return
  }
  const phone = form.phone.trim()
  if (phone && !/^\+?[0-9]{7,15}$/.test(phone)) {
    notice.value = '联系手机号需为 7–15 位数字，可有一个前置 +。'
    return
  }
  savingProfile.value = true
  notice.value = ''
  try {
    profile.value = await updateProfile({
      nickname: form.nickname.trim(),
      bio: form.bio || null,
      phone: phone || null,
    })
    form.phone = profile.value.phone ?? ''
    ElMessage.success('资料已保存')
  } catch (error) {
    notice.value = profileError(error)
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
  if (passwordForm.newPassword !== passwordForm.confirmation) {
    notice.value = '两次输入的新密码不一致。'
    return
  }
  savingPassword.value = true
  notice.value = ''
  try {
    await changePassword({
      oldPassword: passwordForm.oldPassword,
      newPassword: passwordForm.newPassword,
      confirmation: passwordForm.confirmation,
    })
    ElMessage.success('密码已修改，请重新登录')
    // 修改密码会撤销所有旧会话，本地身份与路由守卫必须同步失效。
    auth.requireLoginError()
    await router.push({ name: 'login', query: { relogin: '1' } })
  } catch (error) {
    notice.value = profileError(error)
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
        <el-form-item label="账号">{{ auth.identity?.account ?? '—' }}</el-form-item>
        <el-form-item label="昵称">
          <el-input v-model="form.nickname" maxlength="30" />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="form.bio" type="textarea" :rows="3" maxlength="500" />
        </el-form-item>
        <el-form-item label="联系手机号">
          <el-input v-model="form.phone" placeholder="选填，留空则清空" />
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
          <el-input v-model="passwordForm.confirmation" type="password" show-password />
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
