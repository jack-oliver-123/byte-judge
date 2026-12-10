<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import ProblemConflictPanel from '@/components/ProblemConflictPanel.vue'
import ProblemArtifacts from '@/components/ProblemArtifacts.vue'
import ProblemProgram from '@/components/ProblemProgram.vue'
import ProblemValidation from '@/components/ProblemValidation.vue'
import ProblemPublication from '@/components/ProblemPublication.vue'
import MarkdownEditor from '@/components/MarkdownEditor.vue'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { useAuthStore } from '@/stores/auth'
import { useDraftSession } from '@/features/draft/use-draft-session'
import { registerEditingLeaveState } from '@/lib/editing-guard'
import { isDraftReadOnly, publishedReadOnlyNote } from '@/lib/publication'
import { rememberPublished } from '@/lib/publication-history'
import { difficultyLabels, unsetDifficultyLabel } from '@/lib/problem-options'
import { resourceFields, textFields } from '@/lib/problem-fields'
import type { ValidationStatusDetail } from '@/types/api'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
// D4 未冻结 environmentId 的具体取值（规格 004 R4），由部署配置注入，不在前端硬编码。
// 校验与发布共用同一个标识：两边不一致时服务端会以 ENVIRONMENT_MISMATCH 拒绝。
const validationEnvironmentId = import.meta.env.VITE_VALIDATION_ENVIRONMENT_ID ?? ''
const session = useDraftSession(auth, { environmentId: validationEnvironmentId })
const {
  detail,
  form,
  loading,
  saving,
  stopped,
  dirty,
  frozen,
  status,
  message,
  errors,
  csrfExpired,
} = session.editor
const { conflict, confirmMerge, discardConflict } = session.review
const {
  restore,
  incompatible,
  cacheNotice,
  copied,
  copyText,
  copyFallback,
  restoreDraft,
  discardRestore,
} = session.cache
const { authLost, pending, verifying, recheckPending, openLoginRequired } = session.recovery
const {
  disabled: uploadDisabled,
  uploading,
  needsRefresh: uploadPending,
  message: uploadMessage,
  registeredId: registeredArtifactId,
  register: registerArtifact,
  recheck: recheckArtifacts,
  maintaining,
  maintenanceMessage,
  maintenancePending,
  replace: replaceArtifact,
  remove: deleteArtifact,
  reorder: reorderArtifacts,
  recheckMaintenance,
} = session.artifacts
const artifactMessage = computed(() =>
  [uploadMessage.value, maintenanceMessage.value].filter(Boolean).join(' '),
)
const {
  current: program,
  uploading: programBusy,
  message: programMessage,
  needsRefresh: programPending,
  upload: uploadProgram,
  replace: replaceProgram,
  remove: deleteProgram,
  recheck: recheckProgram,
} = session.program
const {
  cacheNow,
  writing,
  hasUnsavedWork,
  logoutState,
  shouldWarnBeforeUnload,
  leaveConfirmation,
} = session.navigation
const {
  state: publicationState,
  loading: publicationLoading,
  busy: publicationBusy,
  message: publicationMessage,
  failure: publicationFailure,
  needsConfirm: publicationNeedsConfirm,
  blocked: publicationBlocked,
  publish: publishProblem,
  withdraw: withdrawProblem,
  recheck: recheckPublication,
} = session.publication
const formElement = ref<HTMLFormElement | null>(null)
const conflictVisible = ref(true)
// 校验区块自己读取并轮询当前轮次，这里只接收它的结论，供发布前置条件使用。
const validation = ref<ValidationStatusDetail | null>(null)

// 已发布题目按只读处理，原因见 lib/publication.ts 的 publishedReadOnlyNote。
const readOnly = computed(() => (detail.value ? isDraftReadOnly(detail.value.status) : false))
const readOnlyNote = computed(() => (detail.value ? publishedReadOnlyNote(detail.value.status) : null))
const publishing = computed(() => publicationBusy.value !== null)
const locked = computed(() => frozen.value || readOnly.value)

function load() {
  return session.load(String(route.params.id))
}

// 详情带 everPublished：回到题库列表时，这一项证据让下架后的题目显示「已下架」而不是草稿。
watch(
  detail,
  (value) => {
    if (value?.everPublished) rememberPublished(value.id)
  },
  { immediate: true },
)

function onValidationStatus(value: ValidationStatusDetail | null) {
  validation.value = value
}

function gotoValidation() {
  document.getElementById('validation-heading')?.scrollIntoView({ block: 'center' })
}

