<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  getContest,
  getContestProblems,
  getContestStandings,
  registerContest,
  runContestSolution,
  submitContestSolution,
} from '@/api/contests'
import { getRun, getSubmission } from '@/api/submissions'
import { clearDrafts, loadDraft, saveDraft, type DraftScope } from '@/lib/draft-cache'
import { errorAction } from '@/lib/error-action'
import { errorMessage, newRequestKey, POLL_INTERVAL_MS } from '@/lib/poll'
import { useAuthStore } from '@/stores/auth'
import CodeEditor from '@/components/CodeEditor.vue'
import type {
  ContestProblemView,
  ContestSummary,
  RunResult,
  StandingsView,
  StandingEntry,
  SubmissionSummary,
} from '@/types/api'

const DEFAULT_SOURCE = `public class Main {
    public static void main(String[] args) {
        // 在此编写 Java 21 代码，入口为无 package 的 Main 类。
    }
}
`
const JAVA_ENVIRONMENT_ID = 'java21-temurin-21.0.11'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const contest = ref<ContestSummary | null>(null)
const problems = ref<ContestProblemView[]>([])
const standings = ref<StandingsView | null>(null)
const activePosition = ref(1)
const tab = ref<'problems' | 'standings'>('problems')
const loading = ref(false)
const loadError = ref('')
const source = ref(DEFAULT_SOURCE)
const customInput = ref('')
const running = ref(false)
const submitting = ref(false)
const result = ref<{
  kind: 'run' | 'submit'
  id: string
  status: string
  verdict: string | null
} | null>(null)
const resultDetail = ref<RunResult | SubmissionSummary | null>(null)
const notice = ref('')
const countdown = ref('')
const deadlineNotice = ref('')
let tickTimer: number | undefined
let pollTimer: number | undefined
let saveTimer: number | undefined
let standingsTimer: number | undefined

const contestId = computed(() => String(route.params.id))
const currentProblem = computed(
  () => problems.value.find((p) => p.position === activePosition.value) ?? null,
)
const scenario = computed<'CONTEST' | 'POST_CONTEST'>(() =>
  contest.value?.timeStatus === 'ENDED' ? 'POST_CONTEST' : 'CONTEST',
)
const canOperate = computed(
  () =>
    !!auth.identity &&
    !!contest.value &&
    contest.value.publishStatus === 'PUBLISHED' &&
    ((scenario.value === 'CONTEST' &&
      contest.value.registered &&
      contest.value.timeStatus === 'RUNNING') ||
      scenario.value === 'POST_CONTEST'),
)
const owner = computed(() => auth.identity?.userId ?? 'guest')
const draftScope = computed<DraftScope>(() => ({
  owner: owner.value,
  // 草稿按赛事、场景（正式/赛后）、版本与语言隔离，不与练习草稿混用。
  context: `contest:${contestId.value}:${scenario.value}`,
  problemId: currentProblem.value?.problemId ?? '',
  versionId: currentProblem.value?.versionId ?? '',
  language: 'JAVA_21',
}))

function stopTimers() {
  if (tickTimer !== undefined) window.clearInterval(tickTimer)
  tickTimer = undefined
  if (pollTimer !== undefined) window.clearTimeout(pollTimer)
  pollTimer = undefined
  if (standingsTimer !== undefined) window.clearInterval(standingsTimer)
  standingsTimer = undefined
}

function flushSave() {
  if (saveTimer !== undefined) {
    window.clearTimeout(saveTimer)
    saveTimer = undefined
  }
  if (currentProblem.value) {
    saveDraft(draftScope.value, source.value, new Date().toISOString())
  }
}

function hydrateDraft() {
  const saved = currentProblem.value ? loadDraft(draftScope.value) : null
  source.value = saved?.source ?? DEFAULT_SOURCE
}

function updateCountdown() {
  const c = contest.value
  if (!c) {
    countdown.value = ''
    return
  }
  const now = Date.now()
  const end = Date.parse(c.endAt)
  if (c.timeStatus === 'UPCOMING') {
    const diff = Math.max(0, Date.parse(c.startAt) - now)
    countdown.value = `距开赛 ${formatDuration(diff)}（展示用，授权以服务器时间为准）`
  } else if (c.timeStatus === 'RUNNING') {
    const diff = Math.max(0, end - now)
    countdown.value = `剩余时间 ${formatDuration(diff)}（展示用，授权以服务器时间为准）`
    if (diff === 0 && !deadlineNotice.value) {
      deadlineNotice.value = '正式提交已截止，代码已保留；可转为赛后练习（POST_CONTEST）。'
      flushSave()
      void refresh()
    }
  } else {
    countdown.value = '比赛已结束，可查看题面、正式榜并进行赛后练习'
  }
}

