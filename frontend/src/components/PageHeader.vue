<template>
  <header class="bj-page-header">
    <div class="bj-page-header__copy">
      <div v-if="kicker" class="bj-kicker">{{ kicker }}</div>
      <h2 class="bj-page-title">{{ title }}</h2>
      <p v-if="description" class="bj-page-desc">{{ description }}</p>
    </div>
    <div v-if="$slots.actions" class="bj-page-header__actions">
      <slot name="actions" />
    </div>
  </header>
</template>

<script setup lang="ts">
defineProps<{
  title: string
  description?: string
  kicker?: string
}>()
</script>
