<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getProblem, getNavigation } from '@/api/problems'
import { getRun, getSubmission, runSolution, submitSolution } from '@/api/submissions'
import { useAuthStore } from '@/stores/auth'
import { clearDrafts, loadDraft, saveDraft, type DraftScope } from '@/lib/draft-cache'
import {
  errorMessage,
  isTerminal,
  newRequestKey,
  POLL_INTERVAL_MS,
  seMessage,
  withTimeout,
} from '@/lib/poll'
import { hasApiCode, ApiCode } from '@/lib/error-action'
import CodeEditor from '@/components/CodeEditor.vue'
import type { ProblemDetail, ProblemNavigation, RunResult, SubmissionDetail } from '@/types/api'

const DEFAULT_SOURCE = `public class Main {
    public static void main(String[] args) {
        // 在此编写 Java 21 代码，入口为无 package 的 Main 类。
    }
}
`

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const problem = ref<ProblemDetail | null>(null)
const navigation = ref<ProblemNavigation | null>(null)
const loading = ref(false)
const source = ref(DEFAULT_SOURCE)
const customInput = ref('')
const running = ref(false)
const submitting = ref(false)
const result = ref<RunResult | SubmissionDetail | null>(null)
const resultKind = ref<'run' | 'submit' | null>(null)
const notice = ref('')

let pollTimer: number | undefined
let pollGeneration = 0
let saveTimer: number | undefined

const owner = computed(() => auth.identity?.userId ?? 'guest')
const draftScope = computed<DraftScope>(() => ({
  owner: owner.value,
  context: 'practice',
  problemId: String(route.params.id),
  versionId: problem.value?.versionId ?? '',
  language: 'JAVA_21',
}))

function stopPolling() {
  if (pollTimer !== undefined) window.clearTimeout(pollTimer)
  pollTimer = undefined
}

function flushSave() {
  if (saveTimer !== undefined) {
    window.clearTimeout(saveTimer)
    saveTimer = undefined
  }
  if (problem.value) saveDraft(draftScope.value, source.value, new Date().toISOString())
}

async function hydrateDraft(detail: ProblemDetail) {
  const accountScope: DraftScope = {
    owner: auth.identity?.userId ?? 'guest',
    context: 'practice',
    problemId: detail.id,
    versionId: detail.versionId,
    language: 'JAVA_21',
  }
  const own = loadDraft(accountScope)
  if (own) {
    source.value = own.source
    return
  }
  if (auth.identity) {
    const guest = loadDraft({ ...accountScope, owner: 'guest' })
    if (guest) {
      try {
        await ElMessageBox.confirm(
          '检测到本标签页的游客草稿。导入后当前账户在该题上的代码将被游客草稿覆盖。',
          '导入游客草稿',
          { confirmButtonText: '导入', cancelButtonText: '不导入', type: 'info' },
        )
        source.value = guest.source
        saveDraft(accountScope, guest.source, new Date().toISOString())
        clearDrafts(
          (scope) =>
            scope.owner === 'guest' &&
            scope.context === 'practice' &&
            scope.problemId === detail.id &&
            scope.versionId === detail.versionId &&
            scope.language === 'JAVA_21',
        )
        return
      } catch {
        // 用户选择不导入，保留游客副本，使用空白模板。
      }
    }
  }
  source.value = DEFAULT_SOURCE
}

function redirectToLogin() {
  auth.requireLoginError()
  void router.push({ name: 'login', query: { redirect: route.fullPath } })
}

function requireLogin(): boolean {
  if (auth.identity) return true
  ElMessage.info('登录后即可运行与提交，当前代码草稿已暂存在本标签页。')
  void router.push({ name: 'login', query: { redirect: route.fullPath } })
  return false
}

function handleError(error: unknown): string {
  if (hasApiCode(error, ApiCode.Unauthenticated)) {
    redirectToLogin()
    return '登录已失效，请重新登录后重试。'
  }
  return errorMessage(error)
}

async function loadProblem() {
  loading.value = true
  flushSave()
  stopPolling()
  result.value = null
  resultKind.value = null
  notice.value = ''
  try {
    const id = String(route.params.id)
    problem.value = await getProblem(id)
    try {
      navigation.value = await getNavigation(id)
    } catch {
      navigation.value = null
    }
    await hydrateDraft(problem.value)
  } catch (error) {
    notice.value = errorMessage(error)
    problem.value = null
  } finally {
    loading.value = false
  }
}

