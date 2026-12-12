<template>
  <div class="app-shell">
    <aside class="app-sidebar">
      <div class="brand">
        <div class="brand-symbol">
          <el-icon :size="20"><Aim /></el-icon>
        </div>
        <div class="brand-copy">
          <span class="brand-mark">标镜</span>
          <span class="brand-sub">Label audit workspace</span>
        </div>
      </div>

      <el-menu :default-active="active" router class="side-nav">
        <el-menu-item index="/check">
          <el-icon><Aim /></el-icon>
          <span>标签核对</span>
        </el-menu-item>
        <el-menu-item index="/lab">
          <el-icon><Reading /></el-icon>
          <span>规则实验室</span>
        </el-menu-item>
        <el-menu-item index="/matrix">
          <el-icon><Grid /></el-icon>
          <span>批量矩阵</span>
        </el-menu-item>
        <el-menu-item index="/ledger">
          <el-icon><Tickets /></el-icon>
          <span>换版台账</span>
        </el-menu-item>
      </el-menu>

      <div class="sidebar-footer">
        <div class="sidebar-footer__row">
          <span><i class="environment-dot"></i>本地工作台</span>
          <span>v0.1</span>
        </div>
        <p>标准库 2011 / 2025<br />仅辅助核对，不构成合规认定</p>
      </div>
    </aside>

    <div class="app-body">
      <header class="app-topbar">
        <div class="topbar-copy">
          <span class="topbar-eyebrow">{{ pageMeta.eyebrow }}</span>
          <h1 class="topbar-title">标签合规工作台</h1>
        </div>
        <div class="topbar-side">
          <span class="topbar-pill"><i class="environment-dot"></i>双版本标准</span>
          <span class="topbar-divider"></span>
          <span class="topbar-note">识别只进入口 · 判定归规则引擎</span>
        </div>
      </header>

      <main class="app-main">
        <router-view />
      </main>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { Aim, Grid, Reading, Tickets } from '@element-plus/icons-vue'

const route = useRoute()

/** 报告页属于核对流程，侧栏高亮回到核对台 */
const active = computed(() => (route.path.startsWith('/report') ? '/check' : route.path))

const pageMeta = computed(() => {
  const path = route.path
  if (path.startsWith('/report')) return { eyebrow: 'WORKSPACE / REPORT' }
  if (path === '/lab') return { eyebrow: 'WORKSPACE / RULE LAB' }
  if (path === '/matrix') return { eyebrow: 'WORKSPACE / MATRIX' }
  if (path === '/ledger') return { eyebrow: 'WORKSPACE / LEDGER' }
  return { eyebrow: 'WORKSPACE / CHECK' }
})
</script>
