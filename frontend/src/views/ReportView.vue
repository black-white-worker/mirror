<template>
  <div v-if="report" class="page">
    <PageHeader
      kicker="CHECK REPORT"
      :title="`${report.labelNo} · ${report.productName}`"
      :description="`品类 ${report.category} · 标准版本 ${report.standardVersion} · 生成于 ${report.generatedAt}`"
    >
      <template #actions>
        <el-radio-group v-model="version" size="small" @change="reload">
          <el-radio-button value="2011">2011 版</el-radio-button>
          <el-radio-button value="2025">2025 版</el-radio-button>
        </el-radio-group>
        <el-button size="small" @click="recheck" :loading="loading">重新核对</el-button>
        <el-button size="small" type="primary" plain @click="exportXlsx">导出 Excel</el-button>
        <el-button size="small" plain @click="exportCsv">导出 CSV</el-button>
      </template>
    </PageHeader>

    <el-alert :title="report.safeNotice" type="warning" :closable="false" show-icon class="notice" />

    <div class="bj-stat-grid">
      <div v-for="s in statCards" :key="s.key" class="bj-stat" :class="s.cls">
        <div class="bj-stat__num">{{ s.value }}</div>
        <div class="bj-stat__label">{{ s.label }}</div>
      </div>
    </div>

    <div class="report-layout">
      <div class="bj-stack">
        <el-card shadow="never" class="evidence">
          <template #header>
            <div class="card-head">
              <div class="evidence-title">
                <span class="bj-card-title">证据位置</span>
                <el-tag size="small" effect="plain">原图坐标</el-tag>
              </div>
              <el-switch v-model="showBoxes" active-text="显示坐标框" size="small" />
            </div>
          </template>

          <div v-if="report.imageKey" class="stage">
            <img :src="imageUrl(report.imageKey)" class="shot" alt="标签原图" />
            <div
              v-for="f in boxFields"
              :key="f.fieldKey"
              v-show="showBoxes"
              class="box"
              :class="{ active: f.fieldKey === activeField }"
              :style="boxStyle(f)"
            >
              <span class="box-tag">{{ f.fieldLabel || f.fieldKey }}</span>
            </div>
          </div>

          <div v-else class="stage schematic">
            <div class="schematic-note">
              示例标签没有附原图，这里按识别坐标画出示意位置；接真实 OCR 后会叠在照片上。
            </div>
            <div
              v-for="f in boxFields"
              :key="f.fieldKey"
              class="box"
              :class="{ active: f.fieldKey === activeField }"
              :style="boxStyle(f)"
            >
              <span class="box-tag">{{ f.fieldLabel || f.fieldKey }}</span>
            </div>
          </div>

          <div class="evidence-meta">
            <span>画布 {{ imgW }} × {{ imgH }}</span>
            <span>{{ boxFields.length }} 个可定位字段</span>
            <span>低置信度阈值 &lt; {{ threshold }}</span>
          </div>
          <div class="bj-muted evidence-hint">
            点右侧结论里的“定位”会高亮对应字段；低置信度字段会标黄。
          </div>
        </el-card>

        <el-card shadow="never">
          <template #header>
            <div class="card-head">
              <div class="evidence-title">
                <span class="bj-card-title">整改模拟</span>
                <span class="bj-muted">只在内存里算，不落库</span>
              </div>
              <el-tag size="small" type="info" effect="plain">反事实试算</el-tag>
            </div>
          </template>
          <el-form label-position="top" size="small">
            <el-form-item label="字段">
              <el-select v-model="rectifyForm.fieldKey" filterable style="width: 100%">
                <el-option
                  v-for="f in fields"
                  :key="f.fieldKey"
                  :label="`${f.fieldLabel || f.fieldKey}（${f.fieldKey}）`"
                  :value="f.fieldKey"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="改成">
              <el-input v-model="rectifyForm.value" type="textarea" :rows="3" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="rectifying" @click="runRectify">模拟整改</el-button>
              <el-button :disabled="!rectifyResult" @click="applyRectify">
                确认保存（只重算依赖规则）
              </el-button>
            </el-form-item>
          </el-form>

          <div v-if="rectifyResult" class="rectify">
            <div class="rectify-summary">
              <div class="rectify-metric">
                <span>局部 / 全量</span>
                <el-tag :type="rectifyResult.consistent ? 'success' : 'danger'" size="small">
                  {{ rectifyResult.consistent ? '一致' : '不一致' }}
                </el-tag>
              </div>
              <div class="rectify-metric">
                <span>已解决</span>
                <strong>{{ rectifyResult.solved.length }}</strong>
              </div>
              <div class="rectify-metric">
                <span>仍存在</span>
                <strong>{{ rectifyResult.remaining.length }}</strong>
              </div>
              <div class="rectify-metric">
                <span>新增</span>
                <strong>{{ rectifyResult.added.length }}</strong>
              </div>
            </div>
            <div v-for="i in rectifyResult.solved" :key="'s' + i.ruleCode" class="rect-item solved">
              {{ i.ruleCode }} {{ i.ruleName }} → {{ i.statusLabel }}
            </div>
            <div v-for="i in rectifyResult.remaining" :key="'r' + i.ruleCode" class="rect-item">
              {{ i.ruleCode }} {{ i.ruleName }} 仍为 {{ i.statusLabel }}
            </div>
            <div v-for="i in rectifyResult.added" :key="'a' + i.ruleCode" class="rect-item added">
              {{ i.ruleCode }} {{ i.ruleName }} 新增 {{ i.statusLabel }}
            </div>
          </div>
        </el-card>
      </div>

      <div class="bj-stack">
        <el-card shadow="never">
          <template #header>
            <div class="card-head">
              <div class="evidence-title">
                <span class="bj-card-title">问题清单</span>
                <el-tag size="small" effect="plain">{{ report.issues.length }}</el-tag>
              </div>
              <span class="bj-muted">展开看逐节点轨迹与条款要点</span>
            </div>
          </template>

          <el-table
            :data="report.issues"
            size="small"
            row-key="ruleCode"
            :expand-row-keys="expanded"
            empty-text="当前版本没有待处理问题"
            @expand-change="onExpand"
          >
            <el-table-column type="expand">
              <template #default="{ row }">
                <div class="detail">
                  <div class="detail-block">
                    <div class="detail-title">判定轨迹</div>
                    <TraceTree v-if="row.trace" :node="row.trace" />
                    <div v-else class="bj-muted">无轨迹（策略结果直接给出）</div>
                  </div>
                  <div class="detail-block">
                    <div class="detail-title">条款依据 · {{ row.clauseNo }}</div>
                    <div class="clause">{{ row.clauseText || '条款库未收录该条款，请核对标准正式文本' }}</div>
                    <div class="bj-muted detail-human">{{ row.humanText }}</div>
                  </div>
                  <div class="detail-actions">
                    <el-button
                      v-if="row.evidenceFieldKey"
                      size="small"
                      @click="locate(row.evidenceFieldKey)"
                    >
                      在证据区定位 {{ row.evidenceFieldKey }}
                    </el-button>
                    <el-button size="small" @click="prefillRectify(row)">拿这条去模拟整改</el-button>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="规则" min-width="220">
              <template #default="{ row }">
                <div class="rule-code">{{ row.ruleCode }}</div>
                <div class="rule-name">{{ row.ruleName }}</div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="96">
              <template #default="{ row }">
                <StatusBadge :status="row.status" :label="row.statusLabel" />
              </template>
            </el-table-column>
            <el-table-column prop="clauseNo" label="条款" width="74" />
            <el-table-column label="实际 / 期望" min-width="200">
              <template #default="{ row }">
                <div class="actual">{{ row.actualValue || '—' }}</div>
                <div class="expected">期望：{{ row.expectedValue || '—' }}</div>
              </template>
            </el-table-column>
          </el-table>
        </el-card>

        <el-card shadow="never">
          <template #header>
            <div class="card-head">
              <div class="evidence-title">
                <span class="bj-card-title">换版差异</span>
                <span class="bj-muted">{{ diffFrom }} → {{ diffTo }}</span>
              </div>
              <div class="bj-toolbar__group">
                <el-button size="small" @click="loadDiff">重新计算</el-button>
                <el-button size="small" type="primary" plain @click="makePlan" :loading="planning">
                  生成整改清单
                </el-button>
                <el-button size="small" plain @click="exportPlan">导出清单</el-button>
              </div>
            </div>
          </template>

          <el-table :data="diff?.items || []" size="small" max-height="260" empty-text="暂无换版差异">
            <el-table-column prop="ruleCode" label="规则" width="130" />
            <el-table-column prop="changeType" label="变化" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="row.changeType === 'REPEALED' ? 'info' : 'warning'">
                  {{ row.changeType }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="affectedField" label="字段" width="130" />
            <el-table-column prop="action" label="建议动作" />
            <el-table-column label="前后结论" width="150">
              <template #default="{ row }">
                {{ row.beforeStatus || '—' }} → {{ row.afterStatus || '—' }}
              </template>
            </el-table-column>
          </el-table>

          <div v-if="planItems.length" class="plan">
            <div class="plan-title">
              整改清单
              <span class="bj-mono">{{ planItems.filter(i => i.done).length }}/{{ planItems.length }}</span>
              <span class="bj-muted">已完成</span>
            </div>
            <el-table :data="planItems" size="small" max-height="240">
              <el-table-column prop="ruleCode" label="规则" width="130" />
              <el-table-column prop="action" label="动作" />
              <el-table-column label="已完成" width="80">
                <template #default="{ row }">
                  <el-checkbox :model-value="row.done" @change="(v:any) => toggleDone(row, v)" />
                </template>
              </el-table-column>
            </el-table>
          </div>
        </el-card>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api, download, imageUrl, type CheckReport } from '../api'
