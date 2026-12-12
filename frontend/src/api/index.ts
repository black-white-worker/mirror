import http from './http'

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
  meta: () => http.get('/meta'),

  createLabel: (req: CheckRequest) => http.post('/labels', req),
  listLabels: () => http.get('/labels'),
  getLabel: (id: number) => http.get(`/labels/${id}`),
  fields: (id: number) => http.get(`/labels/${id}/fields`),
  updateField: (id: number, fieldKey: string, value: string) =>
    http.put(`/labels/${id}/fields/${fieldKey}`, { fieldKey, value }),
  check: (id: number, version = '2025') =>
    http.post(`/labels/${id}/check`, null, { params: { version } }),
  report: (id: number, version = '2025') =>
    http.get(`/labels/${id}/report`, { params: { version } }),
  rectify: (id: number, fieldKey: string, value: string, version = '2025') =>
    http.post(`/labels/${id}/rectify`, { fieldKey, value }, { params: { version } }),

  rules: (version?: string) => http.get('/rules', { params: { version } }),
  ruleVersions: (ruleCode: string) => http.get(`/rules/${ruleCode}/versions`),
  explain: (ruleCode: string, labelId: number, version = '2025') =>
    http.get(`/rules/${ruleCode}/explain`, { params: { labelId, version } }),
  toggleRule: (id: number, enabled: boolean) =>
    http.post(`/rules/${id}/toggle`, null, { params: { enabled } }),

  clauses: (version?: string) => http.get('/clauses', { params: { version } }),
  clause: (standardCode: string, version: string, clauseNo: string) =>
    http.get(`/clauses/${encodeURIComponent(standardCode)}/${version}/${encodeURIComponent(clauseNo)}`),

  sandboxRun: (draftJson: string, standardVersion = '2025') =>
    http.post('/sandbox/run', { draftJson, standardVersion }),
  sandboxPublish: (runId: number) => http.post(`/sandbox/${runId}/publish`),
  sandboxRollback: (ruleCode: string, version: number) =>
    http.post('/sandbox/rollback', null, { params: { ruleCode, version } }),

  migrationDiff: (labelId: number, from = '2011', to = '2025') =>
    http.get('/migration/diff', { params: { labelId, from, to } }),
  migrationPlan: (labelId: number, from = '2011', to = '2025') =>
    http.post('/migration/plan', null, { params: { labelId, from, to } }),
  migrationItems: (labelId: number, from = '2011', to = '2025') =>
    http.get('/migration/items', { params: { labelId, from, to } }),
  migrationDone: (itemId: number, done: boolean) =>
    http.post(`/migration/items/${itemId}/done`, null, { params: { done } }),

  matrix: (version = '2025') => http.get('/matrix', { params: { version } }),
  batchCheck: (version = '2025') => http.post('/matrix/batch-check', null, { params: { version } }),

  ledger: () => http.get('/ledger'),
  transition: (productionDate: string, shelfLifeDays: number, forbiddenWording: boolean) =>
    http.post('/ledger/transition', { productionDate, shelfLifeDays, forbiddenWording }),

  uploadImage: (file: File) => {
    const form = new FormData()
    form.append('file', file)
    return http.post('/files', form, { headers: { 'Content-Type': 'multipart/form-data' } })
  },
  /** 单次完成：校验、矫正、OCR、结构化、三层落库，返回可定位的字段 */
  recognition: (file: File, opts: { productName?: string; category?: string; skuCode?: string; captureNote?: string } = {}) => {
    const form = new FormData()
    form.append('file', file)
    return http.post('/recognition', form, {
      headers: { 'Content-Type': 'multipart/form-data' },
      params: opts
    })
  },
  /** 图片层档案：原图/矫正图尺寸与字段四点框，报告页定位只认这里的原图坐标 */
  labelImage: (id: number) => http.get(`/labels/${id}/image`),
  /** 人工修正字段：只重算条件树里依赖该字段的规则 */
  correctField: (id: number, fieldKey: string, value: string, version = '2025', bbox?: any) =>
    http.post(`/labels/${id}/fields/${fieldKey}/correct`, { value, version, bbox })
}

/** 图片地址：key 形如 202712/uuid.jpg，直接拼到 /api/files 下 */
export function imageUrl(key?: string): string {
  return key ? `/api/files/${key}` : ''
}

/** 导出类接口直接让浏览器下载，不经过 axios（否则要处理 blob 与文件名） */
export function download(path: string) {
  window.open(`/api${path}`, '_blank')
}
