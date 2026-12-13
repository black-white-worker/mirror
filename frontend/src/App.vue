<template>
  <router-view v-if="bare" />

  <div v-else class="app-shell">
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
          <span>核对会话</span>
        </el-menu-item>
        <el-menu-item index="/ledger">
          <el-icon><Tickets /></el-icon>
          <span>换版台账</span>
        </el-menu-item>
      </el-menu>

      <div class="sidebar-footer">
        <div class="sidebar-footer__row">
          <span><i class="environment-dot"></i>本地工作台</span>
          <span>v0.2</span>
        </div>
        <p>标准库 2011 / 2025<br />仅辅助核对，不构成合规认定</p>
      </div>
    </aside>

    <div class="app-body">
      <header class="app-topbar">
        <div class="topbar-copy">
          <span class="topbar-eyebrow">{{ pageMeta.eyebrow }}</span>
          <h1 class="topbar-title">{{ pageMeta.title }}</h1>
        </div>
        <div class="topbar-side">
          <span class="topbar-pill"><i class="environment-dot"></i>双版本标准</span>
          <span class="topbar-divider"></span>
          <el-dropdown trigger="click" @command="onCommand">
            <span class="user-chip">
              <span class="user-chip__avatar">{{ initial }}</span>
              <span class="user-chip__name">{{ auth.user?.displayName || auth.user?.username || '未登录' }}</span>
              <el-icon><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>{{ auth.user?.username }}</el-dropdown-item>
                <el-dropdown-item divided command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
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
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { Aim, ArrowDown, Grid, Reading, Tickets } from '@element-plus/icons-vue'
import { api } from './api'
import { auth, clearAuth, setAuth } from './store/auth'

const route = useRoute()
const router = useRouter()

const bare = computed(() => route.meta.bare === true)

/** 详情页（报告、规则详情、会话详情）高亮回各自列表 */
const active = computed(() => {
  const path = route.path
  if (path.startsWith('/report')) return '/check'
  if (path.startsWith('/lab')) return '/lab'
  if (path.startsWith('/matrix')) return '/matrix'
  return path
})

const pageMeta = computed(() => {
  const path = route.path
  if (path.startsWith('/report')) return { eyebrow: 'WORKSPACE / REPORT', title: '核对报告' }
  if (path.startsWith('/lab/')) return { eyebrow: 'WORKSPACE / RULE LAB / DETAIL', title: '规则详情' }
  if (path === '/lab') return { eyebrow: 'WORKSPACE / RULE LAB', title: '规则实验室' }
  if (path.startsWith('/matrix/')) return { eyebrow: 'WORKSPACE / SESSION / DETAIL', title: '核对会话详情' }
  if (path === '/matrix') return { eyebrow: 'WORKSPACE / SESSION', title: '核对会话' }
  if (path === '/ledger') return { eyebrow: 'WORKSPACE / LEDGER', title: '换版台账' }
  return { eyebrow: 'WORKSPACE / CHECK', title: '标签核对' }
})

const initial = computed(() => {
  const name = auth.user?.displayName || auth.user?.username || '?'
  return name.slice(0, 1)
})

async function onCommand(command: string) {
  if (command !== 'logout') return
  try {
    await ElMessageBox.confirm('退出后需要重新登录，未保存的编辑会丢失。', '退出登录', {
      confirmButtonText: '退出',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  await api.logout().catch(() => null)
  clearAuth()
  router.replace('/login')
}

// 带着旧 token 进页面时校验一次：失效会被 http 层统一送到登录页
if (auth.token) {
  api.me().then((user: any) => setAuth(auth.token, user)).catch(() => null)
}
</script>
