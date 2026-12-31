<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getHistoricalProblem } from '@/api/personal'
import { errorAction } from '@/lib/error-action'
import { difficultyLabels } from '@/lib/format'
import type { Difficulty, HistoricalProblem, SampleCase } from '@/types/api'

const route = useRoute()
const router = useRouter()
const historical = ref<HistoricalProblem | null>(null)
const loading = ref(false)
const notice = ref('')

const pairedSamples = (samples: SampleCase[] | null) => {
  const inputs = new Map<number, string>()
  const outputs = new Map<number, string>()
  for (const sample of samples ?? []) {
    if (sample.kind === 'SAMPLE_INPUT') inputs.set(sample.caseOrder, sample.content)
    if (sample.kind === 'SAMPLE_OUTPUT') outputs.set(sample.caseOrder, sample.content)
  }
  return [...new Set([...inputs.keys(), ...outputs.keys()])]
    .sort((a, b) => a - b)
    .map((caseOrder) => ({
      caseOrder,
      input: inputs.get(caseOrder) ?? '',
      output: outputs.get(caseOrder) ?? '',
    }))
}

async function load() {
  loading.value = true
  notice.value = ''
  try {
    historical.value = await getHistoricalProblem(String(route.params.id))
  } catch (error) {
    historical.value = null
    notice.value = errorAction(error).message
  } finally {
    loading.value = false
  }
}

onMounted(load)
watch(() => route.params.id, load)
</script>

<template>
  <div v-loading="loading">
    <div class="header-row">
      <h1>历史版本题面</h1>
      <el-button link @click="router.push(`/submissions/${route.params.id}`)"
        >返回提交详情</el-button
      >
    </div>
    <el-alert v-if="notice" :title="notice" type="warning" show-icon class="block" />
    <template v-if="historical">
      <el-alert
        type="info"
        :closable="false"
        class="block"
        title="历史版本：本题面来自该提交绑定并已通过摘要校验的不可变快照，即使题目已下架或改版仍可阅读。"
      />
      <div class="problem-header">
        <div>
          <h2>{{ historical.title }}</h2>
          <span class="meta"
            >历史版本 {{ historical.versionNo }} · 编号 {{ historical.versionId }}</span
          >
          <el-tag v-if="historical.difficulty" size="small" class="meta-tag">
            {{ difficultyLabels[historical.difficulty as Difficulty] }}
          </el-tag>
          <el-tag v-for="tag in historical.tags ?? []" :key="tag" size="small" class="meta-tag">
            {{ tag }}
          </el-tag>
        </div>
      </div>
      <el-card header="题面">
        <pre class="statement-block">{{ historical.statement }}</pre>
      </el-card>
      <el-row :gutter="16" class="block">
        <el-col :span="12">
          <el-card header="输入说明">
            <pre class="statement-block">{{ historical.inputDescription }}</pre>
          </el-card>
        </el-col>
        <el-col :span="12">
          <el-card header="输出说明">
            <pre class="statement-block">{{ historical.outputDescription }}</pre>
          </el-card>
        </el-col>
      </el-row>
      <el-card header="样例" class="block">
        <div
          v-for="sample in pairedSamples(historical.samples)"
          :key="sample.caseOrder"
          class="sample-block"
        >
          <h4>样例 {{ sample.caseOrder }}</h4>
          <p>
            输入：<code>{{ sample.input }}</code>
          </p>
          <p>
            输出：<code>{{ sample.output }}</code>
          </p>
        </div>
      </el-card>
      <el-card header="限制" class="block">
        <p>语言：{{ historical.language }}</p>
        <p>
          CPU：{{ historical.timeLimitCpuMs ?? '—' }} ms · 墙钟：{{
            historical.timeLimitWallMs ?? '—'
          }}
          ms · 内存：{{ historical.memoryLimitMiB ?? '—' }} MiB
        </p>
      </el-card>
    </template>
  </div>
</template>

<style scoped>
.block {
  margin-top: 16px;
}
.header-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.statement-block {
  white-space: pre-wrap;
  word-break: break-word;
  font-family: inherit;
}
.sample-block {
  margin-bottom: 12px;
}
.meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.meta-tag {
  margin-left: 8px;
}
</style>
