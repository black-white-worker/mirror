<template>
  <div class="page">
    <el-row :gutter="16">
      <el-col :span="11">
        <el-card shadow="never">
          <template #header>
            <div class="card-head">
              <span>规则库（{{ rules.length }}）</span>
              <el-radio-group v-model="version" size="small" @change="loadRules">
                <el-radio-button value="">全部</el-radio-button>
                <el-radio-button value="2011">2011</el-radio-button>
                <el-radio-button value="2025">2025</el-radio-button>
              </el-radio-group>
            </div>
          </template>
          <el-table :data="rules" size="small" height="520" highlight-current-row @current-change="pickRule">
            <el-table-column prop="ruleCode" label="编号" width="122" />
            <el-table-column prop="ruleName" label="名称" />
            <el-table-column prop="clauseNo" label="条款" width="66" />
            <el-table-column label="状态" width="66">
              <template #default="{ row }">
                <el-tag size="small" :type="row.enabled ? 'success' : 'info'">
                  {{ row.enabled ? '启用' : '停用' }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>

      <el-col :span="13">
        <el-card shadow="never" v-if="current">
          <template #header>
            <div class="card-head">
              <span>{{ current.ruleCode }} · {{ current.ruleName }}</span>
              <el-switch :model-value="!!current.enabled" active-text="启用" size="small"
                         @change="(v:any) => toggle(v)" />
            </div>
          </template>

          <div class="meta">
            <el-tag size="small" type="info">{{ current.standardCode }}</el-tag>
            <el-tag size="small" type="info">{{ current.standardVersion }} 版</el-tag>
            <el-tag size="small">{{ current.severity }}</el-tag>
            <el-tag size="small" type="warning">{{ current.actionLevel }}</el-tag>
            <span class="hint">条款 {{ current.clauseNo }}</span>
          </div>

          <div class="sec-title">条款要点</div>
          <div class="clause">{{ clauseText }}</div>

          <div class="sec-title">条件树（只读）</div>
          <pre class="code">{{ pretty(current.condition) }}</pre>

          <div class="sec-title">拿真实标签跑一遍</div>
          <div class="explain-bar">
            <el-select v-model="labelId" placeholder="选一个标签" size="small" style="width: 240px" filterable>
              <el-option v-for="l in labels" :key="l.id" :label="`${l.labelNo} ${l.productName}`" :value="l.id" />
            </el-select>
            <el-button size="small" type="primary" :disabled="!labelId" @click="runExplain">执行</el-button>
            <span v-if="explained" class="hint">
              结果 {{ explained.status }} · {{ explained.seconds ?? '-' }}s
            </span>
          </div>
          <TraceTree v-if="explained && explained.trace" :node="explained.trace" class="trace" />
        </el-card>

        <el-card shadow="never" v-else style="height: 200px">
          <div class="hint" style="padding: 20px 0">左侧选一条规则，看条件树和条款依据。</div>
        </el-card>
      </el-col>
    </el-row>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span>规则沙箱</span>
          <span class="hint">草稿只算不落库；发布新增版本、不动旧版本；回滚只切启用状态</span>
        </div>
      </template>

      <div class="sandbox">
        <el-input v-model="draft" type="textarea" :rows="14" class="draft" spellcheck="false" />
        <div class="sandbox-side">
          <el-button type="primary" :loading="running" @click="runSandbox">在全量标签上试算</el-button>
          <el-button :disabled="!run" type="success" plain @click="publish">发布为草稿版本</el-button>
          <el-button :disabled="!run" plain @click="rollback">回滚这次发布</el-button>
          <div class="hint" style="margin-top: 8px">
            草稿里的 condition 就是线上规则用的条件树结构，改完先试算，看有多少标签结论翻转。
          </div>
        </div>
      </div>

      <div v-if="run" class="run">
        <div class="run-head">
          runId {{ run.runId }} · 影响 {{ run.affectedLabels }} 个标签 · 新增 {{ run.added }} · 消失
          {{ run.disappeared }} · 翻转 {{ run.changed }}
        </div>
        <el-table :data="run.items" size="small" max-height="300">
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
import { api } from '../api'
import TraceTree from '../components/TraceTree.vue'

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
.page { display: flex; flex-direction: column; gap: 14px; }
.card-head { display: flex; justify-content: space-between; align-items: center; }
.meta { display: flex; gap: 6px; align-items: center; flex-wrap: wrap; margin-bottom: 10px; }
.sec-title { font-size: 13px; font-weight: 600; margin: 12px 0 6px; }
.clause { background: #f7f8fa; border-left: 3px solid #409eff; padding: 8px 10px; font-size: 12px; line-height: 1.7; }
.code { background: #1e1e1e; color: #d4d4d4; padding: 10px 12px; border-radius: 6px; font-size: 12px;
  line-height: 1.6; max-height: 260px; overflow: auto; margin: 0; }
.explain-bar { display: flex; gap: 8px; align-items: center; }
.trace { margin-top: 10px; max-height: 240px; overflow: auto; }
.sandbox { display: flex; gap: 14px; }
.draft { flex: 1; }
.draft :deep(textarea) { font-family: ui-monospace, Consolas, monospace; font-size: 12px; }
.sandbox-side { width: 240px; display: flex; flex-direction: column; gap: 8px; }
.run { margin-top: 12px; }
.run-head { font-size: 12px; color: #606266; margin-bottom: 8px; }
.hint { color: #909399; font-size: 12px; }
</style>
