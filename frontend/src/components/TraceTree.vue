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
.trace-node {
  padding: 7px 0 7px 11px;
  margin: 5px 0;
  border-left: 2px solid var(--bj-line);
}

.trace-node.is-true {
  border-left-color: var(--bj-success);
}

.trace-node.is-false {
  border-left-color: var(--bj-danger);
}

.trace-node.is-unknown {
  border-left-color: var(--bj-warning);
}

.trace-head {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  align-items: center;
  color: var(--bj-ink-2);
  font-size: 11px;
}

.op {
  color: var(--bj-ink-2);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-weight: 600;
}

.field {
  color: var(--bj-primary);
  font-weight: 600;
}

.actual {
  color: var(--bj-ink-2);
}

.expected {
  color: var(--bj-ink-3);
}

.msg {
  color: var(--bj-warning);
}

.trace-children {
  margin-left: 6px;
}
</style>
