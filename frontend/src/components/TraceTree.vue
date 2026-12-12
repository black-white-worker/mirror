<template>
  <div class="trace-node" :class="stateClass">
    <div class="trace-head">
      <el-tag size="small" :type="tagType">{{ node.state || '-' }}</el-tag>
      <span class="op">{{ node.op }}</span>
      <span v-if="node.field" class="field">{{ node.field }}</span>
      <span class="actual">实际 {{ short(node.actual) }}</span>
      <span class="expected">期望 {{ short(node.expected) }}</span>
      <span v-if="node.message" class="msg">{{ node.message }}</span>
    </div>
    <div v-if="node.children && node.children.length" class="trace-children">
      <TraceTree v-for="(child, index) in node.children" :key="index" :node="child" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ node: any }>()

const tagType = computed(() => {
  if (props.node?.state === 'TRUE') return 'success'
  if (props.node?.state === 'FALSE') return 'danger'
  return 'warning'
})

const stateClass = computed(() => {
  if (props.node?.state === 'TRUE') return 'is-true'
  if (props.node?.state === 'FALSE') return 'is-false'
  return 'is-unknown'
})

/** 轨迹里偶有长文本（配料块、正则），截断避免撑破表格 */
function short(v: any) {
  if (v === null || v === undefined || v === '') return '-'
  const s = String(v)
  return s.length > 48 ? s.slice(0, 48) + '…' : s
}
</script>

<style scoped>
.trace-node { border-left: 2px solid #e4e7ed; padding-left: 10px; margin: 6px 0; }
.trace-node.is-true { border-left-color: #67c23a; }
.trace-node.is-false { border-left-color: #f56c6c; }
.trace-node.is-unknown { border-left-color: #e6a23c; }
.trace-head { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; font-size: 12px; }
.op { font-family: ui-monospace, Consolas, monospace; font-weight: 600; color: #303133; }
.field { color: #409eff; }
.actual { color: #606266; }
.expected { color: #909399; }
.msg { color: #b88230; }
.trace-children { margin-left: 6px; }
</style>
