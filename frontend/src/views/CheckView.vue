<template>
  <div class="page">
    <PageHeader
      kicker="CHECK DESK"
      title="标签核对"
      description="把一张标签或一段标签文字，变成可核对、可追溯的结构化字段。识别只负责进入口，判定交给规则引擎。"
    >
      <template #actions>
        <el-button @click="fillDemo">填入示例</el-button>
        <el-button type="primary" @click="onPickImage">
          <el-icon><Upload /></el-icon>
          上传标签照片
        </el-button>
        <input ref="fileInput" type="file" accept="image/*" hidden @change="onFile" />
      </template>
    </PageHeader>

    <section class="check-banner">
      <div class="check-banner__copy">
        <span class="check-banner__kicker">THREE ENTRY POINTS · ONE FIELD MODEL</span>
        <h2>同一套字段，三条录入路径</h2>
        <p>粘贴文字、逐项录入、上传照片共用同一套结构化字段与规则引擎；识别结果一律允许人工修改。</p>
      </div>
      <div class="check-steps">
        <div class="check-step"><span>01</span>录入 / 识别</div>
        <div class="check-step"><span>02</span>人工确认</div>
        <div class="check-step"><span>03</span>规则核对</div>
        <div class="check-step"><span>04</span>证据报告</div>
      </div>
    </section>

    <div class="bj-split bj-split--wide-left">
      <el-card shadow="never">
        <template #header>
          <div class="card-head">
            <div class="check-card-title">
              <span class="bj-card-title">结构化录入</span>
              <span class="bj-muted">人工录入 / 粘贴原文 / OCR 回填</span>
            </div>
            <el-tag effect="plain" type="info">字段级可修正</el-tag>
          </div>
        </template>

        <el-form :model="form" label-position="top" size="default">
          <el-row :gutter="14">
            <el-col :xs="24" :sm="12">
              <el-form-item label="产品名称">
                <el-input v-model="form.productName" placeholder="例如 酥皮桃酥" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="品类">
                <el-select v-model="form.category" style="width: 100%">
                  <el-option label="糕点" value="糕点" />
                  <el-option label="饮料" value="饮料" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="SKU">
                <el-input v-model="form.skuCode" placeholder="用于和包材台账对齐" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="净含量">
                <el-input v-model="form.netContent" placeholder="200g / 500mL" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="生产日期">
                <el-date-picker
                  v-model="form.productionDate"
                  type="date"
                  value-format="YYYY-MM-DD"
                  style="width: 100%"
                />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="保质期（天）">
                <el-input-number
                  v-model="form.shelfLifeDays"
                  :min="0"
                  :controls="false"
                  style="width: 100%"
                />
              </el-form-item>
            </el-col>
          </el-row>

          <el-form-item label="标签文字">
            <el-input
              v-model="form.rawText"
              type="textarea"
              :rows="9"
              placeholder="把标签内容整段粘进来：名称、净含量、配料、生产者、许可证号、日期、营养成分表……"
            />
            <div class="raw-text-meta">
              <span>支持整段粘贴，字段解析后可逐项修正</span>
              <span class="bj-mono">{{ form.rawText.length }} 字符</span>
            </div>
          </el-form-item>

          <div class="check-form-actions">
            <el-button type="primary" :loading="saving" @click="submit">保存并解析字段</el-button>
            <span class="bj-muted">解析结果可在报告页逐字段修改，改完只重算依赖该字段的规则。</span>
          </div>
        </el-form>
      </el-card>

      <el-card shadow="never">
        <template #header>
          <div class="card-head">
            <div class="check-card-title">
              <span class="bj-card-title">最近标签</span>
              <el-tag size="small" effect="plain">{{ labels.length }} 条</el-tag>
            </div>
            <el-button link type="primary" @click="loadLabels">刷新</el-button>
          </div>
        </template>
        <el-table
          :data="labels"
          size="small"
          height="420"
          empty-text="暂无标签，先录入一条"
          @row-dblclick="(r:any) => goReport(r.id)"
        >
          <el-table-column prop="labelNo" label="编号" width="92" />
          <el-table-column prop="productName" label="产品" min-width="110" />
          <el-table-column prop="category" label="品类" width="64" />
          <el-table-column label="操作" width="112" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="checkNow(row.id)">核对</el-button>
              <el-button link @click="goReport(row.id)">报告</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="bj-muted table-note">双击一行直接进报告；核对结果会写入判定轨迹。</div>
      </el-card>
    </div>

    <el-dialog v-model="ocrVisible" title="识别结果（已落库）" width="820px">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        :title="ocrWarning || '识别结果需要人工确认后再核对'"
      />

      <div class="ocr-overview">
        <div class="ocr-metric">
          <span class="ocr-metric__label">数据来源</span>
          <strong>{{ ocrDataSource || 'NONE' }}</strong>
        </div>
        <div class="ocr-metric">
          <span class="ocr-metric__label">图像处理</span>
          <strong>{{ ocrRectified ? '已透视矫正' : '未矫正（原图直接识别）' }}</strong>
        </div>
        <div class="ocr-metric">
          <span class="ocr-metric__label">识别字段</span>
          <strong class="bj-mono">{{ ocrFields.length }}</strong>
        </div>
      </div>

      <el-table :data="ocrFields" size="small" max-height="380" empty-text="没有解析出字段">
        <el-table-column prop="fieldLabel" label="字段" width="120" />
        <el-table-column prop="fieldValue" label="值" min-width="180" />
        <el-table-column prop="unit" label="单位" width="60" />
        <el-table-column label="置信度" width="88">
          <template #default="{ row }">
            <span :class="row.confidence < 0.85 ? 'low-confidence' : 'ok-confidence'">
              {{ (row.confidence * 100).toFixed(0) }}%
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="source" label="来源" width="78" />
        <el-table-column prop="engine" label="引擎" width="86" />
      </el-table>

      <template #footer>
        <el-button @click="ocrVisible = false">关闭</el-button>
        <el-button type="primary" :disabled="!pendingLabelId" @click="goPendingLabel">查看报告</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Upload } from '@element-plus/icons-vue'
