<template>
  <div class="trace-node" :class="stateClass">
    <div class="trace-head">
      <el-tag size="small" :type="tagType">{{ node.state || '-' }}</el-tag>
      <span class="op">{{ node.op }}</span>
      <span v-if="node.field" class="field">{{ node.field }}</span>
      <span class="actual">实际 {{ node.actual || '-' }}</span>
      <span class="expected">期望 {{ node.expected || '-' }}</span>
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
</script>
