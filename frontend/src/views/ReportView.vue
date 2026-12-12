<template>
  <div class="page" v-if="report">
    <div class="head">
      <div>
        <div class="title">
          {{ report.labelNo }} · {{ report.productName }}
          <el-tag size="small" type="info" style="margin-left: 8px">{{ report.category }}</el-tag>
        </div>
        <div class="sub">标准版本 {{ report.standardVersion }} · 生成于 {{ report.generatedAt }}</div>
      </div>
      <div class="head-actions">
        <el-radio-group v-model="version" size="small" @change="reload">
          <el-radio-button value="2011">2011 版</el-radio-button>
          <el-radio-button value="2025">2025 版</el-radio-button>
        </el-radio-group>
        <el-button size="small" @click="recheck" :loading="loading">重新核对</el-button>
        <el-button size="small" type="primary" plain @click="exportXlsx">导出 Excel</el-button>
        <el-button size="small" plain @click="exportCsv">导出 CSV</el-button>
      </div>
    </div>

    <el-alert :title="report.safeNotice" type="warning" :closable="false" show-icon class="notice" />

    <el-row :gutter="12" class="stats">
      <el-col :span="4" v-for="s in statCards" :key="s.key">
        <div class="stat" :class="s.cls">
          <div class="num">{{ s.value }}</div>
          <div class="label">{{ s.label }}</div>
        </div>
      </el-col>
    </el-row>

    <el-row :gutter="16">
      <el-col :span="10">
        <el-card shadow="never" class="evidence">
          <template #header>
            <div class="card-head">
              <span>证据位置</span>
              <el-switch v-model="showBoxes" active-text="显示坐标框" size="small" />
            </div>
          </template>

          <div v-if="report.imageKey" class="stage">
            <img :src="imageUrl(report.imageKey)" class="shot" alt="标签原图" />
            <div v-for="f in boxFields" :key="f.fieldKey" v-show="showBoxes" class="box"
                 :class="{ active: f.fieldKey === activeField }"
                 :style="boxStyle(f)">
              <span class="box-tag">{{ f.fieldLabel || f.fieldKey }}</span>
            </div>
          </div>

          <div v-else class="stage schematic">
            <div class="schematic-note">
              示例标签没有附原图，这里按识别坐标画出示意位置；接真实 OCR 后会叠在照片上。
            </div>
            <div v-for="f in boxFields" :key="f.fieldKey" class="box"
                 :class="{ active: f.fieldKey === activeField }" :style="boxStyle(f)">
              <span class="box-tag">{{ f.fieldLabel || f.fieldKey }}</span>
            </div>
          </div>

          <div class="hint">
            点右侧结论里的“定位”会高亮对应字段。低置信度字段（&lt; {{ threshold }}) 会标黄。
          </div>
        </el-card>

        <el-card shadow="never" style="margin-top: 14px">
          <template #header>
            <div class="card-head"><span>整改模拟</span>
              <span class="hint">只在内存里算，不落库</span>
            </div>
          </template>
          <el-form label-width="72px" size="small">
            <el-form-item label="字段">
              <el-select v-model="rectifyForm.fieldKey" filterable style="width: 100%">
                <el-option v-for="f in fields" :key="f.fieldKey" :label="`${f.fieldLabel || f.fieldKey}（${f.fieldKey}）`"
                           :value="f.fieldKey" />
              </el-select>
            </el-form-item>
            <el-form-item label="改成">
              <el-input v-model="rectifyForm.value" type="textarea" :rows="3" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="rectifying" @click="runRectify">模拟整改</el-button>
              <el-button :disabled="!rectifyResult" @click="applyRectify">确认保存（只重算依赖规则）</el-button>
            </el-form-item>
          </el-form>

          <div v-if="rectifyResult" class="rectify">
            <div class="rect-line">
              局部与全量重算
              <el-tag :type="rectifyResult.consistent ? 'success' : 'danger'" size="small">
                {{ rectifyResult.consistent ? '一致' : '不一致' }}
              </el-tag>
            </div>
            <div class="rect-line">已解决 {{ rectifyResult.solved.length }} · 仍存在 {{ rectifyResult.remaining.length }} · 新增 {{ rectifyResult.added.length }}</div>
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
      </el-col>

      <el-col :span="14">
        <el-card shadow="never">
          <template #header>
            <div class="card-head">
              <span>问题清单（{{ report.issues.length }}）</span>
              <span class="hint">展开可看逐节点轨迹与条款要点</span>
            </div>
          </template>

          <el-table :data="report.issues" size="small" row-key="ruleCode" :expand-row-keys="expanded"
                    @expand-change="onExpand">
            <el-table-column type="expand">
              <template #default="{ row }">
                <div class="detail">
                  <div class="detail-block">
                    <div class="detail-title">判定轨迹</div>
                    <TraceTree v-if="row.trace" :node="row.trace" />
                    <div v-else class="hint">无轨迹（策略结果直接给出）</div>
                  </div>
                  <div class="detail-block">
                    <div class="detail-title">条款依据 · {{ row.clauseNo }}</div>
                    <div class="clause">{{ row.clauseText || '条款库未收录该条款，请核对标准正式文本' }}</div>
                    <div class="hint">{{ row.humanText }}</div>
                  </div>
                  <div class="detail-actions">
                    <el-button v-if="row.evidenceFieldKey" size="small" @click="locate(row.evidenceFieldKey)">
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
            <el-table-column label="状态" width="88">
              <template #default="{ row }">
                <span class="badge" :class="'st-' + row.status">{{ row.statusLabel }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="clauseNo" label="条款" width="72" />
            <el-table-column label="实际 / 期望" min-width="200">
              <template #default="{ row }">
                <div class="actual">{{ row.actualValue || '—' }}</div>
                <div class="expected">期望：{{ row.expectedValue || '—' }}</div>
              </template>
            </el-table-column>
          </el-table>
        </el-card>

        <el-card shadow="never" style="margin-top: 14px">
          <template #header>
            <div class="card-head">
              <span>换版差异 {{ diffFrom }} → {{ diffTo }}</span>
              <div>
                <el-button size="small" @click="loadDiff">重新计算</el-button>
                <el-button size="small" type="primary" plain @click="makePlan" :loading="planning">
                  生成整改清单
                </el-button>
                <el-button size="small" plain @click="exportPlan">导出清单</el-button>
              </div>
            </div>
          </template>

          <el-table :data="diff?.items || []" size="small" max-height="260">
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
            <div class="plan-title">整改清单（{{ planItems.filter(i => i.done).length }}/{{ planItems.length }} 已完成）</div>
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
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api, download, imageUrl, type CheckReport } from '../api'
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
    { key: 'total', label: '规则总数', value: r.total, cls: 'c-total' },
    { key: 'passed', label: '已通过', value: r.passed, cls: 'c-passed' },
    { key: 'mismatch', label: '不一致', value: r.mismatch, cls: 'c-mismatch' },
    { key: 'needVerify', label: '需核实', value: r.needVerify, cls: 'c-verify' },
    { key: 'insufficient', label: '信息不足', value: r.insufficient, cls: 'c-insufficient' },
    { key: 'issues', label: '问题条目', value: r.issues.length, cls: 'c-total' }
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
.page { display: flex; flex-direction: column; gap: 14px; }
.head { display: flex; justify-content: space-between; align-items: flex-end; }
.title { font-size: 18px; font-weight: 600; }
.sub { color: #909399; font-size: 12px; margin-top: 4px; }
.head-actions { display: flex; gap: 8px; align-items: center; }
.notice { border-radius: 8px; }
.card-head { display: flex; justify-content: space-between; align-items: center; }
.stats { margin-top: 2px; }
.stat { border-radius: 10px; padding: 12px; text-align: center; background: #f6f7f9; border: 1px solid #ebeef5; }
.stat .num { font-size: 22px; font-weight: 700; }
.stat .label { font-size: 12px; color: #606266; margin-top: 2px; }
.c-passed { background: #f0f9eb; border-color: #e1f3d8; }
.c-passed .num { color: #529b2e; }
.c-mismatch { background: #fef0f0; border-color: #fde2e2; }
.c-mismatch .num { color: #c45656; }
.c-verify { background: #fdf6ec; border-color: #faecd8; }
.c-verify .num { color: #b88230; }
.c-insufficient { background: #f4f4f5; }
.c-insufficient .num { color: #73767a; }
.stage { position: relative; width: 100%; aspect-ratio: 5 / 7; background: #fafafa; border: 1px dashed #dcdfe6; border-radius: 8px; overflow: hidden; }
.shot { width: 100%; height: 100%; object-fit: contain; }
.schematic { padding: 8px; }
.schematic-note { position: absolute; left: 8px; right: 8px; bottom: 8px; font-size: 11px; color: #a8abb2; }
.box { position: absolute; border: 1px solid rgba(64, 158, 255, .55); background: rgba(64, 158, 255, .08); border-radius: 3px; transition: all .15s; }
.box.active { border-color: #f56c6c; background: rgba(245, 108, 108, .15); box-shadow: 0 0 0 2px rgba(245, 108, 108, .2); }
.box-tag { position: absolute; left: 0; top: -16px; font-size: 10px; color: #409eff; white-space: nowrap; }
.detail { padding: 8px 16px 16px; display: flex; flex-direction: column; gap: 12px; }
.detail-title { font-weight: 600; font-size: 13px; margin-bottom: 6px; }
.clause { background: #f7f8fa; border-left: 3px solid #409eff; padding: 8px 10px; font-size: 12px; line-height: 1.7; }
.detail-actions { display: flex; gap: 8px; }
.rule-code { font-family: ui-monospace, Consolas, monospace; font-size: 12px; color: #303133; }
.rule-name { font-size: 12px; color: #606266; margin-top: 2px; }
.actual { font-size: 12px; word-break: break-all; }
.expected { font-size: 11px; color: #909399; margin-top: 2px; }
.badge { padding: 2px 8px; border-radius: 10px; font-size: 12px; }
.st-PASSED { background: #f0f9eb; color: #529b2e; }
.st-MISMATCH { background: #fef0f0; color: #c45656; }
.st-NEED_VERIFY { background: #fdf6ec; color: #b88230; }
.st-INSUFFICIENT { background: #f4f4f5; color: #73767a; }
.rectify { border-top: 1px dashed #ebeef5; padding-top: 10px; font-size: 12px; display: flex; flex-direction: column; gap: 6px; }
.rect-line { color: #606266; }
.rect-item { color: #909399; }
.rect-item.solved { color: #529b2e; }
.rect-item.added { color: #c45656; }
.plan { margin-top: 12px; }
.plan-title { font-size: 13px; font-weight: 600; margin-bottom: 6px; }
.hint { color: #909399; font-size: 12px; }
</style>