import PageHeader from '../components/PageHeader.vue'
import { api, type CheckRequest } from '../api'

const router = useRouter()
const labels = ref<any[]>([])
const saving = ref(false)
const fileInput = ref<HTMLInputElement>()

const form = reactive<CheckRequest>({
  productName: '',
  category: '糕点',
  skuCode: '',
  netContent: '',
  productionDate: '',
  shelfLifeDays: undefined,
  rawText: ''
})

const ocrVisible = ref(false)
const ocrWarning = ref('')
const ocrFields = ref<any[]>([])
const ocrDataSource = ref('')
const ocrRectified = ref(false)
const pendingLabelId = ref<number | null>(null)

const demoText = '酥皮桃酥 净含量：200g 配料：小麦粉、白砂糖、植物油、鸡蛋、食用盐、食品添加剂（碳酸氢钠） 生产者：山东泰安某食品有限公司 生产许可证编号：SC11337010200123 贮存条件：阴凉干燥处 执行标准：GB/T 20980 生产日期：2027-02-10 保质期：6个月 营养成分表（每100g）：能量 2100kJ 蛋白质 6.5g 脂肪 24.0g 碳水化合物 62.0g 钠 320mg 饱和脂肪 9.0g'

function fillDemo() {
  form.productName = '演示桃酥'
  form.category = '糕点'
  form.skuCode = 'SKU-DEMO-001'
  form.netContent = '200g'
  form.productionDate = '2027-02-10'
  form.shelfLifeDays = 180
  form.rawText = demoText
}

async function loadLabels() {
  labels.value = await api.listLabels()
}

async function submit() {
  if (!form.rawText?.trim()) {
    ElMessage.warning('先把标签文字粘进来')
    return
  }
  saving.value = true
  try {
    const label: any = await api.createLabel({ ...form, source: 'TEXT' })
    ElMessage.success(`已保存 ${label.labelNo}，解析出字段后可直接核对`)
    await loadLabels()
    router.push(`/report/${label.id}`)
  } finally {
    saving.value = false
  }
}

function onPickImage() {
  fileInput.value?.click()
}