function formatDuration(ms: number): string {
  const total = Math.floor(ms / 1000)
  const hours = Math.floor(total / 3600)
  const minutes = Math.floor((total % 3600) / 60)
  const seconds = total % 60
  return `${hours}小时${String(minutes).padStart(2, '0')}分${String(seconds).padStart(2, '0')}秒`
}

async function refresh() {
  loading.value = true
  loadError.value = ''
  try {
    const [summary, board] = await Promise.all([
      getContest(contestId.value),
      contest.value?.timeStatus === 'UPCOMING'
        ? Promise.resolve(null)
        : getContestStandings(contestId.value).catch(() => null),
    ])
    contest.value = summary
    standings.value = board
    if (
      summary.timeStatus === 'UPCOMING' ||
      (summary.publishStatus === 'PUBLISHED' &&
        !summary.registered &&
        summary.timeStatus === 'RUNNING')
    ) {
      problems.value = []
      result.value = null
      resultDetail.value = null
    } else {
      problems.value = await getContestProblems(contestId.value)
      if (!problems.value.some((p) => p.position === activePosition.value)) {
        activePosition.value = problems.value[0]?.position ?? 1
      }
      hydrateDraft()
    }
    updateCountdown()
  } catch (failure) {
    loadError.value = errorAction(failure).message
    problems.value = []
  } finally {
    loading.value = false
  }
}