// 闸门提示「刷新」时只在没有本地改动时重新读取，避免覆盖尚未保存的输入。
function reloadDraftAfterGate() {
  if (dirty.value || conflict.value) {
    session.editor.message.value =
      '当前有尚未保存的修改或未处理的冲突，未自动刷新。请先保存草稿或处理冲突，再重新读取服务器内容。'
    return
  }
  void load()
}

async function save() {
  if ((await session.editor.save()) !== 'invalid') return
  await nextTick()
  Array.from(formElement.value?.querySelectorAll<HTMLElement>('[aria-invalid="true"]') ?? [])
    .find((element) => element.getClientRects().length > 0)
    ?.focus()
}

function discardIncompatible() {
  if (window.confirm('确认放弃这份不兼容的暂存？建议先复制需要保留的内容。'))
    session.cache.discardIncompatible()
}

function copyAll() {
  return session.cache.copyAll((text) => navigator.clipboard.writeText(text))
}

function relogin() {
  cacheNow()
  router.push({ name: 'login', query: { redirect: route.fullPath, relogin: '1' } })
}

function onReplace(value: { artifactId: string; file: File }) {
  return replaceArtifact(value.artifactId, value.file)
}

function onValidationConflict(requestId: string | null) {
  session.recovery.onValidationConflict(String(route.params.id), requestId)
}

function canLeave() {
  cacheNow()
  if (auth.leaving) return true
  if (writing.value) return false
  return !hasUnsavedWork.value || window.confirm(leaveConfirmation())
}

function beforeUnload(event: BeforeUnloadEvent) {
  cacheNow()
  if (shouldWarnBeforeUnload.value) {
    event.preventDefault()
    event.returnValue = ''
  }
}

watch(conflict, () => {
  conflictVisible.value = true
})
registerEditingLeaveState(logoutState)
onBeforeRouteLeave(canLeave)
onBeforeRouteUpdate(canLeave)
watch(() => route.params.id, load, { immediate: true })
window.addEventListener('beforeunload', beforeUnload)
onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', beforeUnload)
})
</script>