import PageHeader from '../components/PageHeader.vue'
import StatusBadge from '../components/StatusBadge.vue'
import TraceTree from '../components/TraceTree.vue'

const route = useRoute()
const labelId = Number(route.params.id)
const version = ref('2025')
const loading = ref(false)
const report = ref<CheckReport | null>(null)
const fields = ref<any[]>([])
const threshold = ref(0.85)
const activeField = ref('')
const showBoxes = ref(true)
const expanded = ref<string[]>([])

// 坐标框必须按原图真实尺寸换算；文本标签没有图片档案时退回示意画布
const imgW = ref(1000)
const imgH = ref(1400)
const recognition = ref<any>(null)

const statCards = computed(() => {
  const r = report.value!
  return [
    { key: 'total', label: '规则总数', value: r.total, cls: '' },
    { key: 'passed', label: '已通过', value: r.passed, cls: 'bj-stat--pass' },
    { key: 'mismatch', label: '不一致', value: r.mismatch, cls: 'bj-stat--fail' },
    { key: 'needVerify', label: '需核实', value: r.needVerify, cls: 'bj-stat--warn' },
    { key: 'insufficient', label: '信息不足', value: r.insufficient, cls: 'bj-stat--muted' },
    { key: 'issues', label: '问题条目', value: r.issues.length, cls: '' }
  ]
})

