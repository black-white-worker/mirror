<template>
  <div class="page">
    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span>SKU 包材台账（{{ rows.length }}）</span>
          <el-button size="small" @click="load">刷新</el-button>
        </div>
      </template>

      <el-table :data="rows" size="small">
        <el-table-column prop="skuCode" label="SKU" width="140" />
        <el-table-column prop="productName" label="产品" />
        <el-table-column prop="packagingVersion" label="包材版本" width="90" />
        <el-table-column prop="stockQty" label="库存" width="72" />
        <el-table-column prop="productionDate" label="生产日期" width="110" />
        <el-table-column prop="shelfLifeDays" label="保质期" width="72" />
        <el-table-column prop="channel" label="渠道" width="90" />
        <el-table-column prop="priority" label="优先级" width="76" />
        <el-table-column prop="planAction" label="计划动作" min-width="220" />
        <el-table-column label="关联标签 / 包材" width="200">
          <template #default="{ row }">
            <div class="label-no">{{ row.labelNo || '未绑定标签' }}</div>
            <el-tag size="small" :type="pkgType(row.packagingStatus)">{{ row.packagingStatus }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="transition" label="换版判定" min-width="180" />
      </el-table>
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span>禁售日 / 到期日试算</span>
          <span class="hint">按实施日 {{ implementDate }} 与保质期倒推，判断包材还能不能用</span>
        </div>
      </template>
      <el-form inline size="small">
        <el-form-item label="生产日期">
          <el-date-picker v-model="calc.productionDate" type="date" value-format="YYYY-MM-DD" style="width: 150px" />
        </el-form-item>
        <el-form-item label="保质期(天)">
          <el-input-number v-model="calc.shelfLifeDays" :min="0" controls-position="right" style="width: 120px" />
        </el-form-item>
        <el-form-item label="含禁用语">
          <el-switch v-model="calc.forbiddenWording" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :disabled="!calc.productionDate" @click="runCalc">试算</el-button>
        </el-form-item>
      </el-form>

      <div v-if="result" class="result">
        <div class="conclusion">{{ result.conclusion }}</div>
        <div class="line">{{ result.reason }}</div>
        <div class="line">禁售日：{{ result.stopSaleDate || '—' }} · 到期日：{{ result.expiryDate || '—' }}</div>
      </div>
      <div v-else class="hint">例子：2027-01-20 生产、保质期 180 天，禁售日之前到期，可以自然消化库存。</div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { api } from '../api'

const rows = ref<any[]>([])
const implementDate = ref('2027-03-16')
const calc = reactive({ productionDate: '', shelfLifeDays: 180, forbiddenWording: false })
const result = ref<any>(null)

function pkgType(status: string) {
  if (status === '包材已对齐') return 'success'
  if (status === '包材待换') return 'danger'
  if (status === '未绑定 SKU' || status === '未登记包材') return 'info'
  return 'warning'
}

async function load() {
  rows.value = await api.ledger() as any[]
}

async function runCalc() {
  result.value = await api.transition(calc.productionDate, calc.shelfLifeDays || 0, calc.forbiddenWording)
}

onMounted(async () => {
  const meta: any = await api.meta()
  implementDate.value = meta.implementDate || implementDate.value
  await load()
})
</script>

<style scoped>
.page { display: flex; flex-direction: column; gap: 14px; }
.card-head { display: flex; justify-content: space-between; align-items: center; }
.label-no { font-size: 12px; color: #303133; margin-bottom: 4px; }
.result { margin-top: 12px; border-top: 1px dashed #ebeef5; padding-top: 10px; }
.conclusion { font-size: 15px; font-weight: 600; margin-bottom: 6px; }
.line { font-size: 12px; color: #606266; line-height: 1.8; }
.hint { color: #909399; font-size: 12px; }
</style>
