<template>
  <div v-if="detail" class="page">
    <PageHeader
      :kicker="`SESSION #${summary.id} · ${summary.standardVersion} 版`"
      :title="summary.title"
      :description="`${summary.createdAt} · ${summary.labelCount} 个标签 · ${summary.issueCount} 个问题格`"
    >
      <template #actions>
        <el-button @click="router.push('/matrix')">返回会话列表</el-button>
        <el-button type="primary" :loading="rechecking" @click="recheck">按当前数据重新核对</el-button>
      </template>
    </PageHeader>

    <div class="report-stats session-stats">
      <div class="report-stat">
        <div class="report-stat__num">{{ summary.labelCount }}</div>
        <div class="report-stat__label">标签</div>
      </div>
      <div class="report-stat">
        <div class="report-stat__num">{{ summary.issueCount }}</div>
        <div class="report-stat__label">问题格</div>
      </div>
      <div class="report-stat report-stat--pass">
        <div class="report-stat__num">{{ summary.passed }}</div>
        <div class="report-stat__label">通过格</div>
      </div>
      <div class="report-stat report-stat--fail">
        <div class="report-stat__num">{{ summary.mismatch }}</div>
        <div class="report-stat__label">不一致</div>
      </div>
      <div class="report-stat report-stat--warn">
        <div class="report-stat__num">{{ summary.needVerify }}</div>
        <div class="report-stat__label">需核实</div>
      </div>
      <div class="report-stat report-stat--muted">
        <div class="report-stat__num">{{ summary.insufficient }}</div>
        <div class="report-stat__label">信息不足</div>
      </div>
      <div class="report-stat">
        <div class="report-stat__num">{{ summary.internalIssues }}</div>
        <div class="report-stat__label">内部不一致</div>
      </div>
      <div class="report-stat">
        <div class="report-stat__num">{{ summary.packagingPending }}</div>
        <div class="report-stat__label">包材待换</div>
      </div>
    </div>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span>会话明细</span>
          <div class="card-head__tools">
            <el-switch v-model="onlyIssues" active-text="只看有问题" />
            <span class="card-head__meta">{{ rows.length }} 行</span>
          </div>
        </div>
      </template>

      <el-table :data="rows" size="small" row-key="labelId" class="session-table">
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="expand-body">
              <div class="expand-title">逐条规则结论</div>
              <div class="rule-chip-grid">
                <div v-for="item in ruleResults(row)" :key="item.code" class="rule-chip">
                  <span class="rule-chip__code">{{ item.code }}</span>
                  <span class="rule-chip__name">{{ item.name }}</span>
                  <StatusBadge :status="item.status" />
                </div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="标签" width="160">
          <template #default="{ row }">
            <div class="mono">{{ row.labelNo }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="productName" label="产品" min-width="150" show-overflow-tooltip />
        <el-table-column prop="skuCode" label="SKU" width="150" show-overflow-tooltip />
        <el-table-column label="包材" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="row.packagingStatus === '包材待换' ? 'warning' : 'info'" effect="plain">
              {{ row.packagingStatus || '未绑定' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="问题" width="72" align="right">
          <template #default="{ row }">{{ issuesOf(row) }}</template>
        </el-table-column>
        <el-table-column prop="passed" label="通过" width="72" align="right" />
        <el-table-column prop="mismatch" label="不一致" width="78" align="right" />
        <el-table-column prop="needVerify" label="需核实" width="78" align="right" />
        <el-table-column prop="insufficient" label="信息不足" width="86" align="right" />
        <el-table-column prop="internalIssues" label="内部不一致" width="96" align="right" />
        <el-table-column label="操作" width="104" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" link @click="openReport(row)">查看报告</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <p class="table-note">
      会话是快照：规则或标签之后怎么改，这一页都不变。要按最新数据重算，点右上角“按当前数据重新核对”，会生成一条新会话。
    </p>
  </div>

  <div v-else class="page" v-loading="loading" element-loading-text="正在加载会话…" style="min-height: 320px" />
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import StatusBadge from '../components/StatusBadge.vue'
import { api } from '../api'

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const rechecking = ref(false)
const onlyIssues = ref(false)
const detail = ref<any>(null)

const summary = computed(() => detail.value?.summary || {})
const payload = computed(() => detail.value?.payload || {})
const rows = computed(() => {
  const all = payload.value.rows || []
  return onlyIssues.value ? all.filter((row: any) => issuesOf(row) > 0) : all
})

async function load() {
  loading.value = true
  try {
    detail.value = await api.sessionDetail(Number(route.params.id))
  } finally {
    loading.value = false
  }
}

function issuesOf(row: any) {
  return (row.mismatch || 0) + (row.needVerify || 0) + (row.insufficient || 0)
}

function ruleResults(row: any) {
  const codes: string[] = payload.value.ruleCodes || []
  const names: string[] = payload.value.ruleNames || []
  const statuses: string[] = row.statuses || []
  const items = codes.map((code, index) => ({
    code,
    name: names[index] || code,
    status: statuses[index] || ''
  })).filter((item) => item.status)

  const order: Record<string, number> = { MISMATCH: 0, NEED_VERIFY: 1, INSUFFICIENT: 2, PASSED: 3 }
  return items.sort((a, b) => (order[a.status] ?? 9) - (order[b.status] ?? 9))
}

function openReport(row: any) {
  router.push(`/report/${row.labelId}`)
}

async function recheck() {
  rechecking.value = true
  try {
    const session: any = await api.createSession(summary.value.standardVersion)
    ElMessage.success(`已生成新会话 #${session.id}`)
    router.push(`/matrix/${session.id}`)
  } finally {
    rechecking.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.session-stats {
  grid-template-columns: repeat(8, minmax(0, 1fr));
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}

.card-head__tools {
  display: flex;
  align-items: center;
  gap: 14px;
}

.card-head__meta {
  font-size: 12px;
  color: var(--ink-500);
  font-weight: 400;
}

.mono {
  font-family: 'JetBrains Mono', monospace;
  font-size: 12px;
}

.session-table :deep(.el-table__row) {
  cursor: default;
}

.expand-body {
  padding: 6px 14px 10px;
  background: #fafcfb;
}

.expand-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-600);
  margin-bottom: 6px;
}

.rule-chip__name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--ink-600);
}

.table-note {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--ink-500);
}

@media (max-width: 1400px) {
  .session-stats {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}
</style>
