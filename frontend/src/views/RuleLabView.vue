<template>
  <div class="page">
    <PageHeader
      kicker="RULE LAB"
      title="规则实验室"
      description="看清一条规则的条件树，在真实标签上解释执行，再用沙箱验证草稿会影响哪些结论。规则改动与历史报告解耦。"
    >
      <template #actions>
        <el-tag effect="plain">只读条件树</el-tag>
        <el-tag type="warning" effect="plain">草稿只算不落库</el-tag>
      </template>
    </PageHeader>

    <div class="lab-layout">
      <el-card shadow="never">
        <template #header>
          <div class="card-head">
            <div class="lab-card-title">
              <span class="bj-card-title">规则库</span>
              <el-tag size="small" effect="plain">{{ rules.length }}</el-tag>
            </div>
            <el-radio-group v-model="version" size="small" @change="loadRules">
              <el-radio-button value="">全部</el-radio-button>
              <el-radio-button value="2011">2011</el-radio-button>
              <el-radio-button value="2025">2025</el-radio-button>
            </el-radio-group>
          </div>
        </template>
        <el-table
          :data="rules"
          size="small"
          height="540"
          highlight-current-row
          empty-text="没有匹配的规则"
          @current-change="pickRule"
        >
          <el-table-column prop="ruleCode" label="编号" width="122" />
          <el-table-column prop="ruleName" label="名称" min-width="150" />
          <el-table-column prop="clauseNo" label="条款" width="66" />
          <el-table-column label="状态" width="72">
            <template #default="{ row }">
              <el-tag size="small" :type="row.enabled ? 'success' : 'info'">
                {{ row.enabled ? '启用' : '停用' }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
        <div class="bj-muted lab-table-note">点一行查看条件树；切换版本不会改动历史报告。</div>
      </el-card>

      <div class="bj-stack">
        <el-card v-if="current" shadow="never">
          <template #header>
            <div class="card-head">
              <div class="lab-card-title">
                <span class="bj-card-title">{{ current.ruleCode }}</span>
                <span class="rule-title">{{ current.ruleName }}</span>
              </div>
              <el-switch
                :model-value="!!current.enabled"
                active-text="启用"
                size="small"
                @change="(v:any) => toggle(v)"
              />
            </div>
          </template>

          <div class="meta">
            <el-tag size="small" type="info">{{ current.standardCode }}</el-tag>
            <el-tag size="small" type="info">{{ current.standardVersion }} 版</el-tag>
            <el-tag size="small">{{ current.severity }}</el-tag>
            <el-tag size="small" type="warning">{{ current.actionLevel }}</el-tag>
            <span class="bj-muted">条款 {{ current.clauseNo }}</span>
          </div>

          <div class="bj-section-title detail-section">条款要点</div>
          <div class="clause">{{ clauseText }}</div>

          <div class="bj-section-title detail-section">条件树（只读）</div>
          <pre class="bj-code condition-code">{{ pretty(current.condition) }}</pre>

          <div class="bj-section-title detail-section">拿真实标签跑一遍</div>
          <div class="explain-bar">
            <el-select
              v-model="labelId"
              placeholder="选一个标签"
              size="small"
              style="width: 240px"
              filterable
            >
              <el-option
                v-for="l in labels"
                :key="l.id"
                :label="`${l.labelNo} ${l.productName}`"
                :value="l.id"
              />
            </el-select>
            <el-button size="small" type="primary" :disabled="!labelId" @click="runExplain">执行</el-button>
            <span v-if="explained" class="explain-result">
              <StatusBadge :status="explained.status" :label="explained.statusLabel || explained.status" />
              <span class="bj-mono">{{ explained.seconds ?? '-' }}s</span>
            </span>
          </div>
          <TraceTree v-if="explained && explained.trace" :node="explained.trace" class="trace-box" />
        </el-card>

        <el-card v-else shadow="never">
          <div class="bj-empty">左侧选一条规则，查看条件树和条款依据。</div>
        </el-card>
      </div>
    </div>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <div class="lab-card-title">
            <span class="bj-card-title">规则沙箱</span>
            <el-tag size="small" type="info" effect="plain">JSON 草稿</el-tag>
          </div>
          <span class="bj-muted">发布新增版本、不动旧版本；回滚只切启用状态</span>
        </div>
      </template>

      <div class="sandbox-layout">
        <el-input v-model="draft" type="textarea" :rows="14" class="draft" spellcheck="false" />
        <div class="sandbox-side">
          <el-button type="primary" :loading="running" @click="runSandbox">在全量标签上试算</el-button>
          <el-button :disabled="!run" type="success" plain @click="publish">发布为草稿版本</el-button>
          <el-button :disabled="!run" plain @click="rollback">回滚这次发布</el-button>
          <div class="bj-note sandbox-note">
            草稿里的 condition 就是线上规则用的条件树结构。改完先试算，观察有多少标签结论翻转。
          </div>
        </div>
      </div>

      <div v-if="run" class="run">
        <div class="run-head">
          <span class="run-id">RUN {{ run.runId }}</span>
          <div class="run-metrics">
            <span>影响 <strong>{{ run.affectedLabels }}</strong> 个标签</span>
            <span>新增 <strong class="added">{{ run.added }}</strong></span>
            <span>消失 <strong class="removed">{{ run.disappeared }}</strong></span>
            <span>翻转 <strong class="changed">{{ run.changed }}</strong></span>
          </div>
        </div>
        <el-table :data="run.items" size="small" max-height="300" empty-text="这次试算没有产生结论变化">
          <el-table-column prop="labelNo" label="标签" width="92" />
          <el-table-column prop="ruleCode" label="规则" width="122" />
          <el-table-column prop="changeType" label="变化" width="96" />
          <el-table-column label="前后" width="160">
            <template #default="{ row }">
              {{ row.beforeStatus || '—' }} → {{ row.afterStatus || '—' }}
            </template>
          </el-table-column>
          <el-table-column prop="message" label="说明" />
        </el-table>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import StatusBadge from '../components/StatusBadge.vue'
import TraceTree from '../components/TraceTree.vue'
import { api } from '../api'

const version = ref('2025')
const rules = ref<any[]>([])
const current = ref<any>(null)
const clauseText = ref('')
const labels = ref<any[]>([])
const labelId = ref<number>()
const explained = ref<any>(null)

const draftTemplate = {
  ruleCode: 'BJ-STD-001',
  ruleName: '执行标准应与品类匹配（草稿）',
  clauseNo: '4.3',
  severity: 'MAJOR',
  humanText: '执行标准号需要与产品品类对得上，否则属于标示不规范',
  condition: {
    type: 'CONDITION',
    field: 'standard_no',
    op: 'EXISTS'
  }
}
const draft = ref(JSON.stringify(draftTemplate, null, 2))
const running = ref(false)
const run = ref<any>(null)

function pretty(v: any) {
  return JSON.stringify(v, null, 2)
}

async function loadRules() {
  rules.value = await api.rules(version.value || undefined) as any[]
  current.value = null
  explained.value = null
}

async function pickRule(row: any) {
  if (!row) return
  current.value = row
  explained.value = null
  clauseText.value = '（条款库未收录）'
  try {
    const c: any = await api.clause(row.standardCode, row.standardVersion, row.clauseNo)
    clauseText.value = c?.clauseText || '（条款库未收录该条款）'
  } catch {
    clauseText.value = '（条款库未收录该条款，请核对标准正式文本）'
  }
}

async function toggle(value: any) {
  await api.toggleRule(current.value.id, !!value)
  ElMessage.success(value ? '已启用' : '已停用')
  await loadRules()
}

async function runExplain() {
  explained.value = null
  const res: any = await api.explain(current.value.ruleCode, labelId.value!, version.value || '2025')
  explained.value = res
}

async function runSandbox() {
  let parsed: any
  try {
    parsed = JSON.parse(draft.value)
  } catch (e: any) {
    ElMessage.error('草稿不是合法 JSON：' + e.message)
    return
  }
  running.value = true
  try {
    run.value = await api.sandboxRun(JSON.stringify(parsed), version.value || '2025')
    ElMessage.success('试算完成，结果已记入 rule_sandbox_run')
  } finally {
    running.value = false
  }
}

async function publish() {
  await ElMessageBox.confirm(
    '发布会在规则库里新增一个 999 版本并绑定到当前标准版本，旧版本保留不动。确认发布？',
    '发布草稿', { type: 'warning', confirmButtonText: '发布', cancelButtonText: '再想想' }
  )
  await api.sandboxPublish(run.value.runId)
  ElMessage.success('已发布')
  await loadRules()
}

async function rollback() {
  await ElMessageBox.confirm('回滚会把这次发布的绑定置为停用，历史报告不受影响。确认回滚？',
    '回滚', { type: 'warning' })
  await api.sandboxRollback(run.value.ruleCode, 999)
  ElMessage.success('已回滚')
  await loadRules()
}

onMounted(async () => {
  await loadRules()
  labels.value = await api.listLabels() as any[]
})
</script>

<style scoped>
.lab-layout {
  display: grid;
  grid-template-columns: minmax(0, 0.86fr) minmax(0, 1.14fr);
  gap: 18px;
  align-items: start;
}

.lab-card-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.rule-title {
  overflow: hidden;
  max-width: 320px;
  color: var(--bj-ink-3);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.lab-table-note {
  margin-top: 8px;
}

.meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 4px;
}

.detail-section {
  margin: 15px 0 7px;
}

.clause {
  padding: 9px 11px;
  color: var(--bj-ink-2);
  font-size: 11px;
  line-height: 1.75;
  background: var(--bj-surface-muted);
  border-left: 3px solid var(--bj-primary);
  border-radius: 0 6px 6px 0;
}

.condition-code {
  max-height: 260px;
  margin: 0;
}

.explain-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.explain-result {
  display: inline-flex;
  align-items: center;
  gap: 7px;
}

.trace-box {
  max-height: 240px;
  padding: 8px 10px;
  margin-top: 10px;
  overflow: auto;
  background: var(--bj-surface-muted);
  border: 1px solid var(--bj-line);
  border-radius: 8px;
}

.sandbox-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 248px;
  gap: 14px;
}