async function onFile(e: Event) {
  const file = (e.target as HTMLInputElement).files?.[0]
  if (!file) return
  saving.value = true
  try {
    const data: any = await api.recognition(file, {
      productName: form.productName || '图片标签',
      category: form.category,
      skuCode: form.skuCode
    })
    pendingLabelId.value = data.labelId
    ocrFields.value = data.fields || []
    ocrDataSource.value = data.dataSource || 'NONE'
    ocrRectified.value = !!data.image?.rectified
    ocrWarning.value = data.warning
      || (data.labelId ? '识别结果需要人工确认后再核对' : (data.qualityAdvice || '图片质量不足，未建立标签'))
    if (data.labelId) {
      await loadLabels()
    } else {
      ElMessage.error(data.qualityAdvice || '图片质量不足，未建立标签')
    }
    ocrVisible.value = true
  } finally {
    saving.value = false
    ;(e.target as HTMLInputElement).value = ''
  }
}

function goPendingLabel() {
  if (!pendingLabelId.value) return
  ocrVisible.value = false
  router.push(`/report/${pendingLabelId.value}`)
}

async function checkNow(id: number) {
  await api.check(id, '2025')
  ElMessage.success('核对完成')
  router.push(`/report/${id}`)
}

function goReport(id: number) {
  router.push(`/report/${id}`)
}

onMounted(loadLabels)
</script>

<style scoped>
.check-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 28px;
  padding: 20px 22px;
  color: #dbe7f0;
  background:
    radial-gradient(circle at 88% 10%, rgba(45, 212, 191, 0.24), transparent 32%),
    linear-gradient(115deg, #0d1b2a 0%, #102c35 100%);
  border: 1px solid rgba(148, 163, 184, 0.16);
  border-radius: 14px;
}

.check-banner__copy {
  min-width: 0;
}

.check-banner__kicker {
  color: #5eead4;
  font-size: 9px;
  font-weight: 700;
  letter-spacing: 0.16em;
}

.check-banner h2 {
  margin: 7px 0 5px;
  color: #f8fafc;
  font-size: 17px;
  font-weight: 650;
  letter-spacing: -0.01em;
}

.check-banner p {
  margin: 0;
  color: #a9bac9;
  font-size: 12px;
  line-height: 1.65;
}

.check-steps {
  display: grid;
  grid-template-columns: repeat(2, minmax(108px, 1fr));
  gap: 7px;
  flex: 0 0 auto;
}

.check-step {
  padding: 8px 10px;
  color: #dbe7f0;
  font-size: 11px;
  white-space: nowrap;
  background: rgba(255, 255, 255, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 7px;
}

.check-step span {
  margin-right: 6px;
  color: #5eead4;
  font-family: ui-monospace, Consolas, monospace;
  font-size: 10px;
}

.check-card-title {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 9px;
}

.raw-text-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  margin-top: 5px;
  color: var(--bj-ink-3);
  font-size: 11px;
}

.check-form-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  padding-top: 4px;
}

.table-note {
  margin-top: 8px;
}

.ocr-overview {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 9px;
  margin: 12px 0;
}

.ocr-metric {
  padding: 10px 12px;
  background: var(--bj-surface-muted);
  border: 1px solid var(--bj-line);
  border-radius: 8px;
}

.ocr-metric__label {
  display: block;
  margin-bottom: 4px;
  color: var(--bj-ink-3);
  font-size: 10px;
}

.ocr-metric strong {
  color: var(--bj-ink);
  font-size: 12px;
  font-weight: 600;
}

.low-confidence {
  color: var(--bj-warning);
  font-weight: 700;
}

.ok-confidence {
  color: var(--bj-success);
  font-weight: 600;
}

@media (max-width: 860px) {
  .check-banner {
    flex-direction: column;
    align-items: flex-start;
    gap: 14px;
  }

  .check-steps {
    width: 100%;
  }
}

@media (max-width: 560px) {
  .ocr-overview {
    grid-template-columns: 1fr;
  }

  .raw-text-meta {
    align-items: flex-start;
    flex-direction: column;
    gap: 3px;
  }
}
</style>
