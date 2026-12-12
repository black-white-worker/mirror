import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'

const routes: RouteRecordRaw[] = [
  { path: '/', redirect: '/check' },
  { path: '/check', name: 'check', component: () => import('../views/CheckView.vue') },
  { path: '/report/:id', name: 'report', component: () => import('../views/ReportView.vue') },
  { path: '/lab', name: 'lab', component: () => import('../views/RuleLabView.vue') },
  { path: '/matrix', name: 'matrix', component: () => import('../views/MatrixView.vue') },
  { path: '/ledger', name: 'ledger', component: () => import('../views/LedgerView.vue') }
]

export default createRouter({
  history: createWebHistory(),
  routes
})
