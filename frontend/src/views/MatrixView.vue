<template>
  <div class="page">
    <PageHeader
      kicker="MATRIX"
      title="批量核对矩阵"
      description="把多个标签和多条规则压进一张矩阵，快速看出问题集中在哪个标签、哪条规则，以及哪些格子需要人工核实。"
    >
      <template #actions>
        <el-radio-group v-model="version" size="small" @change="load">
          <el-radio-button value="2011">2011 版</el-radio-button>
          <el-radio-button value="2025">2025 版</el-radio-button>
        </el-radio-group>
        <el-button size="small" :loading="checking" @click="batchCheck">全部重跑并存档</el-button>
        <el-button size="small" plain @click="exportXlsx">导出 Excel</el-button>
      </template>
    </PageHeader>

    <div v-if="matrix" class="bj-stat-grid matrix-summary">
      <div class="bj-stat">
        <div class="bj-stat__num">{{ matrix.summary.labels }}</div>
        <div class="bj-stat__label">标签</div>
      </div>
      <div class="bj-stat">
        <div class="bj-stat__num">{{ matrix.ruleCodes.length }}</div>
        <div class="bj-stat__label">规则</div>
      </div>
      <div class="bj-stat bj-stat--fail">
        <div class="bj-stat__num">{{ matrix.summary.issues }}</div>
        <div class="bj-stat__label">问题格</div>
      </div>
      <div class="bj-stat bj-stat--pass">
        <div class="bj-stat__num">{{ matrix.summary.passed }}</div>
        <div class="bj-stat__label">通过格</div>
      </div>
      <div class="bj-stat bj-stat--warn">
        <div class="bj-stat__num">{{ matrix.summary.needVerify }}</div>
        <div class="bj-stat__label">需核实</div>
      </div>
      <div class="bj-stat bj-stat--fail">
        <div class="bj-stat__num">{{ matrix.summary.internalIssues }}</div>
        <div class="bj-stat__label">内部不一致</div>
      </div>
      <div class="bj-stat bj-stat--warn">
        <div class="bj-stat__num">{{ matrix.summary.packagingPending }}</div>
        <div class="bj-stat__label">包材待换</div>
      </div>
    </div>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <div class="matrix-title">
            <span class="bj-card-title">矩阵视图</span>
            <el-tag size="small" effect="plain">{{ version }} 版</el-tag>
          </div>
          <div class="matrix-legend">
            <span><i class="legend-dot passed"></i>通过</span>
            <span><i class="legend-dot failed"></i>不一致</span>
            <span><i class="legend-dot verify"></i>需核实</span>
            <span><i class="legend-dot insufficient"></i>信息不足</span>
          </div>
        </div>
      </template>

      <div class="bj-muted matrix-hint">
        空白格表示该规则不适用于此品类；鼠标悬停看规则名称，点格子进对应标签的报告。
      </div>

      <el-table
        v-if="matrix"
        :data="matrix.rows"
        size="small"
        border
        max-height="560"
        empty-text="暂无矩阵数据"
        :cell-class-name="cellClass"
      >
        <el-table-column prop="labelNo" label="标签" width="92" fixed />
        <el-table-column prop="productName" label="产品" width="150" fixed />
        <el-table-column prop="skuCode" label="SKU" width="120" />
        <el-table-column label="包材" width="100">
          <template #default="{ row }">{{ row.packagingStatus }}</template>
        </el-table-column>
        <el-table-column
          v-for="(code, i) in matrix.ruleCodes"
          :key="code"
          :label="code"
          width="78"
          align="center"
        >
          <template #header>
            <el-tooltip :content="matrix.ruleNames[i]" placement="top">
              <span class="code-head">{{ code }}</span>
            </el-tooltip>
          </template>
          <template #default="{ row }">
            <span
              class="cell"
              :class="'s-' + (row.statuses[i] || 'NA')"
              @click="go(row.labelId, matrix.ruleCodes[i])"
            >
              {{ mark(row.statuses[i]) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="internalIssues" label="内部不一致" width="94" align="center" />
      </el-table>

      <div v-if="matrix" class="matrix-foot">
        <span>生成时间 {{ matrix.generatedAt }}</span>
        <span class="bj-mono">{{ matrix.rows.length }} 行 × {{ matrix.ruleCodes.length }} 列</span>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import { api, download } from '../api'

const router = useRouter()
const version = ref('2025')
const matrix = ref<any>(null)
const checking = ref(false)

function mark(status?: string) {
  if (!status) return ''
  if (status === 'PASSED') return '✓'
  if (status === 'MISMATCH') return '✕'
  if (status === 'NEED_VERIFY') return '?'
  if (status === 'INSUFFICIENT') return '–'
  return status.slice(0, 1)
}

function cellClass() {
  return 'cell-col'
}

async function load() {
  matrix.value = await api.matrix(version.value)
}

async function batchCheck() {
  checking.value = true
  try {
    await api.batchCheck(version.value)
    ElMessage.success('全量重跑完成，结果已写入 check_result')
    await load()
  } finally {
    checking.value = false
  }
}

function exportXlsx() {
  download(`/matrix/export.xlsx?version=${version.value}`)
}

function go(labelId: number, ruleCode: string) {
  router.push({ path: `/report/${labelId}`, query: { rule: ruleCode, version: version.value } })
}

onMounted(load)
</script>

<style scoped>
.matrix-summary {
  grid-template-columns: repeat(7, minmax(0, 1fr));
}

.matrix-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.matrix-legend {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  color: var(--bj-ink-3);
  font-size: 10px;
}

.matrix-legend span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.legend-dot {
  display: inline-block;
  width: 7px;
  height: 7px;
  border-radius: 2px;
}

.legend-dot.passed {
  background: var(--bj-success);
}

.legend-dot.failed {
  background: var(--bj-danger);
}

.legend-dot.verify {
  background: var(--bj-warning);
}

.legend-dot.insufficient {
  background: var(--bj-muted);
}

.matrix-hint {
  margin-bottom: 8px;
}

.code-head {
  color: var(--bj-ink-2);
  font-family: ui-monospace, Consolas, monospace;
  font-size: 10px;
  font-weight: 600;
}

.cell {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  min-height: 23px;
  color: var(--bj-ink-3);
  font-size: 12px;
  font-weight: 700;
  border-radius: 5px;
  cursor: pointer;
  transition: transform 0.12s ease, box-shadow 0.12s ease;
}

.cell:hover {
  box-shadow: 0 0 0 1px currentColor inset;
  transform: translateY(-1px);
}

.s-PASSED {
  color: var(--bj-success);
  background: var(--bj-success-soft);
}

.s-MISMATCH {
  color: var(--bj-danger);
  background: var(--bj-danger-soft);
}

.s-NEED_VERIFY {
  color: var(--bj-warning);
  background: var(--bj-warning-soft);
}

.s-INSUFFICIENT {
  color: var(--bj-muted);
  background: var(--bj-muted-soft);
}

.s-NA {
  color: transparent;
  background: transparent;
}

.matrix-foot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 8px;
  color: var(--bj-ink-3);
  font-size: 10px;
}

@media (max-width: 1180px) {
  .matrix-summary {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .matrix-summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .matrix-legend {
    display: none;
  }
}
</style>