const boxFields = computed(() => fields.value.filter((f: any) => f.bboxW && f.bboxH))

function boxStyle(f: any) {
  return {
    left: `${(f.bboxX / imgW.value) * 100}%`,
    top: `${(f.bboxY / imgH.value) * 100}%`,
    width: `${(f.bboxW / imgW.value) * 100}%`,
    height: `${(f.bboxH / imgH.value) * 100}%`
  }
}

async function reload() {
  loading.value = true
  try {
    report.value = await api.report(labelId, version.value) as CheckReport
    fields.value = await api.fields(labelId)
    recognition.value = null
    try {
      recognition.value = await api.labelImage(labelId)
      const w = recognition.value?.image?.originalWidth
      const h = recognition.value?.image?.originalHeight
      if (w > 0 && h > 0) {
        imgW.value = w
        imgH.value = h
      }
    } catch {
      // 纯文字标签没有图片档案，沿用示意画布
    }
  } finally {
    loading.value = false
  }
}

async function recheck() {
  loading.value = true
  try {
    report.value = await api.check(labelId, version.value) as CheckReport
    ElMessage.success('已重新核对，旧结果被覆盖（同版本幂等）')
  } finally {
    loading.value = false
  }
}

function onExpand(row: any, rows: any[]) {
  expanded.value = rows.map((r: any) => r.ruleCode)
}

