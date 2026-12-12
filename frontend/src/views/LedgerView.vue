<template>
  <div class="page">
    <PageHeader
      kicker="LEDGER"
      title="换版台账"
      description="把 SKU、包材版本、库存和保质期放在同一张台账里，按实施日倒推禁售日，判断旧包材还能不能用。"
    >
      <template #actions>
        <el-tag effect="plain">实施日 {{ implementDate }}</el-tag>
        <el-button size="small" @click="load">刷新台账</el-button>
      </template>
    </PageHeader>

    <div class="bj-stat-grid bj-stat-grid--four">
      <div class="bj-stat">
        <div class="bj-stat__num">{{ pkgSummary.total }}</div>
        <div class="bj-stat__label">台账 SKU</div>
      </div>
      <div class="bj-stat bj-stat--pass">
        <div class="bj-stat__num">{{ pkgSummary.aligned }}</div>
        <div class="bj-stat__label">包材已对齐</div>
      </div>
      <div class="bj-stat bj-stat--fail">
        <div class="bj-stat__num">{{ pkgSummary.pending }}</div>
        <div class="bj-stat__label">包材待换</div>
      </div>
      <div class="bj-stat bj-stat--muted">
        <div class="bj-stat__num">{{ pkgSummary.unbound }}</div>
        <div class="bj-stat__label">未绑定 / 未登记</div>
      </div>
    </div>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <div class="ledger-title">
            <span class="bj-card-title">SKU 包材台账</span>
            <el-tag size="small" effect="plain">{{ rows.length }} 条</el-tag>
          </div>
          <span class="bj-muted">包材状态与换版判定并列显示，避免“标签改了但包材没换”</span>
        </div>
      </template>

      <el-table :data="rows" size="small" empty-text="暂无台账数据">
        <el-table-column prop="skuCode" label="SKU" width="140" />
        <el-table-column prop="productName" label="产品" min-width="140" />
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
          <div class="ledger-title">
            <span class="bj-card-title">禁售日 / 到期日试算</span>
            <el-tag size="small" type="info" effect="plain">内存试算</el-tag>
          </div>
          <span class="bj-muted">按实施日 {{ implementDate }} 与保质期倒推</span>
        </div>
      </template>

      <div class="calc-layout">
        <el-form label-position="top" size="small" class="calc-form">
          <el-form-item label="生产日期">
            <el-date-picker
              v-model="calc.productionDate"
              type="date"
              value-format="YYYY-MM-DD"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="保质期（天）">
            <el-input-number
              v-model="calc.shelfLifeDays"
              :min="0"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="含禁用语">
            <el-switch v-model="calc.forbiddenWording" />
          </el-form-item>
          <el-form-item class="calc-submit">
            <el-button type="primary" :disabled="!calc.productionDate" @click="runCalc">试算</el-button>
          </el-form-item>
        </el-form>

        <div v-if="result" class="calc-result">
          <div class="calc-conclusion">{{ result.conclusion }}</div>
          <p class="calc-reason">{{ result.reason }}</p>
          <div class="calc-dates">
            <div>
              <span>禁售日</span>
              <strong>{{ result.stopSaleDate || '—' }}</strong>
            </div>
            <div>
              <span>到期日</span>
              <strong>{{ result.expiryDate || '—' }}</strong>
            </div>
          </div>
        </div>
        <div v-else class="calc-empty">
          例子：2027-01-20 生产、保质期 180 天，禁售日之前到期，可以自然消化库存。
        </div>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import PageHeader from '../components/PageHeader.vue'
import { api } from '../api'

const rows = ref<any[]>([])
const implementDate = ref('2027-03-16')
const calc = reactive({ productionDate: '', shelfLifeDays: 180, forbiddenWording: false })
const result = ref<any>(null)

const pkgSummary = computed(() => {
  const total = rows.value.length
  const aligned = rows.value.filter((r: any) => r.packagingStatus === '包材已对齐').length
  const pending = rows.value.filter((r: any) => r.packagingStatus === '包材待换').length
  const unbound = rows.value.filter(
    (r: any) => r.packagingStatus === '未绑定 SKU' || r.packagingStatus === '未登记包材'
  ).length
  return { total, aligned, pending, unbound }
})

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
.ledger-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.label-no {
  margin-bottom: 4px;
  color: var(--bj-ink-2);
  font-size: 11px;
}

.calc-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.05fr);
  gap: 18px;
  align-items: stretch;
}

.calc-form {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 12px;
  align-content: start;
}

.calc-form :deep(.el-form-item) {
  margin-bottom: 12px;
}

.calc-submit {
  display: flex;
  align-items: flex-end;
  grid-column: 1 / -1;
}

.calc-result {
  padding: 16px 18px;
  background: linear-gradient(135deg, #f7fafb, #eef7f5);
  border: 1px solid #d5e9e4;
  border-left: 3px solid var(--bj-primary);
  border-radius: 9px;
}

.calc-conclusion {
  color: var(--bj-ink);
  font-size: 15px;
  font-weight: 650;
  line-height: 1.5;
}

.calc-reason {
  margin: 7px 0 12px;
  color: var(--bj-ink-2);
  font-size: 11px;
  line-height: 1.7;
}

.calc-dates {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.calc-dates > div {
  padding: 8px 10px;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid var(--bj-line);
  border-radius: 7px;
}

.calc-dates span {
  display: block;
  margin-bottom: 3px;
  color: var(--bj-ink-3);
  font-size: 10px;
}

.calc-dates strong {
  color: var(--bj-ink);
  font-family: ui-monospace, Consolas, monospace;
  font-size: 13px;
  font-weight: 600;
}

.calc-empty {
  display: flex;
  align-items: center;
  padding: 16px 18px;
  color: var(--bj-ink-3);
  font-size: 11px;
  line-height: 1.7;
  background: var(--bj-surface-muted);
  border: 1px dashed var(--bj-line-strong);
  border-radius: 9px;
}

@media (max-width: 900px) {
  .calc-layout {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 560px) {
  .calc-form {
    grid-template-columns: 1fr;
  }

  .calc-submit {
    grid-column: auto;
  }
}
</style>
