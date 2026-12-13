<template>
  <div class="page">
    <PageHeader
      :kicker="`RULE ${rule?.ruleCode || code}`"
      :title="rule?.ruleName || '规则详情'"
      :description="rule ? `${rule.standardCode} · ${rule.standardVersion} 版 · 条款 ${rule.clauseNo || '未填写'}` : '正在加载规则…'"
    >
      <template #actions>
        <el-button @click="router.push('/lab')">返回规则库</el-button>
        <el-button v-if="rule" type="primary" plain @click="openEdit">编辑规则</el-button>
        <el-button v-if="rule" :type="rule.enabled === 1 ? 'warning' : 'success'" plain @click="toggle">
          {{ rule.enabled === 1 ? '停用该规则' : '启用该规则' }}
        </el-button>
      </template>
    </PageHeader>

    <div v-if="!rule && loaded" class="empty-block">
      这个版本下没有找到规则 {{ code }}。可能它只绑定在另一个标准版本上，回规则库切换版本再看。
    </div>

    <div v-else-if="rule" class="module-grid">
      <ModuleCard title="规则信息" hint="编号、标准、条款与处置级别" :interactive="false">
        <dl class="drawer-kv">
          <dt>规则编号</dt>
          <dd class="mono">{{ rule.ruleCode }}</dd>
          <dt>标准</dt>
          <dd>{{ rule.standardCode }} · {{ rule.standardVersion }} 版</dd>
          <dt>条款号</dt>
          <dd>{{ rule.clauseNo || '未填写' }}</dd>
          <dt>处置级别</dt>
          <dd>{{ actionLabel(rule.actionLevel) }}</dd>
          <dt>适用品类</dt>
          <dd>{{ rule.categoryScope || '全部' }}</dd>
        </dl>
        <template #footer>
          <span>{{ rule.bindings?.length ? `绑定 ${rule.bindings.join(' / ')}` : '未绑定标准版本' }}</span>
          <span class="tag-row">
            <el-tag size="small" :type="rule.enabled === 1 ? 'success' : 'info'" effect="plain">
              {{ rule.enabled === 1 ? '启用' : '停用' }}
            </el-tag>
            <el-button size="small" text type="primary" @click.stop="openEdit">编辑</el-button>
          </span>
        </template>
      </ModuleCard>

      <ModuleCard title="条款要点" hint="要点摘录，不是标准原文" @open="clauseOpen = true">
        <p class="clause-preview">{{ clauseText || '条款库未收录该条款。' }}</p>
        <template #footer>
          <span>{{ clauseText ? '点击看完整摘录' : '未收录' }}</span>
          <span class="tag-row">
            <el-button size="small" text type="primary" title="条款正文来自条款库，改条款号不会改动其他规则引用的原文" @click.stop="openEdit">改条款号</el-button>
            <span>查看 →</span>
          </span>
        </template>
      </ModuleCard>

      <ModuleCard title="期望值说明" hint="这条规则到底在要求什么" :interactive="false">
        <p class="clause-preview">{{ rule.expectedDesc || rule.humanText || '未填写期望值说明，点右下角“编辑”补上。' }}</p>
        <template #footer>
          <span class="mini">{{ rule.humanText }}</span>
          <el-button size="small" text type="primary" @click.stop="openEdit">编辑</el-button>
        </template>
      </ModuleCard>

      <ModuleCard title="条件树" hint="AST 只读，判定完全按它执行" @open="treeOpen = true">
        <pre class="json-preview">{{ conditionPreview }}</pre>
        <template #footer>
          <span>{{ nodeCount }} 个节点</span>
          <span class="tag-row">
            <el-button size="small" text type="primary" @click.stop="openEdit">编辑</el-button>
            <span>展开 →</span>
          </span>
        </template>
      </ModuleCard>

      <ModuleCard title="真实标签试算" hint="选一张标签，看这条规则怎么判" :interactive="false">
        <el-select v-model="labelId" filterable placeholder="选一个标签" size="small" style="width: 100%">
          <el-option v-for="l in labels" :key="l.id" :label="`${l.labelNo} · ${l.productName}`" :value="l.id" />
        </el-select>
        <div class="tag-row" style="margin-top: 8px">
          <el-button size="small" type="primary" :disabled="!labelId" :loading="explaining" @click="runExplain">
            执行
          </el-button>
          <span v-if="explain" class="mini">耗时 {{ elapsed }} ms</span>
        </div>
        <div v-if="explain" class="tag-row" style="margin-top: 8px">
          <StatusBadge :status="explain.status" />
          <span class="mini">{{ explain.message }}</span>
        </div>
        <template #footer>
          <span>{{ explain ? `实际 ${explain.actual || '—'} / 期望 ${explain.expected || '—'}` : '未执行' }}</span>
          <el-button v-if="explain" size="small" text type="primary" @click="traceOpen = true">看轨迹</el-button>
        </template>
      </ModuleCard>

      <ModuleCard title="版本历史" hint="同一规则的历次写法" @open="versionsOpen = true">
        <div v-for="v in versions.slice(0, 4)" :key="v.id" class="mini-issue">
          <span class="mini-issue__code">v{{ v.version }}</span>
          <span class="mini-issue__name">{{ v.standardCode }} · 条款 {{ v.clauseNo || '未填写' }}</span>
          <el-tag size="small" :type="v.enabled === 1 ? 'success' : 'info'" effect="plain">
            {{ v.enabled === 1 ? '启用' : '停用' }}
          </el-tag>
        </div>
        <div v-if="!versions.length" class="module-card__empty">没有历史版本。</div>
        <template #footer>
          <span>{{ versions.length }} 个版本</span>
          <span>查看 →</span>
        </template>
      </ModuleCard>
    </div>

    <DetailDrawer v-model="clauseOpen" title="条款要点" :subtitle="`${rule?.standardCode} · ${rule?.standardVersion} 版 · ${rule?.clauseNo || '未填写'}`" size="640px">
      <p class="drawer-quote">{{ clauseText || '条款库未收录该条款。' }}</p>
      <p class="drawer-note">要点为摘录，判定与引用以标准正式文本为准。</p>
    </DetailDrawer>

    <DetailDrawer v-model="treeOpen" title="条件树（只读）" subtitle="规则引擎按这棵 AST 逐节点求值" size="820px">
      <pre class="trace-json">{{ conditionJson }}</pre>
    </DetailDrawer>

    <DetailDrawer v-model="traceOpen" title="判定轨迹" :subtitle="explain ? `结论：${explain.status}` : ''" size="820px">
      <template v-if="explain">
        <dl class="drawer-kv" style="margin-bottom: 14px">
          <dt>实际值</dt>
          <dd>{{ explain.actual || '—' }}</dd>
          <dt>期望值</dt>
          <dd>{{ explain.expected || '—' }}</dd>
          <dt>说明</dt>
          <dd>{{ explain.message }}</dd>
        </dl>
        <pre class="trace-json">{{ prettyTrace(explain.trace) }}</pre>
      </template>
    </DetailDrawer>

    <DetailDrawer v-model="versionsOpen" title="版本历史" :subtitle="rule?.ruleCode" size="720px">
      <el-table :data="versions" size="small" border>
        <el-table-column prop="version" label="版本" width="80" />
        <el-table-column prop="standardCode" label="标准" width="140" />
        <el-table-column prop="clauseNo" label="条款" width="90" />
        <el-table-column prop="expectedDesc" label="期望" min-width="220" show-overflow-tooltip />
        <el-table-column label="状态" width="86">
          <template #default="{ row }">
            <el-tag size="small" :type="row.enabled === 1 ? 'success' : 'info'" effect="plain">
              {{ row.enabled === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
    </DetailDrawer>

    <RuleEditDrawer
      v-model="editOpen"
      :rule="rule"
      :default-version="version"
      @saved="onSaved"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import ModuleCard from '../components/ModuleCard.vue'
import DetailDrawer from '../components/DetailDrawer.vue'
import RuleEditDrawer from '../components/RuleEditDrawer.vue'
import StatusBadge from '../components/StatusBadge.vue'
import { api } from '../api'

const route = useRoute()
const router = useRouter()
const code = computed(() => String(route.params.code))
const version = computed(() => String(route.query.version || '2025'))

const rule = ref<any>(null)
const clauses = ref<any[]>([])
const labels = ref<any[]>([])
const versions = ref<any[]>([])
const loaded = ref(false)

const labelId = ref<number | null>(null)
const explain = ref<any>(null)
const elapsed = ref(0)
const explaining = ref(false)

const clauseOpen = ref(false)
const treeOpen = ref(false)
const traceOpen = ref(false)
const versionsOpen = ref(false)
const editOpen = ref(false)

const clauseText = computed(() => {
  if (!rule.value) return ''
  const hit = clauses.value.find((c) =>
    c.standardCode === rule.value.standardCode &&
    String(c.standardVersion) === String(rule.value.standardVersion) &&
    String(c.clauseNo) === String(rule.value.clauseNo))
  return hit?.clauseText || ''
})

const conditionJson = computed(() => {
  try {
    return JSON.stringify(rule.value?.condition ?? {}, null, 2)
  } catch {
    return '{}'
  }
})

const conditionPreview = computed(() => conditionJson.value.split('\n').slice(0, 8).join('\n'))

const nodeCount = computed(() => {
  let count = 0
  const walk = (node: any) => {
    if (!node) return
    count++
    const children = node.children || []
    if (Array.isArray(children)) children.forEach(walk)
  }
  walk(rule.value?.condition)
  return count
})

async function load() {
  loaded.value = false
  const list: any[] = await api.rules(version.value)
  // 同一 ruleCode 可能有多条版本记录：优先启用，其次版本号最大
  const same = list.filter((r) => r.ruleCode === code.value)
  same.sort((a, b) => (b.enabled === 1 ? 1 : 0) - (a.enabled === 1 ? 1 : 0) || Number(b.version) - Number(a.version))
  rule.value = same[0] || null
  loaded.value = true
  if (!rule.value) return

  clauses.value = await api.clauses(version.value)
  labels.value = await api.listLabels()
  versions.value = await api.ruleVersions(code.value)
}

async function toggle() {
  if (!rule.value) return
  const next = rule.value.enabled !== 1
  try {
    await ElMessageBox.confirm(
      next ? '启用后，后续核对会重新计入这条规则。' : '停用后，后续核对不再计入这条规则；历史报告不变。',
      next ? '启用规则' : '停用规则',
      { confirmButtonText: '确认', cancelButtonText: '取消', type: 'warning' }
    )
  } catch {
    return
  }
  await api.toggleRule(rule.value.id, next)
  ElMessage.success(next ? '已启用' : '已停用')
  await load()
}

async function runExplain() {
  if (!labelId.value) return
  explaining.value = true
  const start = performance.now()
  try {
    explain.value = await api.explain(code.value, labelId.value, version.value)
    elapsed.value = Math.round(performance.now() - start)
  } finally {
    explaining.value = false
  }
}

function actionLabel(level?: string) {
  if (level === 'MUST_FIX') return '必须整改'
  if (level === 'SHOULD_FIX') return '建议整改'
  if (level === 'SUGGEST') return '可优化'
  return '—'
}

function openEdit() {
  editOpen.value = true
}

async function onSaved(saved: any) {
  if (!saved) return
  await load()
  if (saved.standardVersion && saved.standardVersion !== version.value) {
    router.replace({ path: `/lab/${saved.ruleCode}`, query: { version: saved.standardVersion } })
  }
}

function prettyTrace(trace: any) {
  try {
    return JSON.stringify(trace, null, 2)
  } catch {
    return String(trace)
  }
}

watch(() => route.fullPath, load)
onMounted(load)
</script>

<style scoped>
.clause-preview {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.8;
  color: var(--ink-700);
  display: -webkit-box;
  -webkit-line-clamp: 4;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.json-preview {
  margin: 0;
  font-family: 'JetBrains Mono', monospace;
  font-size: 11px;
  line-height: 1.6;
  color: #17544f;
  background: #f2f8f6;
  border-radius: 8px;
  padding: 8px 10px;
  overflow: hidden;
}

.mini {
  font-size: 12px;
  color: var(--ink-500);
}

.mono {
  font-family: 'JetBrains Mono', monospace;
  font-size: 12px;
}

.empty-block {
  padding: 60px 20px;
  text-align: center;
  color: var(--ink-500);
  font-size: 13px;
  line-height: 1.8;
}

.trace-json {
  margin: 0;
  max-height: 60vh;
  overflow: auto;
  padding: 12px 14px;
  border-radius: 8px;
  background: #0f1a1f;
  color: #cfe8e2;
  font-family: 'JetBrains Mono', monospace;
  font-size: 11.5px;
  line-height: 1.65;
}
</style>
