<template>
  <el-drawer
    :model-value="modelValue"
    :size="drawerSize"
    :close-on-click-modal="true"
    :lock-scroll="true"
    append-to-body
    class="detail-drawer"
    @update:model-value="(value: boolean) => emit('update:modelValue', value)"
  >
    <template #header>
      <div class="drawer-head">
        <h3>{{ title }}</h3>
        <p v-if="subtitle">{{ subtitle }}</p>
      </div>
    </template>

    <div class="drawer-body">
      <slot />
    </div>

    <template v-if="$slots.footer" #footer>
      <slot name="footer" />
    </template>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(defineProps<{
  modelValue: boolean
  title: string
  subtitle?: string
  size?: string
}>(), {
  size: '760px'
})

const emit = defineEmits<{ (e: 'update:modelValue', value: boolean): void }>()

/**
 * 抽屉铺到 96vw，避免大屏上只露出小半页、背景卡片被切一半。
 * 滚动锁交给 el-drawer 的 lock-scroll；页面容器不再保留 transform，
 * 弹层就能正常以视口定位，不需要额外改 body 样式（改了反而会打断入场动画）。
 */
const drawerSize = computed(() => {
  const value = props.size || '760px'
  return value.includes('%') || value.includes('vw') ? value : `min(${value}, 96vw)`
})
</script>
