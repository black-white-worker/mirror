<template>
  <div class="page">
    <PageHeader
      title="核对会话"
      description="每次核对都会留下一条会话快照：谁、什么时候、用什么版本、核了哪些标签、结论如何。历史会话不会被后续重算覆盖。"
    >
      <template #actions>
        <el-select v-model="version" style="width: 130px">
          <el-option label="2025 版" value="2025" />
          <el-option label="2011 版" value="2011" />
        </el-select>
        <el-button type="primary" :loading="creating" @click="createSession">新建核对会话</el-button>
      </template>
    </PageHeader>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span>历史会话</span>
          <span class="card-head__meta">{{ sessions.length }} 条 · 最多显示最近 100 条</span>
        </div>
      </template>

      <el-table v-if="sessions.length" :data="sessions" size="default" @row-click="openSession" class="session-table">
        <el-table-column label="时间" width="170">
          <template #default="{ row }">
            <span class="mono">{{ row.createdAt }}</span>
          </template>
        </el-table-column>
        <el-table-column label="会话" min-width="240">
          <template #default="{ row }">
            <div class="session-title">{{ row.title }}</div>
            <div class="session-sub">{{ row.triggerType === 'SINGLE' ? '单标签核对' : '全量核对' }} · 会话 #{{ row.id }}</div>
          </template>
        </el-table-column>
        <el-table-column label="版本" width="90">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.standardVersion }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="labelCount" label="标签" width="70" align="right" />
        <el-table-column prop="issueCount" label="问题" width="70" align="right" />
        <el-table-column prop="passed" label="通过" width="70" align="right" />
        <el-table-column prop="needVerify" label="需核实" width="82" align="right" />
        <el-table-column prop="internalIssues" label="内部不一致" width="96" align="right" />
        <el-table-column prop="packagingPending" label="包材待换" width="92" align="right" />
        <el-table-column label="" width="64" align="right">
          <template #default>
            <el-icon class="row-arrow"><ArrowRight /></el-icon>
          </template>
        </el-table-column>
      </el-table>

      <div v-else class="empty-block">
        <p>还没有核对会话。点右上角“新建核对会话”，系统会把当前账号的全部标签跑一遍并留下快照。</p>
        <el-button type="primary" plain @click="createSession">立即新建</el-button>
      </div>

      <p class="table-note">点一行进会话详情，按标签逐行看结论；要看某个标签的完整报告，在详情里用“查看报告”按钮。</p>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowRight } from '@element-plus/icons-vue'
import PageHeader from '../components/PageHeader.vue'
import { api } from '../api'

const router = useRouter()
const sessions = ref<any[]>([])
const version = ref('2025')
const creating = ref(false)

async function load() {
  sessions.value = await api.sessions()
}

async function createSession() {
  creating.value = true
  try {
    const session: any = await api.createSession(version.value)
    ElMessage.success(`已创建会话 #${session.id}，核了 ${session.labelCount} 个标签`)
    router.push(`/matrix/${session.id}`)
  } finally {
    creating.value = false
  }
}

function openSession(row: any) {
  router.push(`/matrix/${row.id}`)
}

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

.session-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-800);
}

.session-sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--ink-500);
}

.session-table :deep(.el-table__row) {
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

.empty-block {
  padding: 46px 16px;
  text-align: center;
  color: var(--ink-500);
  font-size: 13px;
  line-height: 1.9;
}

.empty-block p {
  margin: 0 0 14px;
}
</style>
