import type { AxiosRequestConfig } from 'axios'
import http from './http'

/**
 * 响应拦截器已经把 { code, message, data } 解包成 data，
 * 这里补一层泛型出口，避免组件层再对 AxiosResponse 做二次断言。
 */
function get<T = any>(url: string, config?: AxiosRequestConfig): Promise<T> {
  return http.get(url, config) as unknown as Promise<T>
}

function post<T = any>(url: string, data?: any, config?: AxiosRequestConfig): Promise<T> {
  return http.post(url, data, config) as unknown as Promise<T>
}

export interface CheckRequest {
  labelNo?: string
  productName?: string
  category?: string
  skuCode?: string
  netContent?: string
  productionDate?: string
  shelfLifeDays?: number
  source?: string
  imageKey?: string
  rawText: string
}

export interface IssueView {
  ruleCode: string
  ruleName: string
  status: string
  statusLabel: string
  severity: string
  clauseNo: string
  humanText: string
  actualValue: string
  expectedValue: string
  evidenceFieldKey: string
  trace: any
  clauseText: string
}

export interface CheckReport {
  labelId: number
  labelNo: string
  productName: string
  category: string
  standardVersion: string
  total: number
  passed: number
  mismatch: number
  needVerify: number
  insufficient: number
  issues: IssueView[]
  generatedAt: string
  imageKey: string
  safeNotice: string
}

export const api = {
  meta: () => get('/meta'),

  createLabel: (req: CheckRequest) => post('/labels', req),
  listLabels: () => get('/labels'),
  getLabel: (id: number) => get(`/labels/${id}`),
  fields: (id: number) => get(`/labels/${id}/fields`),
  updateField: (id: number, fieldKey: string, value: string) =>
    http.put(`/labels/${id}/fields/${fieldKey}`, { fieldKey, value }),
  check: (id: number, version = '2025') =>
    post(`/labels/${id}/check`, null, { params: { version } }),
  report: (id: number, version = '2025') =>
    get(`/labels/${id}/report`, { params: { version } }),
  rectify: (id: number, fieldKey: string, value: string, version = '2025') =>
    post(`/labels/${id}/rectify`, { fieldKey, value }, { params: { version } }),

  rules: (version?: string) => get('/rules', { params: { version } }),
  ruleVersions: (ruleCode: string) => get(`/rules/${ruleCode}/versions`),
  explain: (ruleCode: string, labelId: number, version = '2025') =>
    get(`/rules/${ruleCode}/explain`, { params: { labelId, version } }),
  toggleRule: (id: number, enabled: boolean) =>
    post(`/rules/${id}/toggle`, null, { params: { enabled } }),

  clauses: (version?: string) => get('/clauses', { params: { version } }),
  clause: (standardCode: string, version: string, clauseNo: string) =>
    get(`/clauses/${encodeURIComponent(standardCode)}/${version}/${encodeURIComponent(clauseNo)}`),

  sandboxRun: (draftJson: string, standardVersion = '2025') =>
    post('/sandbox/run', { draftJson, standardVersion }),
  sandboxPublish: (runId: number) => post(`/sandbox/${runId}/publish`),
  sandboxRollback: (ruleCode: string, version: number) =>
    post('/sandbox/rollback', null, { params: { ruleCode, version } }),

  migrationDiff: (labelId: number, from = '2011', to = '2025') =>
    get('/migration/diff', { params: { labelId, from, to } }),
  migrationPlan: (labelId: number, from = '2011', to = '2025') =>
    post('/migration/plan', null, { params: { labelId, from, to } }),
  migrationItems: (labelId: number, from = '2011', to = '2025') =>
    get('/migration/items', { params: { labelId, from, to } }),
  migrationDone: (itemId: number, done: boolean) =>
    post(`/migration/items/${itemId}/done`, null, { params: { done } }),

  matrix: (version = '2025') => get('/matrix', { params: { version } }),
  batchCheck: (version = '2025') => post('/matrix/batch-check', null, { params: { version } }),

  ledger: () => get('/ledger'),
  transition: (productionDate: string, shelfLifeDays: number, forbiddenWording: boolean) =>
    post('/ledger/transition', { productionDate, shelfLifeDays, forbiddenWording }),

  uploadImage: (file: File) => {
    const form = new FormData()
    form.append('file', file)
    return post('/files', form, { headers: { 'Content-Type': 'multipart/form-data' } })
  },
  /** 单次完成：校验、矫正、OCR、结构化、三层落库，返回可定位的字段 */
  recognition: (file: File, opts: { productName?: string; category?: string; skuCode?: string; captureNote?: string } = {}) => {
    const form = new FormData()
    form.append('file', file)
    return post('/recognition', form, {
      headers: { 'Content-Type': 'multipart/form-data' },
      params: opts
    })
  },
  /** 图片层档案：原图/矫正图尺寸与字段四点框，报告页定位只认这里的原图坐标 */
  labelImage: (id: number) => get(`/labels/${id}/image`),
  /** 人工修正字段：只重算条件树里依赖该字段的规则 */
  correctField: (id: number, fieldKey: string, value: string, version = '2025', bbox?: any) =>
    post(`/labels/${id}/fields/${fieldKey}/correct`, { value, version, bbox })
}

/** 图片地址：key 形如 202712/uuid.jpg，直接拼到 /api/files 下 */
export function imageUrl(key?: string): string {
  return key ? `/api/files/${key}` : ''
}

/** 导出类接口直接让浏览器下载，不经过 axios（否则要处理 blob 与文件名） */
export function download(path: string) {
  window.open(`/api${path}`, '_blank')
}