function locate(fieldKey: string) {
  activeField.value = fieldKey
  const el = document.querySelector('.evidence')
  el?.scrollIntoView({ behavior: 'smooth', block: 'center' })
}

const rectifyForm = reactive({ fieldKey: '', value: '' })
const rectifyResult = ref<any>(null)
const rectifying = ref(false)

function prefillRectify(row: any) {
  rectifyForm.fieldKey = row.evidenceFieldKey || ''
  const f = fields.value.find((x: any) => x.fieldKey === rectifyForm.fieldKey)
  rectifyForm.value = f?.fieldValue || ''
  rectifyResult.value = null
}

async function runRectify() {
  if (!rectifyForm.fieldKey) {
    ElMessage.warning('先选一个字段')
    return
  }
  rectifying.value = true
  try {
    rectifyResult.value = await api.rectify(labelId, rectifyForm.fieldKey, rectifyForm.value, version.value)
  } finally {
    rectifying.value = false
  }
}

async function applyRectify() {
  const res: any = await api.correctField(labelId, rectifyForm.fieldKey, rectifyForm.value, version.value)
  ElMessage.success(`已保存修正，只重算依赖该字段的 ${res.affectedRules ?? 0} 条规则`)
  rectifyResult.value = null
  report.value = await api.report(labelId, version.value) as CheckReport
  fields.value = await api.fields(labelId)
}

const diffFrom = ref('2011')
const diffTo = ref('2025')
const diff = ref<any>(null)
const planItems = ref<any[]>([])
const planning = ref(false)

async function loadDiff() {
  diff.value = await api.migrationDiff(labelId, diffFrom.value, diffTo.value)
}

async function makePlan() {
  planning.value = true
  try {
    const res: any = await api.migrationPlan(labelId, diffFrom.value, diffTo.value)
    planItems.value = await api.migrationItems(labelId, diffFrom.value, diffTo.value) as any[]
    ElMessage.success(`清单已落库，共 ${res.persisted} 条`)
  } finally {
    planning.value = false
  }
}

async function toggleDone(row: any, value: any) {
  await api.migrationDone(row.id, !!value)
  planItems.value = await api.migrationItems(labelId, diffFrom.value, diffTo.value) as any[]
}

function exportXlsx() {
  download(`/labels/${labelId}/export.xlsx?version=${version.value}`)
}
function exportCsv() {
  download(`/labels/${labelId}/export?version=${version.value}`)
}
function exportPlan() {
  download(`/migration/export.xlsx?labelId=${labelId}&from=${diffFrom.value}&to=${diffTo.value}`)
}

onMounted(async () => {
  const meta: any = await api.meta()
  threshold.value = meta.confidenceThreshold ?? 0.85
  await reload()
  await loadDiff()
  const items: any[] = await api.migrationItems(labelId, diffFrom.value, diffTo.value) as any[]
  planItems.value = items
  // 从批量矩阵点进来时带上 ?rule=，直接展开那一条
  if (typeof route.query.rule === 'string') {
    expanded.value = [route.query.rule]
  }
})
</script>

