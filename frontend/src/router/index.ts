import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { isLoggedIn } from '../store/auth'

const routes: RouteRecordRaw[] = [
  { path: '/login', name: 'login', component: () => import('../views/LoginView.vue'), meta: { bare: true } },
  { path: '/', redirect: '/check' },
  { path: '/check', name: 'check', component: () => import('../views/CheckView.vue'), meta: { nav: 'check' } },
  { path: '/report/:id', name: 'report', component: () => import('../views/ReportView.vue'), props: true, meta: { nav: 'check' } },
  { path: '/lab', name: 'lab', component: () => import('../views/RuleLabView.vue'), meta: { nav: 'lab' } },
  { path: '/lab/:code', name: 'ruleDetail', component: () => import('../views/RuleDetailView.vue'), props: true, meta: { nav: 'lab' } },
  { path: '/matrix', name: 'matrix', component: () => import('../views/MatrixView.vue'), meta: { nav: 'matrix' } },
  { path: '/matrix/:id', name: 'sessionDetail', component: () => import('../views/SessionDetailView.vue'), props: true, meta: { nav: 'matrix' } },
  { path: '/ledger', name: 'ledger', component: () => import('../views/LedgerView.vue'), meta: { nav: 'ledger' } }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  // 切页回到顶部：新页面的信息结构是“卡片总览 → 点开看细节”，
  // 承接上一页的滚动位置会让人以为页面没换。
  scrollBehavior(_to, _from, savedPosition) {
    return savedPosition ?? { top: 0, left: 0 }
  }
})

router.beforeEach((to) => {
  if (to.meta.bare) {
    return isLoggedIn() && to.path === '/login' ? '/check' : true
  }
  if (!isLoggedIn()) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  return true
})

/**
 * 弹层关闭异常时 Element Plus 会把 body 锁在 overflow:hidden，
 * 切页时兜底解锁，避免“识别完图片后整页滚不动”。
 */
router.afterEach(() => {
  document.body.classList.remove('el-popup-parent--hidden')
  document.body.style.overflow = ''
  document.body.style.paddingRight = ''
})

export default router