<template>
  <section class="editor">
    <header>
      <div>
        <h1>编辑题目草稿</h1>
        <p>允许先保存不完整草稿，再逐步完善内容。</p>
      </div>
      <Button
        variant="outline"
        :disabled="writing"
        @click="router.push({ name: 'problems', query: route.query })"
        >返回题库</Button
      >
    </header>
    <p v-if="loading" role="status">正在读取草稿…</p>
    <p v-if="readOnlyNote" class="notice" role="status">{{ readOnlyNote }}</p>
    <p v-if="message" class="error" role="alert">{{ message }}</p>
    <p v-if="cacheNotice" class="notice" role="status">{{ cacheNotice }}</p>
    <p v-if="copied" class="notice" role="status">{{ copied }}</p>
    <section v-if="incompatible" class="restore" aria-label="不兼容暂存">
      <p>这份暂存仅供复制，不会写入当前表单。放弃后可为当前编辑重新暂存。</p>
      <div class="actions">
        <Button type="button" variant="outline" @click="copyAll">复制不兼容暂存</Button>
        <Button type="button" variant="outline" @click="discardIncompatible">放弃不兼容暂存</Button>
      </div>
    </section>
    <section v-if="restore" class="restore" aria-labelledby="restore-title">
      <h2 id="restore-title">发现本标签页暂存的修改</h2>
      <p>
        暂存基于草稿修订号 {{ restore.draft.revision }}，服务器当前为修订号
        {{ restore.reviewed.revision }}。恢复后内容不会自动保存。
      </p>
      <div class="actions">
        <Button type="button" @click="restoreDraft">恢复暂存内容</Button>
        <Button type="button" variant="outline" @click="discardRestore">放弃暂存</Button>
      </div>
    </section>
    <Button v-if="!loading && !detail" variant="outline" @click="load">重新读取草稿</Button>
    <Button v-if="!loading && !detail && authLost" type="button" @click="relogin"
      >重新登录并返回本页</Button
    >
    <p v-if="conflict && artifactMessage" class="notice" role="status">{{ artifactMessage }}</p>
    <ProblemConflictPanel
      v-if="detail && conflict"
      v-show="conflictVisible"
      :key="`${conflict.server.id}-${conflict.server.revision}`"
      :local="conflict.local"
      :local-revision="conflict.localRevision"
      :server="conflict.server"
      :reviewed="conflict.reviewed"
      @confirm="confirmMerge"
      @discard="discardConflict"
      @cancel="conflictVisible = false"
    />
    <div v-if="conflict" class="actions">
      <Button v-if="!conflictVisible" type="button" @click="conflictVisible = true"
        >继续对照差异</Button
      >
      <Button type="button" variant="outline" @click="copyAll">复制全部本地字段</Button>
      <textarea
        v-if="copyFallback"
        class="copy"
        readonly
        rows="6"
        aria-label="可复制内容"
        :value="copyText"
        @focus="($event.target as HTMLTextAreaElement).select()"
      ></textarea>
    </div>
    <form v-if="detail && !conflict" ref="formElement" novalidate @submit.prevent="save">
      <p class="metadata">
        题号 {{ detail.problemNo }} · 草稿修订号 {{ detail.revision }} · 更新时间
        {{ detail.updatedAt ?? '—' }}
      </p>
      <p role="status" aria-live="polite">{{ status }}</p>
      <fieldset :disabled="locked">
        <legend>基本信息</legend>
        <div class="field">
          <Label for="draft-title">标题</Label
          ><Input
            id="draft-title"
            v-model="form.title"
            :aria-invalid="!!errors.title"
            aria-describedby="error-title"
          />
          <p id="error-title" class="error">{{ errors.title }}</p>
        </div>
        <div class="field">
          <Label for="draft-difficulty">难度</Label>
          <Select
            :model-value="form.difficulty || 'UNSET'"
            :disabled="locked"
            @update:model-value="form.difficulty = $event === 'UNSET' ? '' : String($event)"
          >
            <SelectTrigger id="draft-difficulty"><SelectValue /></SelectTrigger>
            <SelectContent>
              <SelectItem value="UNSET">{{ unsetDifficultyLabel }}</SelectItem>
              <SelectItem v-for="(label, value) in difficultyLabels" :key="value" :value="value">
                {{ label }}
              </SelectItem>
            </SelectContent>
          </Select>
        </div>
        <div class="field">
          <p id="draft-tags-label">标签（最多 5 个，每个独立填写）</p>
          <div v-for="(_, index) in form.tags" :key="index" class="field">
            <Label :for="`draft-tag-${index}`">标签 {{ index + 1 }}</Label>
            <Textarea
              :id="`draft-tag-${index}`"
              v-model="form.tags[index]"
              :rows="2"
              :aria-invalid="!!errors.tags"
              aria-describedby="error-tags"
            />
            <Button
              type="button"
              variant="outline"
              :aria-label="`删除标签 ${index + 1}`"
              @click="form.tags.splice(index, 1)"
            >
              删除标签
            </Button>
          </div>
          <Button
            type="button"
            variant="outline"
            :disabled="form.tags.length >= 5"
            @click="form.tags.push('')"
          >
            添加标签
          </Button>
          <p id="error-tags" class="error">{{ errors.tags }}</p>
        </div>
      </fieldset>
      <fieldset :disabled="locked">
        <legend>题面与说明</legend>
        <div v-for="field in textFields" :key="field.key" class="field">
          <MarkdownEditor
            :id="`draft-${field.key}`"
            v-model="form[field.key]"
            :label="field.label"
            :disabled="locked"
            :error="errors[field.key]"
            :rows="field.key === 'statement' ? 12 : 5"
          />
        </div>
      </fieldset>
      <fieldset :disabled="locked">
        <legend>资源限制（可分别留空）</legend>
        <div class="resources">
          <div v-for="field in resourceFields" :key="field.key" class="field">
            <Label :for="`draft-${field.key}`">{{ field.label }}</Label
            ><Input
              :id="`draft-${field.key}`"
              v-model="form[field.key]"
              inputmode="numeric"
              :aria-invalid="!!errors[field.key]"
              :aria-describedby="`error-${field.key}`"
            />
            <p :id="`error-${field.key}`" class="error">{{ errors[field.key] }}</p>
          </div>
        </div>
      </fieldset>
      <footer>
        <p v-if="cacheNotice">{{ cacheNotice }}</p>
        <p v-else>修改会在输入后 1 秒内暂存到当前标签页，仍须手动保存到服务器。</p>
        <div class="actions">
          <Button type="button" variant="outline" @click="copyAll">复制全部字段</Button>
          <Button
            v-if="pending"
            type="button"
            variant="outline"
            :disabled="saving || verifying"
            @click="recheckPending"
            >{{ verifying ? '正在读取服务器…' : '重新确认保存结果' }}</Button
          >
          <Button v-if="authLost" type="button" @click="relogin">重新登录并返回本页</Button>
          <Button type="submit" :disabled="!dirty || locked || stopped || restore || publishing">{{
            saving ? '正在保存…' : '保存草稿'
          }}</Button>
        </div>
        <p v-if="pending" role="alert">
          保存结果待确认。服务器内容读取完成前不能继续编辑或保存，也不会自动重发原保存请求。
        </p>
        <p v-if="authLost" role="alert">重新登录后请确认是否恢复暂存内容；系统不会自动保存。</p>
        <p v-if="csrfExpired" class="error">
          安全校验曾失效。下次保存会先获取最新安全凭据，不会自动重放原请求。
        </p>
      </footer>
      <textarea
        v-if="copyFallback"
        class="copy"
        readonly
        rows="6"
        aria-label="可复制内容"
        :value="copyText"
        @focus="($event.target as HTMLTextAreaElement).select()"
      ></textarea>
    </form>
    <ProblemArtifacts
      v-if="detail"
      v-show="!conflict"
      :key="detail.id"
      :artifacts="detail.artifacts"
      :disabled="uploadDisabled || readOnly"
      :busy="uploading"
      :can-refresh="!!uploadPending && !authLost"
      :message="artifactMessage"
      :registered-id="registeredArtifactId"
      :maintenance-busy="maintaining"
      :can-recheck-maintenance="!!maintenancePending && !authLost"
      @upload="registerArtifact"
      @refresh="recheckArtifacts"
      @replace="onReplace"
      @remove="deleteArtifact"
      @reorder="reorderArtifacts"
      @recheck-maintenance="recheckMaintenance"
    />
    <ProblemProgram
      v-if="detail"
      v-show="!conflict"
      :key="`program-${detail.id}`"
      :program="program"
      :disabled="uploadDisabled || readOnly"
      :busy="programBusy"
      :can-refresh="!!programPending && !authLost"
      :message="programMessage"
      @upload="uploadProgram"
      @replace="replaceProgram"
      @remove="deleteProgram"
      @recheck="recheckProgram"
    />
    <ProblemValidation
      v-if="detail"
      v-show="!conflict"
      :key="detail.id"
      :problem-id="detail.id"
      :revision="detail.revision"
      :disabled="frozen || stopped || authLost || readOnly"
      :environment-id="validationEnvironmentId"
      @login-required="openLoginRequired"
      @revision-conflict="onValidationConflict"
      @status-change="onValidationStatus"
    />
    <ProblemPublication
      v-if="detail"
      v-show="!conflict"
      :key="`publication-${detail.id}`"
      :problem-no="detail.problemNo"
      :title="detail.title"
      :revision="detail.revision"
      :status="detail.status"
      :environment-id="validationEnvironmentId"
      :validation="validation"
      :has-program="!!program"
      :dirty="dirty"
      :disabled="frozen || stopped || authLost"
      :state="publicationState"
      :loading="publicationLoading"
      :busy="publicationBusy"
      :message="publicationMessage"
      :failure="publicationFailure"
      :needs-confirm="publicationNeedsConfirm"
      :blocked="publicationBlocked"
      @publish="publishProblem"
      @withdraw="withdrawProblem"
      @recheck="recheckPublication"
      @reload-draft="reloadDraftAfterGate"
      @goto-validation="gotoValidation"
    />
  </section>