.draft :deep(.el-textarea__inner) {
  color: #dbe7f0;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11px;
  line-height: 1.7;
  background: #0e1b28;
  border-color: #1d3042;
  box-shadow: 0 0 0 1px #1d3042 inset;
}

.sandbox-side {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sandbox-side .el-button {
  width: 100%;
  margin-left: 0;
}

.sandbox-note {
  margin-top: 2px;
  font-size: 11px;
}

.run {
  padding-top: 14px;
  margin-top: 14px;
  border-top: 1px dashed var(--bj-line);
}

.run-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 8px;
}

.run-id {
  color: var(--bj-primary);
  font-family: ui-monospace, Consolas, monospace;
  font-size: 11px;
  font-weight: 600;
}

.run-metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  color: var(--bj-ink-3);
  font-size: 11px;
}

.run-metrics strong {
  margin-left: 2px;
  color: var(--bj-ink);
  font-family: ui-monospace, Consolas, monospace;
}

.run-metrics .added {
  color: var(--bj-danger);
}

.run-metrics .removed {
  color: var(--bj-success);
}

.run-metrics .changed {
  color: var(--bj-warning);
}

@media (max-width: 1100px) {
  .lab-layout,
  .sandbox-layout {
    grid-template-columns: 1fr;
  }

  .sandbox-side {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .sandbox-note {
    grid-column: 1 / -1;
  }
}

@media (max-width: 640px) {
  .sandbox-side {
    grid-template-columns: 1fr;
  }
}
</style>
