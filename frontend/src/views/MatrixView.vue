<template>
  <div class="page">
    <div v-if="matrix" class="summary">
      <div class="summary-item">
        <div class="num">{{ matrix.summary.labels }}</div>
        <div class="label">标签</div>
      </div>
      <div class="summary-item">
        <div class="num">{{ matrix.ruleCodes.length }}</div>
        <div class="label">规则</div>
      </div>
      <div class="summary-item danger">
        <div class="num">{{ matrix.summary.issues }}</div>
        <div class="label">问题格</div>
      </div>
      <div class="summary-item">
        <div class="num">{{ matrix.summary.passed }}</div>
        <div class="label">通过格</div>
      </div>
      <div class="summary-item warn">
        <div class="num">{{ matrix.summary.needVerify }}</div>
        <div class="label">需核实</div>
      </div>
      <div class="summary-item">
        <div class="num">{{ matrix.summary.internalIssues }}</div>
        <div class="label">内部不一致</div>
      </div>
      <div class="summary-item warn">
        <div class="num">{{ matrix.summary.packagingPending }}</div>
        <div class="label">包材待换</div>
      </div>
    </div>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span>批量矩阵 · {{ version }} 版</span>
          <div>
            <el-radio-group v-model="version" size="small" @change="load">
              <el-radio-button value="2011">2011</el-radio-button>
              <el-radio-button value="2025">2025</el-radio-button>
            </el-radio-group>
            <el-button size="small" :loading="checking" @click="batchCheck">全部重跑并存档</el-button>
            <el-button size="small" plain @click="exportXlsx">导出 Excel</el-button>
          </div>
        </div>
      </template>

      <div class="hint" style="margin-bottom: 8px">
        格子颜色：绿=通过，红=不一致，黄=需核实，灰=信息不足，空白=该规则不适用于此品类。
        鼠标悬停看规则编号，点格子进对应标签的报告。
      </div>

      <el-table v-if="matrix" :data="matrix.rows" size="small" border max-height="560"
                :cell-class-name="cellClass">
        <el-table-column prop="labelNo" label="标签" width="92" fixed />
        <el-table-column prop="productName" label="产品" width="150" fixed />
        <el-table-column prop="skuCode" label="SKU" width="120" />
        <el-table-column label="包材" width="100">
          <template #default="{ row }">{{ row.packagingStatus }}</template>
        </el-table-column>
        <el-table-column v-for="(code, i) in matrix.ruleCodes" :key="code" :label="code" width="78"
                         align="center">
          <template #header>
            <el-tooltip :content="matrix.ruleNames[i]" placement="top">
              <span class="code-head">{{ code }}</span>
            </el-tooltip>
          </template>
          <template #default="{ row }">
            <span class="cell" :class="'s-' + (row.statuses[i] || 'NA')"
                  @click="go(row.labelId, matrix.ruleCodes[i])">{{ mark(row.statuses[i]) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="internalIssues" label="内部不一致" width="94" align="center" />
      </el-table>
      <div class="hint" style="margin-top: 6px" v-if="matrix">生成时间 {{ matrix.generatedAt }}</div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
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
.page { display: flex; flex-direction: column; gap: 14px; }
.summary { display: grid; grid-template-columns: repeat(7, 1fr); gap: 10px; }
.summary-item { background: #f6f7f9; border: 1px solid #ebeef5; border-radius: 10px; padding: 10px; text-align: center; }
.summary-item .num { font-size: 20px; font-weight: 700; }
.summary-item .label { font-size: 12px; color: #606266; }
.summary-item.danger .num { color: #c45656; }
.summary-item.warn .num { color: #b88230; }
.card-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; }
.code-head { font-family: ui-monospace, Consolas, monospace; font-size: 11px; }
.cell { display: inline-block; width: 100%; padding: 2px 0; border-radius: 4px; font-weight: 600; cursor: pointer; }
.s-PASSED { background: #f0f9eb; color: #529b2e; }
.s-MISMATCH { background: #fef0f0; color: #c45656; }
.s-NEED_VERIFY { background: #fdf6ec; color: #b88230; }
.s-INSUFFICIENT { background: #f4f4f5; color: #73767a; }
.s-NA { color: transparent; }
.hint { color: #909399; font-size: 12px; }
</style>