async function register() {
  if (!auth.identity) {
    await router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  try {
    await registerContest(contestId.value)
    ElMessage.success('报名成功，已生成站内通知')
    await refresh()
  } catch (failure) {
    ElMessage.error(errorAction(failure).message)
  }
}

function schedulePoll(kind: 'run' | 'submit', id: string) {
  result.value = { kind, id, status: 'WAITING', verdict: null }
  let attempts = 0
  const poll = async () => {
    if (!result.value || result.value.id !== id) return
    try {
      const detail = kind === 'run' ? await getRun(id) : await getSubmission(id)
      resultDetail.value = detail
      result.value = {
        kind,
        id,
        status: detail.status,
        verdict:
          'verdict' in detail
            ? detail.verdict
            : 'effectiveVerdict' in detail
              ? detail.effectiveVerdict
              : null,
      }
      if (detail.status !== 'FINISHED' && attempts++ < 8) {
        pollTimer = window.setTimeout(() => void poll(), POLL_INTERVAL_MS)
      }
    } catch (failure) {
      notice.value = errorMessage(failure)
    }
  }
  void poll()
}

async function execute(kind: 'run' | 'submit') {
  const problem = currentProblem.value
  if (!problem || !contest.value) return
  if (!auth.identity) {
    flushSave()
    await router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  if (!canOperate.value) {
    notice.value = '当前状态不允许该操作，请检查报名与服务器时间。'
    return
  }
  notice.value = ''
  const key = newRequestKey()
  if (kind === 'run') {
    running.value = true
    try {
      const { runId } = await runContestSolution(contestId.value, {
        position: problem.position,
        sourceCode: source.value,
        customInput: customInput.value,
        requestKey: key,
      })
      schedulePoll('run', runId)
    } catch (failure) {
      notice.value = errorAction(failure).message
      await refresh()
    } finally {
      running.value = false
    }
    return
  }
  submitting.value = true
  try {
    const { submissionId } = await submitContestSolution(contestId.value, {
      position: problem.position,
      problemId: problem.problemId,
      versionId: problem.versionId,
      language: 'JAVA_21',
      environmentId: JAVA_ENVIRONMENT_ID,
      sourceCode: source.value,
      requestKey: key,
      scenario: scenario.value,
    })
    schedulePoll('submit', submissionId)
    if (standings.value) standings.value = await getContestStandings(contestId.value)
  } catch (failure) {
    notice.value = errorAction(failure).message
    await refresh()
  } finally {
    submitting.value = false
  }
}

function selectPosition(position: number) {
  flushSave()
  activePosition.value = position
  hydrateDraft()
  result.value = null
  resultDetail.value = null
}

function watchDraft() {
  if (saveTimer !== undefined) window.clearTimeout(saveTimer)
  saveTimer = window.setTimeout(flushSave, 400)
}

async function refreshStandings() {
  if (contest.value?.timeStatus === 'UPCOMING') return
  try {
    standings.value = await getContestStandings(contestId.value)
  } catch {
    // 榜单刷新失败只提示连接状态，不影响答题与已加载内容。
  }
}

onMounted(() => {
  void refresh()
  tickTimer = window.setInterval(updateCountdown, 1000)
  standingsTimer = window.setInterval(() => {
    if (tab.value === 'standings' || contest.value?.timeStatus === 'RUNNING')
      void refreshStandings()
  }, 5000)
})
onBeforeUnmount(() => {
  flushSave()
  stopTimers()
})
watch(source, watchDraft)
watch(tab, (value) => {
  if (value === 'standings') void refreshStandings()
})
watch(
  () => auth.identity?.userId,
  () => {
    clearDrafts((scope) => scope.context.startsWith(`contest:${contestId.value}:`))
    void refresh()
  },
)
</script>

<template>
  <div>
    <div class="contest-header">
      <div>
        <h1>{{ contest?.name ?? '比赛答题' }}</h1>
        <p v-if="contest" class="meta">
          {{ contest.actionLabel }} · {{ contest.startAt }} ～ {{ contest.endAt }}
          <span v-if="contest.settlementStatus !== 'UNSETTLED'">
            · {{ contest.settlementStatus }}</span
          >
        </p>
        <p class="countdown">{{ countdown }}</p>
        <p v-if="deadlineNotice" class="deadline">{{ deadlineNotice }}</p>
      </div>
      <div class="header-actions">
        <el-button
          v-if="contest?.timeStatus === 'UPCOMING' && !contest.registered"
          type="primary"
          @click="register"
        >
          报名
        </el-button>
        <el-tag v-else-if="contest">{{ contest.actionLabel }}</el-tag>
      </div>
    </div>
    <el-alert v-if="loadError" :title="loadError" type="error" show-icon :closable="false" />
    <el-alert v-if="notice" :title="notice" type="warning" show-icon :closable="false" />
    <div v-loading="loading" class="contest-body">
      <el-tabs v-model="tab">
        <el-tab-pane label="赛题与答题" name="problems">
          <div v-if="problems.length === 0" class="empty">
            {{
              contest?.timeStatus === 'UPCOMING'
                ? '比赛尚未开始，赛题暂不可见。'
                : '当前无权查看赛题或赛事已撤销。'
            }}
          </div>
          <div v-else class="arena">
            <aside class="problem-list">
              <div class="list-title">固定题序</div>
              <el-button
                v-for="p in problems"
                :key="p.position"
                :type="p.position === activePosition ? 'primary' : 'default'"
                text
                @click="selectPosition(p.position)"
              >
                {{ p.position }}. {{ p.title }}
              </el-button>
            </aside>
            <section class="problem-pane">
              <template v-if="currentProblem">
                <h2>{{ currentProblem.position }}. {{ currentProblem.title }}</h2>
                <p class="meta">
                  版本 {{ currentProblem.versionNo }} · {{ currentProblem.language }} · 时间
                  {{ currentProblem.timeLimitCpuMs ?? '—' }}ms / 内存
                  {{ currentProblem.memoryLimitMiB ?? '—' }}MiB
                </p>
                <div class="statement">{{ currentProblem.statement }}</div>
                <h3>输入说明</h3>
                <div class="statement">{{ currentProblem.inputDescription }}</div>
                <h3>输出说明</h3>
                <div class="statement">{{ currentProblem.outputDescription }}</div>
                <div
                  v-for="s in currentProblem.samples ?? []"
                  :key="`${s.kind}-${s.caseOrder}`"
                  class="sample"
                >
                  <strong
                    >{{ s.kind === 'SAMPLE_INPUT' ? '样例输入' : '样例输出' }}
                    {{ s.caseOrder }}</strong
                  >
                  <pre>{{ s.content }}</pre>
                </div>
                <template v-if="auth.identity">
                  <div class="scenario-bar">
                    <el-tag :type="scenario === 'CONTEST' ? 'danger' : 'success'">
                      {{ scenario === 'CONTEST' ? '正式提交 CONTEST' : '赛后练习 POST_CONTEST' }}
                    </el-tag>
                    <span v-if="scenario === 'POST_CONTEST'" class="meta"
                      >赛后练习不计入正式榜</span
                    >
                  </div>
                  <el-input
                    v-model="customInput"
                    type="textarea"
                    :rows="3"
                    aria-label="自定义输入（仅独立运行使用）"
                    placeholder="独立运行只使用这里的输入，不加载隐藏测试数据"
                  />
                  <CodeEditor v-model="source" />
                  <div class="action-bar">
                    <el-button :loading="running" :disabled="!canOperate" @click="execute('run')">
                      独立运行
                    </el-button>
                    <el-button
                      type="primary"
                      :loading="submitting"
                      :disabled="!canOperate"
                      @click="execute('submit')"
                    >
                      {{ scenario === 'CONTEST' ? '正式提交' : '赛后练习提交' }}
                    </el-button>
                  </div>
                  <el-card v-if="result" class="result-card" shadow="never">
                    <template #header>
                      {{ result.kind === 'run' ? '独立运行' : '正式/赛后结果' }} · {{ result.id }} ·
                      {{ result.status }}{{ result.verdict ? ` · ${result.verdict}` : '' }}
                    </template>
                    <pre v-if="result.kind === 'run' && resultDetail && 'stdout' in resultDetail">
stdout: {{ resultDetail.stdout ?? '' }}
stderr: {{ resultDetail.stderr ?? '' }}
                    </pre>
                    <div v-else-if="resultDetail && 'effectiveVerdict' in resultDetail">
                      判定：{{ resultDetail.effectiveVerdict ?? '评测中' }} · 场景：{{
                        resultDetail.scenario
                      }}
                    </div>
                    <div v-else>正在确认受理结果...</div>
                  </el-card>
                </template>
                <el-alert
                  v-else
                  title="登录后可在已结束赛事中进行赛后练习；正式参赛须在开赛前报名。"
                  type="info"
                  :closable="false"
                />
              </template>
            </section>
          </div>
        </el-tab-pane>
        <el-tab-pane label="竞赛排名" name="standings">
          <el-alert
            v-if="
              standings?.settlementStatus === 'SETTLING' ||
              standings?.settlementStatus === 'CORRECTING'
            "
            title="结算中：仍有待判正式提交或正在更正成绩，榜单收敛后发布正式榜。"
            type="warning"
            :closable="false"
          />
          <el-table v-if="standings" :data="standings.entries" empty-text="暂无正式成绩">
            <el-table-column prop="rank" label="名次" width="80" />
            <el-table-column label="选手" min-width="160">
              <template #default="{ row }">
                {{ (row as StandingEntry).nickname ?? `选手#${(row as StandingEntry).userId}` }}
              </template>
            </el-table-column>
            <el-table-column prop="solved" label="通过" width="80" />
            <el-table-column prop="penalty" label="罚时" width="100" />
            <el-table-column label="各题状态" min-width="260">
              <template #default="{ row }">
                <el-tag
                  v-for="p in (row as StandingEntry).problems"
                  :key="p.position"
                  size="small"
                  :type="
                    p.status === 'SOLVED' ? 'success' : p.status === 'FAILED' ? 'danger' : 'info'
                  "
                  style="margin-right: 4px"
                >
                  {{ p.position }}:{{
                    p.status === 'SOLVED'
                      ? `+${p.penaltyMinutes}`
                      : p.status === 'FAILED'
                        ? '×'
                        : '—'
                  }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
          <div v-else class="empty">榜单尚未开放（比赛未开始）。</div>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<style scoped>
.contest-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}
.meta,
.countdown {
  color: var(--el-text-color-secondary);
  margin: 4px 0;
}
.deadline {
  color: var(--el-color-warning);
  margin: 4px 0;
}
.arena {
  display: grid;
  grid-template-columns: 220px 1fr;
  gap: 16px;
}
.problem-list {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  border-right: 1px solid var(--el-border-color);
  padding-right: 8px;
}
.list-title {
  font-weight: 600;
  margin-bottom: 8px;
}
.statement {
  white-space: pre-wrap;
  margin: 8px 0;
}
.sample {
  margin: 12px 0;
  padding: 8px;
  background: var(--el-fill-color-light);
}
.sample pre {
  white-space: pre-wrap;
  margin: 4px 0 0;
}
.scenario-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 16px 0 8px;
}
.action-bar {
  display: flex;
  gap: 12px;
  margin: 12px 0;
}
.result-card {
  margin-top: 12px;
}
.result-card pre {
  white-space: pre-wrap;
}
.empty {
  padding: 32px 0;
  color: var(--el-text-color-secondary);
}
@media (max-width: 900px) {
  .arena {
    grid-template-columns: 1fr;
  }
  .problem-list {
    border-right: none;
    border-bottom: 1px solid var(--el-border-color);
    padding-bottom: 8px;
  }
}
</style>