// UX-03：1 秒内自动暂存；保存失败只提示，不阻塞编辑与提交。
watch(source, (value) => {
  if (!problem.value) return
  if (saveTimer !== undefined) window.clearTimeout(saveTimer)
  saveTimer = window.setTimeout(() => {
    saveTimer = undefined
    if (problem.value) saveDraft(draftScope.value, value, new Date().toISOString())
  }, 1000)
})

function currentVerdict(data: RunResult | SubmissionDetail) {
  return 'verdict' in data ? data.verdict : data.effectiveVerdict
}

function schedulePoll(id: string, kind: 'run' | 'submit', generation: number) {
  stopPolling()
  pollTimer = window.setTimeout(() => {
    void refresh(id, kind, generation)
  }, POLL_INTERVAL_MS)
}

async function refresh(id: string, kind: 'run' | 'submit', generation: number) {
  if (generation !== pollGeneration) return
  const timeout = withTimeout(undefined, 15000)
  try {
    const data =
      kind === 'run' ? await getRun(id, timeout.signal) : await getSubmission(id, timeout.signal)
    if (generation !== pollGeneration) return
    result.value = data
    const verdict = currentVerdict(data)
    if (verdict === 'SE') {
      notice.value = seMessage(id, null)
      return
    }
    if (!isTerminal(data.status, verdict ?? null)) schedulePoll(id, kind, generation)
  } catch (error) {
    if (generation !== pollGeneration) return
    notice.value = errorMessage(error)
  } finally {
    timeout.cancel()
  }
}

async function doRun() {
  if (!problem.value || running.value) return
  if (!requireLogin()) return
  if (!source.value.trim()) {
    notice.value = '代码不能为空。'
    return
  }
  if (!problem.value.environmentId) {
    notice.value = '题目暂未提供 Java 21 环境标识，无法运行。'
    return
  }
  running.value = true
  notice.value = ''
  result.value = null
  resultKind.value = 'run'
  try {
    const receipt = await runSolution({
      problemId: problem.value.id,
      readVersionId: problem.value.versionId,
      environmentId: problem.value.environmentId,
      source: source.value,
      input: customInput.value,
      requestKey: newRequestKey(),
    })
    pollGeneration++
    const generation = pollGeneration
    result.value = {
      id: receipt.runId,
      status: 'QUEUED',
      verdict: null,
      stdout: null,
      stderr: null,
      compileDiagnostics: null,
      timeMs: null,
      memoryKb: null,
      stdoutTruncated: false,
      stderrTruncated: false,
      finishedAt: null,
    }
    await refresh(receipt.runId, 'run', generation)
  } catch (error) {
    notice.value = handleError(error)
  } finally {
    running.value = false
  }
}

async function doSubmit() {
  if (!problem.value || submitting.value) return
  if (!requireLogin()) return
  if (!source.value.trim()) {
    notice.value = '代码不能为空。'
    return
  }
  if (!problem.value.environmentId) {
    notice.value = '题目暂未提供 Java 21 环境标识，无法提交。'
    return
  }
  submitting.value = true
  notice.value = ''
  result.value = null
  resultKind.value = 'submit'
  try {
    const receipt = await submitSolution({
      problemId: problem.value.id,
      readVersionId: problem.value.versionId,
      environmentId: problem.value.environmentId,
      source: source.value,
      requestKey: newRequestKey(),
    })
    pollGeneration++
    const generation = pollGeneration
    result.value = { id: receipt.submissionId } as SubmissionDetail
    await refresh(receipt.submissionId, 'submit', generation)
  } catch (error) {
    notice.value = handleError(error)
    if (hasApiCode(error, ApiCode.Conflict)) {
      notice.value = '题目版本已更新，请刷新题目后重新提交；当前代码草稿已保留。'
    }
  } finally {
    submitting.value = false
  }
}

function goProblem(id: string | undefined) {
  if (id) void router.push(`/problems/${id}`)
}

async function copy(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择文本')
  }
}

onMounted(loadProblem)
watch(() => route.params.id, loadProblem)
onBeforeUnmount(() => {
  stopPolling()
  flushSave()
})
</script>

