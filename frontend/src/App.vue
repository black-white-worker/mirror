<template>
  <div class="app-shell">
    <header class="app-header">
      <div class="brand">
        <span class="brand-mark">标镜</span>
        <span class="brand-sub">预包装食品标签一致性与换版迁移工作台</span>
      </div>
      <el-menu :default-active="active" mode="horizontal" router class="nav" :ellipsis="false">
        <el-menu-item index="/check">核对台</el-menu-item>
        <el-menu-item index="/lab">规则实验室</el-menu-item>
        <el-menu-item index="/matrix">批量矩阵</el-menu-item>
        <el-menu-item index="/ledger">换版台账</el-menu-item>
      </el-menu>
      <div class="meta">仅辅助核对，不构成合规认定</div>
    </header>
    <main class="app-main">
      <router-view />
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'

const route = useRoute()
const active = computed(() => (route.path.startsWith('/report') ? '/check' : route.path))
</script>
