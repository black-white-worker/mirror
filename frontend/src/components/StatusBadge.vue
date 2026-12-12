<template>
  <span class="bj-status" :class="`bj-status--${tone}`">{{ text }}</span>
</template>

<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{
  status?: string
  label?: string
}>()

const statusMap: Record<string, { tone: string; text: string }> = {
  PASSED: { tone: 'pass', text: '已通过' },
  MISMATCH: { tone: 'fail', text: '不一致' },
  NEED_VERIFY: { tone: 'warn', text: '需核实' },
  INSUFFICIENT: { tone: 'muted', text: '信息不足' }
}

const tone = computed(() => statusMap[props.status || '']?.tone || 'neutral')
const text = computed(() => props.label || statusMap[props.status || '']?.text || props.status || '未判定')
</script>