</template>

<style scoped>
.editor {
  max-width: 1000px;
  margin: auto;
}
header,
footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}
h1 {
  font-size: 24px;
  font-weight: 650;
}
legend {
  font-size: 16px;
  font-weight: 600;
}
header p,
.metadata,
footer p {
  color: var(--muted-text);
  font-size: 13px;
}
form {
  display: grid;
  gap: 20px;
  margin-top: 24px;
}
fieldset {
  min-width: 0;
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 20px;
}
legend {
  padding: 0 8px;
}
.field {
  min-width: 0;
  display: grid;
  gap: 8px;
  margin-bottom: 14px;
}
textarea,
select {
  width: 100%;
  border: 1px solid var(--border);
  border-radius: 6px;
  padding: 8px 12px;
  background: var(--background);
  font: inherit;
}
textarea {
  resize: vertical;
}
textarea:focus-visible,
select:focus-visible {
  outline: 2px solid var(--primary);
  outline-offset: 2px;
}
.resources {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}
.error {
  color: var(--destructive, #b42318);
  font-size: 13px;
  overflow-wrap: anywhere;
}
.notice {
  border-radius: 8px;
  padding: 10px 12px;
  background: var(--muted, #f6f6f4);
  font-size: 13px;
}
.restore {
  display: grid;
  gap: 10px;
  margin-top: 20px;
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 16px;
}
.restore h2 {
  font-size: 16px;
  font-weight: 650;
}
.restore p {
  color: var(--muted-text);
  font-size: 13px;
}
.actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
.copy {
  width: 100%;
  border: 1px solid var(--border);
  border-radius: 6px;
  padding: 8px 12px;
  background: var(--background);
  font: inherit;
  font-size: 12px;
}
@media (max-width: 760px) {
  .resources {
    grid-template-columns: 1fr;
  }
}
</style>