<template>
  <div v-loading="loading">
    <template v-if="problem">
      <div class="problem-header">
        <div>
          <h1>{{ problem.problemNo }}. {{ problem.title }}</h1>
        </div>
        <div class="nav-buttons">
          <el-button :disabled="!navigation?.prev" @click="goProblem(navigation?.prev?.id)"
            >上一题</el-button
          >
          <el-button :disabled="!navigation?.next" @click="goProblem(navigation?.next?.id)"
            >下一题</el-button
          >
        </div>
      </div>

      <el-row :gutter="20">
        <el-col :span="12">
          <el-card header="题面">
            <div class="statement-block">{{ problem.statement }}</div>
            <h4>输入说明</h4>
            <div class="statement-block">{{ problem.inputDescription }}</div>
            <h4>输出说明</h4>
            <div class="statement-block">{{ problem.outputDescription }}</div>
            <h4>样例</h4>
            <div v-for="(sample, index) in problem.samples ?? []" :key="index" class="sample-block">
              <div class="sample-col">
                <span
                  >输入
                  <el-button size="small" link @click="copy(sample.input)">复制</el-button></span
                >
                <pre>{{ sample.input }}</pre>
              </div>
              <div class="sample-col">
                <span
                  >输出
                  <el-button size="small" link @click="copy(sample.output)">复制</el-button></span
                >
                <pre>{{ sample.output }}</pre>
              </div>
            </div>
            <p class="meta">版本：{{ problem.versionId }}　语言：{{ problem.language }}</p>
            <p class="meta">
              CPU 时限：{{ problem.timeLimitCpuMs ?? '—' }} ms　内存：{{
                problem.memoryLimitMiB ?? '—'
              }}
              MiB
            </p>
            <p v-if="problem.compareRule" class="meta">比较规则：{{ problem.compareRule }}</p>
            <p v-if="problem.entryPoint" class="meta">入口约定：{{ problem.entryPoint }}</p>
          </el-card>
        </el-col>

        <el-col :span="12">
          <el-card>
            <template #header>
              <div class="editor-header">
                <span>Java 21 代码</span>
                <span class="env-hint">无 package 的 Main 类，平台固定编译运行命令</span>
              </div>
            </template>
            <CodeEditor v-model="source" />
            <el-alert
              v-if="!auth.identity"
              type="info"
              :closable="false"
              show-icon
              class="guest-alert"
              title="游客可编辑并暂存草稿；运行与提交需要登录，登录后可选择导入本页游客草稿。"
            />
            <el-alert
              v-if="!problem.environmentId"
              type="warning"
              :closable="false"
              show-icon
              class="guest-alert"
              title="题目暂未提供 Java 21 环境标识，运行与提交暂不可用。"
            />
            <div class="editor-actions">
              <el-input
                v-model="customInput"
                type="textarea"
                :rows="3"
                placeholder="自定义输入（仅运行使用）"
              />
              <div class="button-row">
                <el-button :loading="running" @click="doRun">运行</el-button>
                <el-button type="primary" :loading="submitting" @click="doSubmit">提交</el-button>
              </div>
            </div>
          </el-card>

          <el-alert v-if="notice" :title="notice" type="warning" show-icon class="result-card" />

          <el-card v-if="result" header="结果" class="result-card">
            <p>编号：{{ result.id }}</p>
            <p>状态：{{ result.status }}</p>
            <p>判定：{{ currentVerdict(result) ?? '—' }}</p>
            <template v-if="resultKind === 'run'">
              <p>输出：</p>
              <pre>{{ (result as RunResult).stdout ?? '—' }}</pre>
              <p>诊断：</p>
              <pre>{{ (result as RunResult).compileDiagnostics ?? '—' }}</pre>
              <p>
                时间：{{ (result as RunResult).timeMs ?? '—' }} ms　内存：{{
                  (result as RunResult).memoryKb ?? '—'
                }}
                KB
              </p>
            </template>
            <template v-else>
              <p v-for="round in (result as SubmissionDetail).rounds ?? []" :key="round.roundNo">
                第 {{ round.roundNo }} 轮：{{ round.status }} / {{ round.verdict ?? '—' }}
              </p>
            </template>
            <el-button link type="primary" @click="router.push(`/submissions/${result.id}`)"
              >查看详情</el-button
            >
          </el-card>
        </el-col>
      </el-row>
    </template>
    <el-alert v-else-if="notice" :title="notice" type="error" show-icon />
  </div>
</template>

<style scoped>
.problem-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}
.problem-header h1 {
  margin: 0;
  font-size: 22px;
}
.statement-block {
  white-space: pre-wrap;
  line-height: 1.6;
  margin-bottom: 12px;
}
.sample-block {
  display: flex;
  gap: 12px;
  margin-bottom: 12px;
}
.sample-col {
  flex: 1;
  min-width: 0;
}
.sample-col pre {
  background: var(--el-fill-color-light);
  padding: 8px;
  overflow-x: auto;
  margin: 4px 0 0;
}
.editor-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.env-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.editor-actions {
  margin-top: 12px;
}
.guest-alert {
  margin-top: 8px;
}
.button-row {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 8px;
}
.result-card {
  margin-top: 16px;
}
.meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
