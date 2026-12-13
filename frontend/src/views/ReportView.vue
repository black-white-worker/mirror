<template>
  <div v-if="report" class="page report-page">
    <PageHeader
      :kicker="`CHECK REPORT · ${report.standardVersion} 版`"
      :title="`${report.labelNo} · ${report.productName}`"
      :description="`品类 ${report.category} · 生成于 ${report.generatedAt} · 共 ${report.total} 条规则`"
    >
      <template #actions>
        <el-button @click="router.push('/check')">返回核对台</el-button>
        <el-radio-group v-model="version" size="small">
          <el-radio-button label="2011" value="2011">2011 版</el-radio-button>
          <el-radio-button label="2025" value="2025">2025 版</el-radio-button>
        </el-radio-group>
        <el-button type="primary" :loading="rechecking" @click="recheck">重新核对</el-button>
      </template>
    </PageHeader>

    <div class="report-stats">
      <div class="report-stat">
        <div class="report-stat__num">{{ report.total }}</div>
        <div class="report-stat__label">规则总数</div>
      </div>
      <div class="report-stat report-stat--pass">
        <div class="report-stat__num">{{ report.passed }}</div>
        <div class="report-stat__label">已通过</div>
      </div>
      <div class="report-stat report-stat--fail">
        <div class="report-stat__num">{{ report.mismatch }}</div>
        <div class="report-stat__label">不一致</div>
      </div>
      <div class="report-stat report-stat--warn">
        <div class="report-stat__num">{{ report.needVerify }}</div>
        <div class="report-stat__label">需核实</div>
      </div>
      <div class="report-stat report-stat--muted">
        <div class="report-stat__num">{{ report.insufficient }}</div>
        <div class="report-stat__label">信息不足</div>
      </div>
      <div class="report-stat">
        <div class="report-stat__num">{{ report.issues.length }}</div>
        <div class="report-stat__label">问题条目</div>
      </div>
    </div>

    <div class="module-grid">
      <ModuleCard title="证据位置" hint="只展示原图，不再叠加坐标框" :interactive="!!report.imageKey" @open="imageOpen = true">
        <div v-if="report.imageKey" class="evidence-row">
          <div class="evidence-thumb">
            <img :src="imageUrl(report.imageKey)" alt="标签原图" />
          </div>
          <div class="evidence-meta">
            <p class="evidence-meta__title">标签原图已存档</p>
            <p class="evidence-meta__sub">缩略图只用于快速定位</p>
            <p class="evidence-meta__hint">点开卡片看完整大图，可放大、可新窗口打开。</p>
          </div>
        </div>
        <div v-else class="evidence-thumb__hint">
          本标签是文字录入，没有原图。图片是可选素材，不影响规则核对；<br />需要留档可在核对台上传照片重新识别。
        </div>
        <template #footer>
          <span>{{ report.imageKey ? '点击查看大图' : '无原图（可选）' }}</span>
          <el-tag v-if="report.imageKey" size="small" effect="plain">缩略图</el-tag>
        </template>
      </ModuleCard>

      <ModuleCard
        title="问题清单"
        hint="点开看规范描述与整改建议"
        :badge="report.issues.length"
        @open="issueOpen = true"
      >
        <template v-if="report.issues.length">
          <div v-for="issue in report.issues.slice(0, 3)" :key="issue.ruleCode" class="mini-issue">
            <span class="mini-issue__code">{{ issue.ruleCode }}</span>
            <span class="mini-issue__name">{{ issue.ruleName }}</span>
            <StatusBadge :status="issue.status" />
          </div>
        </template>
        <div v-else class="module-card__empty">全部规则通过，没有需要处理的条目。</div>
        <template #footer>
          <span>{{ report.mismatch }} 条不一致 · {{ report.needVerify }} 条需核实</span>
          <span>查看全部 →</span>
        </template>
      </ModuleCard>

      <ModuleCard title="整改模拟" hint="只算内存，不落库，可反复试" @open="openRectify()">
        <template v-if="rectifyResult">
          <div class="mini-issue">
            <span class="mini-issue__name">已解决 {{ rectifyResult.solved.length }} 条</span>
            <span class="mini-issue__name">仍存在 {{ rectifyResult.remaining.length }} 条</span>
          </div>
          <div class="mini-issue">
            <span class="mini-issue__name">新增 {{ rectifyResult.added.length }} 条</span>
            <el-tag size="small" :type="rectifyResult.consistent ? 'success' : 'danger'" effect="plain">
              {{ rectifyResult.consistent ? '局部/全量一致' : '局部/全量不一致' }}
            </el-tag>
          </div>
          <div class="mini-issue"><span class="mini-issue__name">{{ rectifyResult.fieldKey }} → {{ rectifyResult.newValue }}</span></div>
        </template>
        <div v-else class="module-card__empty">
          选一个字段改成期望值，先看问题会不会消失，再决定是否保存。
        </div>
        <template #footer>
          <span>不写库</span>
          <span>开始试算 →</span>
        </template>
      </ModuleCard>

      <ModuleCard title="换版差异" hint="2011 → 2025 的规则级变化" :badge="diffItems.length" @open="migrationOpen = true">
        <div class="tag-row">
          <el-tag size="small" type="success" effect="plain">新增 {{ diff?.added ?? 0 }}</el-tag>
          <el-tag size="small" type="info" effect="plain">废除 {{ diff?.removed ?? 0 }}</el-tag>
          <el-tag size="small" type="warning" effect="plain">变化 {{ diff?.changed ?? 0 }}</el-tag>
        </div>
        <div class="mini-issue">
          <span class="mini-issue__name">已落库整改清单 {{ planItems.length }} 条</span>
        </div>
        <template #footer>
          <span>规则级差异</span>
          <span>查看并生成清单 →</span>
        </template>
      </ModuleCard>

      <ModuleCard title="整改清单" hint="落库的行动项，勾选只记录人工确认" :badge="`${planDone}/${planItems.length}`" @open="planOpen = true">
        <template v-if="planItems.length">
          <div class="mini-issue"><span class="mini-issue__name">已完成 {{ planDone }} 条</span></div>
          <el-progress :percentage="planPercent" :stroke-width="8" :show-text="false" />
          <div class="mini-issue"><span class="mini-issue__name">待处理 {{ planItems.length - planDone }} 条</span></div>
        </template>
        <div v-else class="module-card__empty">
          <p style="margin: 0 0 8px">还没有落库清单。生成后才会写进数据库，供勾选和导出。</p>
          <el-button size="small" type="primary" :loading="planning" @click.stop="generatePlan">生成整改清单（落库）</el-button>
        </div>
        <template #footer>
          <span>{{ planItems.length ? `${planPercent}% 完成` : '未生成' }}</span>
          <span>{{ planItems.length ? '查看清单 →' : '先落库 →' }}</span>
        </template>
      </ModuleCard>

      <ModuleCard title="报告与导出" hint="Excel 给品控，CSV 给系统对接" @open="exportOpen = true">
        <div class="drawer-kv">
          <dt>标准版本</dt>
          <dd>{{ report.standardVersion }} 版 · {{ report.total }} 条规则</dd>
          <dt>生成时间</dt>
          <dd>{{ report.generatedAt }}</dd>
          <dt>数据来源</dt>
          <dd>{{ report.imageKey ? '图片识别 + 规则引擎' : '文字录入 + 规则引擎' }}</dd>
        </div>
        <template #footer>
          <span>辅助核对，不构成合规认定</span>
          <span>导出 →</span>
        </template>
      </ModuleCard>
    </div>

    <el-alert class="safe-notice" :title="report.safeNotice" type="info" :closable="false" show-icon />

    <!-- 证据大图 -->
    <el-dialog v-model="imageOpen" title="标签原图" width="920px" append-to-body>
      <img v-if="report.imageKey" :src="imageUrl(report.imageKey)" class="evidence-preview" alt="标签原图" />
      <template #footer>
        <el-button @click="imageOpen = false">关闭</el-button>
        <el-button type="primary" @click="openImageTab">新窗口打开</el-button>
      </template>
    </el-dialog>

    <!-- 问题清单 -->
    <DetailDrawer
      v-model="issueOpen"
      title="问题清单"
      :subtitle="`${report.issues.length} 条待处理 · ${report.standardVersion} 版`"
      size="820px"
    >
      <div v-if="!report.issues.length" class="module-card__empty" style="margin: 40px 0">
        全部规则通过，没有需要处理的条目。
      </div>

      <article v-for="issue in report.issues" :key="issue.ruleCode" class="issue-card">
        <div class="issue-card__head">
          <span class="issue-card__code" title="规则编号：BJ- 前缀表示标镜内置规则，中段是类别（DATE 日期、NUT 营养、CLM 声称…），末段是序号">{{ issue.ruleCode }}</span>
          <span class="issue-card__name">{{ issue.ruleName }}</span>
          <StatusBadge :status="issue.status" />
          <span class="issue-card__clause">条款 {{ issue.clauseNo || '—' }}</span>
        </div>

        <div class="issue-card__body">
          <p class="drawer-text">{{ issue.humanText }}</p>

          <dl class="drawer-kv">
            <dt>实际值</dt>
            <dd>{{ issue.actualValue || '（缺失）' }}</dd>
            <dt>期望</dt>
            <dd>{{ issue.expectedDesc || issue.expectedValue || '—' }}</dd>
            <template v-if="issue.expectedValue && issue.expectedDesc && issue.expectedValue !== issue.expectedDesc">
              <dt>判定口径</dt>
              <dd class="drawer-kv__muted">{{ issue.expectedValue }}</dd>
            </template>
            <dt>处置级别</dt>
            <dd>{{ actionLabel(issue.actionLevel) }}</dd>
          </dl>

          <div>
            <h5 class="drawer-section__title">规范描述（要点摘录，非标准原文）</h5>
            <p class="drawer-quote">{{ issue.clauseText || '条款库未收录该条款，请以标准正式文本为准。' }}</p>
          </div>

          <div class="suggestion-box">{{ issue.suggestion || '按期望值修正后重新核对。' }}</div>

          <div class="tag-row">
            <el-button size="small" type="primary" plain @click="openRectify(issue)">拿这条去模拟整改</el-button>
            <el-button v-if="report.imageKey" size="small" plain @click="imageOpen = true">查看原图</el-button>
            <el-popover placement="bottom-start" :width="520" trigger="click">
              <template #reference>
                <el-button size="small" text>判定轨迹</el-button>
              </template>
              <pre class="trace-json">{{ prettyTrace(issue.trace) }}</pre>
            </el-popover>
          </div>
        </div>
      </article>
    </DetailDrawer>

    <!-- 整改模拟 -->
    <DetailDrawer
      v-model="rectifyOpen"
      title="整改模拟"
      subtitle="只在内存里算，不落库；确认后才写字段并重算依赖规则"
      size="760px"
    >
      <div class="drawer-section">
        <h4 class="drawer-section__title">改一个字段试试</h4>
        <el-form label-position="top">
          <el-form-item label="字段">
            <el-select v-model="rectifyForm.fieldKey" filterable placeholder="选择要改的字段" style="width: 100%">
              <el-option v-for="f in fields" :key="f.fieldKey" :label="`${f.fieldLabel}（${f.fieldKey}）`" :value="f.fieldKey" />
            </el-select>
          </el-form-item>
          <el-form-item label="改成">
            <el-input v-model="rectifyForm.value" type="textarea" :rows="2" :placeholder="rectifyPlaceholder" />
          </el-form-item>
          <el-button type="primary" :loading="rectifying" @click="runRectify">反事实试算</el-button>
          <el-button :disabled="!rectifyResult" type="success" plain :loading="applying" @click="applyRectify">
            确认保存（只重算依赖规则）
          </el-button>
        </el-form>
      </div>

      <template v-if="rectifyResult">
        <div class="drawer-section">
          <h4 class="drawer-section__title">一致性校验</h4>
          <el-alert
            :type="rectifyResult.consistent ? 'success' : 'error'"
            :closable="false"
            show-icon
            :title="rectifyResult.consistent ? '局部重算与全量重算一致，可以保存' : '局部与全量不一致，先别保存，这是引擎缺陷'"
          />
        </div>

        <div class="drawer-section">
          <h4 class="drawer-section__title">已解决 {{ rectifyResult.solved.length }}</h4>
          <p v-if="!rectifyResult.solved.length" class="drawer-text">没有条目被解决。</p>
          <div v-for="item in rectifyResult.solved" :key="item.ruleCode" class="mini-issue">
            <span class="mini-issue__code">{{ item.ruleCode }}</span>
            <span class="mini-issue__name">{{ item.ruleName }}</span>
            <StatusBadge :status="item.status" />
          </div>
        </div>

        <div class="drawer-section">
          <h4 class="drawer-section__title">仍存在 {{ rectifyResult.remaining.length }}</h4>
          <p v-if="!rectifyResult.remaining.length" class="drawer-text">没有残留问题。</p>
          <div v-for="item in rectifyResult.remaining" :key="item.ruleCode" class="mini-issue">
            <span class="mini-issue__code">{{ item.ruleCode }}</span>
            <span class="mini-issue__name">{{ item.ruleName }}</span>
            <StatusBadge :status="item.status" />
          </div>
        </div>

        <div class="drawer-section">
          <h4 class="drawer-section__title">新增 {{ rectifyResult.added.length }}</h4>
          <p v-if="!rectifyResult.added.length" class="drawer-text">没有改出新问题。</p>
          <div v-for="item in rectifyResult.added" :key="item.ruleCode" class="mini-issue">
            <span class="mini-issue__code">{{ item.ruleCode }}</span>
            <span class="mini-issue__name">{{ item.ruleName }}</span>
            <StatusBadge :status="item.status" />
          </div>
        </div>
      </template>
    </DetailDrawer>

    <!-- 换版差异 -->
    <DetailDrawer
      v-model="migrationOpen"
      title="换版差异"
      subtitle="2011 → 2025：同一条规则在两版下的结论变化"
      size="920px"
    >
      <div class="tag-row" style="margin-bottom: 12px">
        <el-tag size="small" type="success" effect="plain">新增 {{ diff?.added ?? 0 }}</el-tag>
        <el-tag size="small" type="info" effect="plain">废除 {{ diff?.removed ?? 0 }}</el-tag>
        <el-tag size="small" type="warning" effect="plain">变化 {{ diff?.changed ?? 0 }}</el-tag>
        <el-button size="small" @click="loadDiff">重新计算</el-button>
        <el-button size="small" type="primary" :loading="planning" @click="generatePlan">生成整改清单（落库）</el-button>
      </div>

      <el-table :data="diffItems" size="small" border max-height="520">
        <el-table-column prop="ruleCode" label="规则" width="130" />
        <el-table-column prop="ruleName" label="名称" min-width="190" show-overflow-tooltip />
        <el-table-column label="变化" width="96">
          <template #default="{ row }">
            <el-tag size="small" :type="changeTypeTone(row.changeType)" effect="plain">{{ changeTypeLabel(row.changeType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="affectedField" label="字段" width="130" show-overflow-tooltip />
        <el-table-column prop="action" label="建议动作" min-width="180" show-overflow-tooltip />
        <el-table-column label="前后结论" width="210">
          <template #default="{ row }">
            <span class="status-text">{{ statusLabel(row.beforeStatus) }}</span>
            <span class="arrow">→</span>
            <span class="status-text">{{ statusLabel(row.afterStatus) }}</span>
          </template>
        </el-table-column>
      </el-table>
      <p v-if="!diffItems.length" class="drawer-text" style="margin-top: 12px">两版结论一致，没有差异。</p>

      <div class="drawer-callout">
        <div>
          <p class="drawer-callout__title">生成后会真正写进数据库</p>
          <p class="drawer-callout__desc">
            当前已有 {{ planItems.length }} 条整改项。点右侧按钮会把这次差异落库，
            之后可以在“整改清单”里逐条勾选完成、导出 xlsx，历史会话不会被改动。
          </p>
        </div>
        <el-button type="primary" :loading="planning" @click="generatePlan">
          {{ planItems.length ? '重新生成并落库' : '生成并落库' }}
        </el-button>
      </div>

      <div v-if="planItems.length" class="drawer-callout drawer-callout--ok">
        <div>
          <p class="drawer-callout__title">已落库 {{ planItems.length }} 条</p>
          <p class="drawer-callout__desc">已完成 {{ planDone }} 条，待处理 {{ planItems.length - planDone }} 条。</p>
        </div>
        <el-button plain @click="openPlanFromDiff">去勾选 / 导出</el-button>
      </div>
    </DetailDrawer>

    <!-- 整改清单 -->
    <DetailDrawer v-model="planOpen" title="整改清单" :subtitle="`${planDone}/${planItems.length} 已完成`" size="820px">
      <div class="drawer-section">
        <el-progress :percentage="planPercent" :stroke-width="10" />
      </div>
      <el-checkbox-group v-model="doneIds" class="plan-list" @change="onPlanChange">
        <label v-for="item in planItems" :key="item.id" class="plan-item">
          <el-checkbox :value="item.id" />
          <span class="plan-item__body">
            <span class="plan-item__title">{{ item.ruleCode }} · {{ item.ruleName }}</span>
            <span class="plan-item__desc">{{ item.action }}</span>
          </span>
          <el-tag size="small" :type="changeTypeTone(item.changeType)" effect="plain">{{ changeTypeLabel(item.changeType) }}</el-tag>
        </label>
      </el-checkbox-group>
      <div v-if="!planItems.length" class="drawer-callout">
        <div>
          <p class="drawer-callout__title">清单还没落库</p>
          <p class="drawer-callout__desc">先按 2011 → 2025 的差异生成清单，生成后这里会出现可勾选的整改项。</p>
        </div>
        <el-button type="primary" :loading="planning" @click="generatePlan">立即生成</el-button>
      </div>
      <template #footer>
        <el-button :disabled="!planItems.length" @click="exportPlan">导出清单</el-button>
        <el-button type="primary" @click="planOpen = false">完成</el-button>
      </template>
    </DetailDrawer>

    <!-- 导出 -->
    <DetailDrawer v-model="exportOpen" title="报告与导出" subtitle="报告是辅助核对材料，不构成合规认定" size="560px">
      <div class="export-list">
        <div class="export-item">
          <div>
            <div class="export-item__title">Excel 报告</div>
            <div class="export-item__desc">含统计、问题行、条款要点，给品控和评委直接打开</div>
          </div>
          <el-button type="primary" plain @click="exportReportXlsx">下载</el-button>
        </div>
        <div class="export-item">
          <div>
            <div class="export-item__title">CSV 明细</div>
            <div class="export-item__desc">UTF-8 BOM，Excel 打开不乱码，便于二次处理</div>
          </div>
          <el-button plain @click="exportReportCsv">下载</el-button>
        </div>
        <div class="export-item">
          <div>
            <div class="export-item__title">换版整改清单</div>
            <div class="export-item__desc">
              {{ planItems.length
                ? `已落库 ${planItems.length} 条，可直接导出`
                : '尚未落库；点“生成并下载”会先写入数据库再导出' }}
            </div>
          </div>
          <el-button v-if="planItems.length" plain @click="exportPlan">下载</el-button>
          <el-button v-else type="primary" plain :loading="planning" @click="generateAndExport">生成并下载</el-button>
        </div>
      </div>
      <el-alert class="safe-notice" :title="report.safeNotice" type="info" :closable="false" show-icon />
    </DetailDrawer>
  </div>

  <div v-else class="page" v-loading="loading" element-loading-text="正在加载报告…" style="min-height: 320px" />
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import ModuleCard from '../components/ModuleCard.vue'
import DetailDrawer from '../components/DetailDrawer.vue'
import StatusBadge from '../components/StatusBadge.vue'
import { api, download, imageUrl } from '../api'

const route = useRoute()
const router = useRouter()
const labelId = computed(() => Number(route.params.id))

const report = ref<any>(null)
const fields = ref<any[]>([])
const diff = ref<any>(null)
const planItems = ref<any[]>([])
const version = ref('2025')
const loading = ref(false)
const rechecking = ref(false)
const rectifying = ref(false)
const applying = ref(false)
const planning = ref(false)

const imageOpen = ref(false)
const issueOpen = ref(false)
const rectifyOpen = ref(false)
const migrationOpen = ref(false)

// 告诉用户“现在是什么值”，比给一个泛泛的示例更好改
const rectifyPlaceholder = computed(() => {
  const f = fields.value.find((x) => x.fieldKey === rectifyForm.fieldKey)
  if (!f) return '例如：能量 2000kJ 6%'
  return `当前：${f.fieldValue || '（空）'}`
})
const planOpen = ref(false)
const exportOpen = ref(false)

const rectifyForm = reactive({ fieldKey: '', value: '' })
const rectifyResult = ref<any>(null)
const doneIds = ref<number[]>([])

const diffItems = computed(() => diff.value?.items || [])
const planDone = computed(() => planItems.value.filter((i) => i.done).length)
const planPercent = computed(() => (planItems.value.length ? Math.round((planDone.value / planItems.value.length) * 100) : 0))

async function load() {
  loading.value = true
  try {
    report.value = await api.report(labelId.value, version.value)
    fields.value = await api.fields(labelId.value)
    await loadDiff()
    await loadPlan()
  } finally {
    loading.value = false
  }
}

async function loadDiff() {
  diff.value = await api.migrationDiff(labelId.value, '2011', '2025')
}

async function loadPlan() {
  planItems.value = await api.migrationItems(labelId.value, '2011', '2025')
  doneIds.value = planItems.value.filter((i) => i.done).map((i) => i.id)
}

async function recheck() {
  rechecking.value = true
  try {
    const session: any = await api.createSession(version.value, labelId.value)
    ElMessage.success(`已重新核对，并记录为会话 #${session.id}`)
    rectifyResult.value = null
    await load()
  } finally {
    rechecking.value = false
  }
}

function openRectify(issue?: any) {
  rectifyResult.value = null
  if (issue) {
    rectifyForm.fieldKey = issue.evidenceFieldKey || ''
    rectifyForm.value = ''
    // 从问题清单跳进来时先收起清单，避免两个抽屉叠在一起
    issueOpen.value = false
  }
  rectifyOpen.value = true
}

async function runRectify() {
  if (!rectifyForm.fieldKey) {
    ElMessage.warning('先选一个字段')
    return
  }
  rectifying.value = true
  try {
    rectifyResult.value = await api.rectify(labelId.value, rectifyForm.fieldKey, rectifyForm.value, version.value)
  } finally {
    rectifying.value = false
  }
}

async function applyRectify() {
  if (!rectifyResult.value) return
  applying.value = true
  try {
    const result: any = await api.correctField(
      labelId.value, rectifyForm.fieldKey, rectifyForm.value, version.value
    )
    ElMessage.success(`已保存，只重算依赖该字段的 ${result.affectedRules} 条规则`)
    rectifyOpen.value = false
    rectifyResult.value = null
    await load()
  } finally {
    applying.value = false
  }
}

async function generatePlan() {
  planning.value = true
  try {
    const result: any = await api.migrationPlan(labelId.value, '2011', '2025')
    diff.value = result
    await loadPlan()
    ElMessage.success(result.persisted ? `清单已落库，共 ${result.persisted} 条` : '清单已生成')
  } finally {
    planning.value = false
  }
}

/** 导出前兜底：没有落库就先落库，避免下载到空表 */
async function generateAndExport() {
  if (!planItems.value.length) {
    await generatePlan()
  }
  if (planItems.value.length) {
    exportPlan()
  } else {
    ElMessage.warning('这次没有需要整改的差异')
  }
}

function openPlanFromDiff() {
  migrationOpen.value = false
  planOpen.value = true
}

async function onPlanChange(values: any[]) {
  const ids = new Set(values.map(Number))
  for (const item of planItems.value) {
    const want = ids.has(item.id)
    if (!!item.done !== want) {
      await api.migrationDone(item.id, want)
      item.done = want
    }
  }
}

function exportReportXlsx() {
  download(`/labels/${labelId.value}/export.xlsx?version=${version.value}`)
}

function exportReportCsv() {
  download(`/labels/${labelId.value}/export?version=${version.value}`)
}

function exportPlan() {
  download(`/migration/export.xlsx?labelId=${labelId.value}&from=2011&to=2025`)
}

function openImageTab() {
  if (report.value?.imageKey) {
    window.open(imageUrl(report.value.imageKey), '_blank')
  }
}

function statusLabel(status?: string) {
  const map: Record<string, string> = {
    PASSED: '通过',
    MISMATCH: '不一致',
    NEED_VERIFY: '需核实',
    INSUFFICIENT: '信息不足'
  }
  return map[status || ''] || status || '—'
}

function changeTypeLabel(type?: string) {
  const map: Record<string, string> = {
    ADDED: '新增',
    REMOVED: '废除',
    REPEALED: '废除',
    CHANGED: '变化',
    SAME: '一致'
  }
  return map[type || ''] || type || '—'
}

function changeTypeTone(type?: string) {
  if (type === 'ADDED') return 'success'
  if (type === 'REMOVED' || type === 'REPEALED') return 'info'
  if (type === 'CHANGED') return 'warning'
  return 'info'
}

function actionLabel(level?: string) {
  if (level === 'MUST_FIX') return '必须整改'
  if (level === 'SHOULD_FIX') return '建议整改'
  if (level === 'SUGGEST') return '可优化'
  return '—'
}

function prettyTrace(trace: any) {
  try {
    return JSON.stringify(trace, null, 2)
  } catch {
    return String(trace)
  }
}

watch(version, () => {
  rectifyResult.value = null
  load()
})

onMounted(load)
</script>

<style scoped>
.report-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.safe-notice {
  margin-top: 2px;
}

.trace-json {
  margin: 0;
  max-height: 360px;
  overflow: auto;
  padding: 10px 12px;
  border-radius: 8px;
  background: #0f1a1f;
  color: #cfe8e2;
  font-family: 'JetBrains Mono', monospace;
  font-size: 11.5px;
  line-height: 1.65;
}

.status-text {
  font-size: 12px;
  color: var(--ink-700);
}

.arrow {
  margin: 0 6px;
  color: var(--ink-400);
}

.plan-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.plan-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: 10px;
  cursor: pointer;
  line-height: 1.5;
}

.plan-item :deep(.el-checkbox) {
  height: auto;
  margin-top: 1px;
}

.plan-item__body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.plan-item__title {
  display: block;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.5;
  color: var(--ink-800);
  word-break: break-word;
}

.plan-item__desc {
  display: block;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-500);
  word-break: break-word;
}

.export-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 16px;
}

.export-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 16px;
  border: 1px solid var(--line);
  border-radius: 10px;
}

.export-item__title {
  font-size: 13px;
  font-weight: 600;
}

.export-item__desc {
  margin-top: 2px;
  font-size: 12px;
  color: var(--ink-500);
}
</style>
