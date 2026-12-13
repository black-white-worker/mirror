<template>
  <article class="module-card" :class="{ 'is-static': !interactive }" @click="onClick">
    <header class="module-card__head">
      <div class="module-card__copy">
        <h3>{{ title }}</h3>
        <p v-if="hint">{{ hint }}</p>
      </div>
      <span v-if="badge !== undefined && badge !== null && badge !== ''" class="module-card__badge">{{ badge }}</span>
      <el-icon v-if="interactive" class="module-card__arrow"><ArrowRight /></el-icon>
    </header>

    <div class="module-card__body">
      <slot />
    </div>

    <footer v-if="$slots.footer" class="module-card__foot">
      <slot name="footer" />
    </footer>
  </article>
</template>

<script setup lang="ts">
import { ArrowRight } from '@element-plus/icons-vue'

const props = withDefaults(defineProps<{
  title: string
  hint?: string
  badge?: string | number
  interactive?: boolean
}>(), {
  interactive: true
})

const emit = defineEmits<{ (e: 'open'): void }>()

function onClick() {
  if (props.interactive) emit('open')
}
</script>
