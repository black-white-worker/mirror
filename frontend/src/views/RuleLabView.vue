<template>
  <div class="page">
    <PageHeader
      title="规则实验室"
      description="规则库是这套系统的判定依据。点一行进详情看条款、条件树与真实标签执行轨迹；沙箱用来验证草稿会影响哪些结论。"
    >
      <template #actions>
        <el-select v-model="version" size="default" style="width: 130px">
          <el-option label="2025 版" value="2025" />
          <el-option label="2011 版" value="2011" />
          <el-option label="全部版本" value="" />
        </el-select>
        <el-input v-model="keyword" placeholder="搜规则编号或名称" clearable style="width: 220px" />
        <el-button plain @click="sandboxOpen = true">规则沙箱</el-button>
        <el-button type="primary" @click="openCreate">新增规则</el-button>
      </template>
    </PageHeader>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span>规则库</span>
          <span class="card-head__meta">{{ filtered.length }} 条 · 当前 {{ version || '全部' }}</span>
        </div>
      </template>

      <el-table :data="filtered" size="default" @row-click="openRule" class="rule-table">
        <el-table-column prop="ruleCode" label="规则编号" width="150">
          <template #default="{ row }">
            <span class="mono">{{ row.ruleCode }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="ruleName" label="规则名称" min-width="240" show-overflow-tooltip />
        <el-table-column prop="clauseNo" label="条款" width="90" />
        <el-table-column label="绑定版本" width="110">
          <template #default="{ row }">
            <div class="tag-row">
              <el-tag v-for="b in row.bindings || []" :key="b" size="small" effect="plain">{{ b }}</el-tag>
              <span v-if="!row.bindings?.length" class="muted">未绑定</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="当前版本" width="92">
          <template #default="{ row }">
            <span class="mono">v{{ row.version }}</span>
          </template>
        </el-table-column>
        <el-table-column label="处置" width="96">
          <template #default="{ row }">{{ actionLabel(row.actionLevel) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="86">
          <template #default="{ row }">
            <el-tag size="small" :type="row.enabled === 1 ? 'success' : 'info'" effect="plain">
              {{ row.enabled === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="" width="120" align="right">
          <template #default="{ row }">
            <el-button size="small" text type="primary" @click.stop="openEdit(row)">编辑</el-button>
            <el-icon class="row-arrow"><ArrowRight /></el-icon>
          </template>
        </el-table-column>
      </el-table>

      <p class="table-note">同一 ruleCode 可能有多个版本记录：2011 与 2025 是同一规则的两种写法，不是两条新规则。</p>
    </el-card>

    <DetailDrawer v-model="sandboxOpen" title="规则沙箱" subtitle="草稿只影响试算；发布后才生成新版本" size="900px">
      <div class="drawer-section">
        <h4 class="drawer-section__title">草稿 JSON</h4>
        <el-input v-model="draft" type="textarea" :rows="12" class="json-input" spellcheck="false" />
        <div class="tag-row" style="margin-top: 10px">
          <el-button type="primary" :loading="running" @click="runSandbox">在全量标签上试算</el-button>
          <el-button :disabled="!sandboxResult" type="success" plain :loading="publishing" @click="publish">发布为草稿版本</el-button>
          <el-button :disabled="!published" plain @click="rollback">回滚这次发布</el-button>
        </div>
        <p class="drawer-note">发布会在规则库新增一个版本并停用旧绑定；回滚按“本次发布返回的版本号”精确回退，不再写死 999。</p>
      </div>

      <template v-if="sandboxResult">
        <div class="drawer-section">
          <h4 class="drawer-section__title">试算结果</h4>
          <div class="report-stats" style="grid-template-columns: repeat(4, minmax(0, 1fr))">
            <div class="report-stat">
              <div class="report-stat__num">{{ sandboxResult.affectedLabels }}</div>
              <div class="report-stat__label">影响标签</div>
            </div>
            <div class="report-stat report-stat--pass">
              <div class="report-stat__num">{{ sandboxResult.added }}</div>
              <div class="report-stat__label">新增问题</div>
            </div>
            <div class="report-stat report-stat--muted">
              <div class="report-stat__num">{{ sandboxResult.disappeared }}</div>
              <div class="report-stat__label">消失问题</div>
            </div>
            <div class="report-stat report-stat--warn">
              <div class="report-stat__num">{{ sandboxResult.changed }}</div>
              <div class="report-stat__label">结论翻转</div>
            </div>
          </div>
        </div>

        <el-table :data="sandboxResult.items" size="small" border max-height="340">
          <el-table-column prop="labelNo" label="标签" width="150" />
          <el-table-column prop="changeType" label="变化" width="96" />
          <el-table-column label="前后" width="190">
            <template #default="{ row }">
              {{ statusLabel(row.beforeStatus) }} → {{ statusLabel(row.afterStatus) }}
            </template>
          </el-table-column>
          <el-table-column prop="message" label="说明" min-width="220" show-overflow-tooltip />
        </el-table>
      </template>

      <template #footer>
        <el-button @click="sandboxOpen = false">关闭</el-button>
      </template>
    </DetailDrawer>

    <RuleEditDrawer
      v-model="editOpen"
      :rule="editing"
      :default-version="version || '2025'"
      @saved="onRuleSaved"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowRight } from '@element-plus/icons-vue'
import PageHeader from '../components/PageHeader.vue'
import DetailDrawer from '../components/DetailDrawer.vue'
import RuleEditDrawer from '../components/RuleEditDrawer.vue'
import { api } from '../api'

const router = useRouter()
const rules = ref<any[]>([])
const version = ref('2025')
const keyword = ref('')

const sandboxOpen = ref(false)
const editOpen = ref(false)
const editing = ref<any | null>(null)
const running = ref(false)
const publishing = ref(false)
const sandboxResult = ref<any>(null)
const published = ref<{ ruleCode: string; version: number } | null>(null)

const draft = ref(JSON.stringify({
  type: 'CONDITION',
  op: 'EXISTS',
  field: 'standard_no',
  note: '执行标准号必须标示'
}, null, 2))

const filtered = computed(() => {
  // 同一 ruleCode 可能有多条版本记录（沙箱发布过就会这样）。列表只显示生效版本：
  // 先取启用，再取版本号最大，避免规则库看起来“同一条规则出现三次”。
  const latest = new Map<string, any>()
  for (const row of rules.value) {
    const prev = latest.get(row.ruleCode)
    const better = !prev
      || (row.enabled === 1 && prev.enabled !== 1)
      || (row.enabled === prev.enabled && Number(row.version) > Number(prev.version))
    if (better) latest.set(row.ruleCode, row)
  }
  let list = Array.from(latest.values())
  const key = keyword.value.trim().toLowerCase()
  if (key) {
    list = list.filter((r) =>
      String(r.ruleCode).toLowerCase().includes(key) || String(r.ruleName).toLowerCase().includes(key))
  }
  return list.sort((a, b) => String(a.ruleCode).localeCompare(String(b.ruleCode)))
})

async function load() {
  rules.value = await api.rules(version.value || undefined)
}

function openRule(row: any) {
  router.push({ path: `/lab/${row.ruleCode}`, query: { version: row.standardVersion || version.value || '2025' } })
}

function openCreate() {
  editing.value = null
  editOpen.value = true
}

function openEdit(row: any) {
  editing.value = row
  editOpen.value = true
}

async function onRuleSaved(saved: any) {
  await load()
  if (saved?.ruleCode) {
    router.push({ path: `/lab/${saved.ruleCode}`, query: { version: saved.standardVersion || version.value || '2025' } })
  }
}

async function runSandbox() {
  running.value = true
  try {
    sandboxResult.value = await api.sandboxRun(draft.value, version.value || '2025')
    published.value = null
    ElMessage.success(`试算完成，RUN #${sandboxResult.value.runId}`)
  } catch (e: any) {
    // 坏 JSON 的提示由拦截器给出，这里只兜底
  } finally {
    running.value = false
  }
}

async function publish() {
  if (!sandboxResult.value) return
  try {
    await ElMessageBox.confirm('发布会新增一个规则版本并停用旧版本绑定，历史报告不受影响。确认发布？', '发布草稿', {
      confirmButtonText: '发布',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  publishing.value = true
  try {
    const rule: any = await api.sandboxPublish(sandboxResult.value.runId)
    published.value = { ruleCode: rule.ruleCode, version: rule.version }
    ElMessage.success(`已发布 ${rule.ruleCode} v${rule.version}`)
    await load()
  } finally {
    publishing.value = false
  }
}

async function rollback() {
  if (!published.value) return
  try {
    await ElMessageBox.confirm(
      `将把 ${published.value.ruleCode} v${published.value.version} 置为停用。确认回滚？`, '回滚发布', {
        confirmButtonText: '回滚',
        cancelButtonText: '取消',
        type: 'warning'
      })
  } catch {
    return
  }
  await api.sandboxRollback(published.value.ruleCode, published.value.version)
  ElMessage.success('已回滚，该版本停用')
  published.value = null
  await load()
}

function actionLabel(level?: string) {
  if (level === 'MUST_FIX') return '必须整改'
  if (level === 'SHOULD_FIX') return '建议整改'
  if (level === 'SUGGEST') return '可优化'
  return '—'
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

watch(version, load)
onMounted(load)
</script>

<style scoped>
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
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

.muted {
  color: var(--ink-400);
  font-size: 12px;
}

.rule-table :deep(.el-table__row) {
  cursor: pointer;
}

.row-arrow {
  color: #b6c4c1;
}

.table-note {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--ink-500);
}

.json-input :deep(textarea) {
  font-family: 'JetBrains Mono', monospace;
  font-size: 12px;
  line-height: 1.7;
  background: #0f1a1f;
  color: #cfe8e2;
}
</style>