<style scoped>
.report-layout {
  display: grid;
  grid-template-columns: minmax(0, 0.88fr) minmax(0, 1.12fr);
  gap: 18px;
  align-items: start;
}

.evidence-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.evidence-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  margin-top: 9px;
  color: var(--bj-ink-3);
  font-family: ui-monospace, Consolas, monospace;
  font-size: 10px;
}

.evidence-hint {
  margin-top: 4px;
}

.stage {
  position: relative;
  width: 100%;
  aspect-ratio: 5 / 7;
  overflow: hidden;
  background: #f8fafb;
  border: 1px dashed var(--bj-line-strong);
  border-radius: 9px;
}

.shot {
  width: 100%;
  height: 100%;
  object-fit: contain;
}

.schematic {
  padding: 8px;
}

.schematic-note {
  position: absolute;
  right: 8px;
  bottom: 8px;
  left: 8px;
  color: var(--bj-ink-3);
  font-size: 10px;
  line-height: 1.5;
}

.box {
  position: absolute;
  border: 1px solid rgba(15, 118, 110, 0.55);
  background: rgba(15, 118, 110, 0.08);
  border-radius: 3px;
  transition: all 0.15s ease;
}

.box.active {
  border-color: var(--bj-danger);
  background: rgba(180, 35, 24, 0.12);
  box-shadow: 0 0 0 2px rgba(180, 35, 24, 0.18);
}

.box-tag {
  position: absolute;
  top: -16px;
  left: 0;
  color: var(--bj-primary);
  font-size: 9px;
  white-space: nowrap;
}

.box.active .box-tag {
  color: var(--bj-danger);
}

.detail {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 10px 16px 16px;
}

.detail-block {
  min-width: 0;
}

.detail-title {
  margin-bottom: 6px;
  color: var(--bj-ink);
  font-size: 12px;
  font-weight: 650;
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

.detail-human {
  margin-top: 5px;
}

.detail-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.rule-code {
  color: var(--bj-ink);
  font-family: ui-monospace, Consolas, monospace;
  font-size: 11px;
  font-weight: 600;
}

.rule-name {
  margin-top: 2px;
  color: var(--bj-ink-3);
  font-size: 11px;
}

.actual {
  color: var(--bj-ink-2);
  font-size: 11px;
  line-height: 1.55;
  word-break: break-all;
}

.expected {
  margin-top: 2px;
  color: var(--bj-ink-3);
  font-size: 10px;
  line-height: 1.5;
}

.rectify {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-top: 12px;
  margin-top: 4px;
  border-top: 1px dashed var(--bj-line);
}

.rectify-summary {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 6px;
  margin-bottom: 3px;
}

.rectify-metric {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 7px 8px;
  color: var(--bj-ink-3);
  font-size: 10px;
  background: var(--bj-surface-muted);
  border: 1px solid var(--bj-line);
  border-radius: 6px;
}

.rectify-metric strong {
  color: var(--bj-ink);
  font-family: ui-monospace, Consolas, monospace;
  font-size: 14px;
}

.rect-item {
  color: var(--bj-ink-3);
  font-size: 11px;
  line-height: 1.55;
}

.rect-item.solved {
  color: var(--bj-success);
}

.rect-item.added {
  color: var(--bj-danger);
}

.plan {
  padding-top: 12px;
  margin-top: 12px;
  border-top: 1px dashed var(--bj-line);
}

.plan-title {
  display: flex;
  align-items: baseline;
  gap: 7px;
  margin-bottom: 7px;
  color: var(--bj-ink);
  font-size: 12px;
  font-weight: 650;
}

@media (max-width: 1180px) {
  .report-layout {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 560px) {
  .rectify-summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
