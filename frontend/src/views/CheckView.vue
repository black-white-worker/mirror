<template>
  <div class="page">
    <PageHeader
      title="标签核对"
      description="粘贴标签文字、逐项录入或上传照片，三条入口落到同一套结构化字段，再交给同一套规则引擎判定。"
    >
      <template #actions>
        <el-button @click="fillExample">填入示例</el-button>
        <el-button type="primary" :loading="recognizing" @click="pickImage">上传标签照片</el-button>
      </template>
    </PageHeader>

    <div class="check-layout">
      <el-card class="check-form-card" shadow="never">
        <template #header>
          <div class="card-head">
            <span>录入标签</span>
            <el-tag size="small" effect="plain" round>三入口共用一套字段</el-tag>
          </div>
        </template>

        <el-form label-position="top" class="check-form">
          <div class="form-row">
            <el-form-item label="产品名称">
              <el-input v-model="form.productName" placeholder="如：酥皮桃酥" />
            </el-form-item>
            <el-form-item label="品类">
              <el-select v-model="form.category" placeholder="选择品类">
                <el-option label="糕点" value="糕点" />
                <el-option label="饮料" value="饮料" />
              </el-select>
            </el-form-item>
          </div>

          <div class="form-row">
            <el-form-item label="SKU 编码">
              <el-input v-model="form.skuCode" placeholder="如：SKU-CAKE-001" />
            </el-form-item>
            <el-form-item label="净含量">
              <el-input v-model="form.netContent" placeholder="如：200g" />
            </el-form-item>
          </div>

          <div class="form-row">
            <el-form-item label="生产日期">
              <el-date-picker v-model="form.productionDate" type="date" value-format="YYYY-MM-DD" placeholder="选择日期" style="width: 100%" />
            </el-form-item>
            <el-form-item label="保质期（天）">
              <el-input-number v-model="form.shelfLifeDays" :min="0" :max="3650" controls-position="right" style="width: 100%" />
            </el-form-item>
          </div>

          <el-form-item label="标签文字">
            <el-input
              v-model="form.rawText"
              type="textarea"
              :rows="11"
              resize="none"
              placeholder="把标签上的产品名称、配料表、营养成分表、生产者、日期、贮存条件等整段粘进来"
            />
            <div class="char-count">{{ form.rawText.length }} 字</div>
          </el-form-item>

          <el-button class="submit-btn" type="primary" size="large" :loading="saving" @click="submit">
            保存并解析字段
          </el-button>
        </el-form>
      </el-card>

      <el-card class="check-list-card" shadow="never">
        <template #header>
          <div class="card-head">
            <span>最近标签</span>
            <el-tag size="small" effect="plain" round>{{ labels.length }} 条</el-tag>
          </div>
        </template>

        <div v-if="!labels.length" class="empty-block">
          还没有标签。先用左侧表单保存一条，或上传一张标签照片。
        </div>

        <div v-else class="label-list">
          <div
            v-for="row in labels"
            :key="row.id"
            class="label-row"
            role="button"
            tabindex="0"
            :aria-label="`打开 ${row.productName || row.labelNo} 的核对报告`"
            @click="openReport(row.id)"
            @keydown.enter="openReport(row.id)"
          >
            <div class="label-row__main">
              <div class="label-row__no">{{ row.labelNo }}</div>
              <div class="label-row__name">{{ row.productName || '未命名标签' }}</div>
              <div class="label-row__meta">
                <el-tag size="small" effect="plain" round>{{ row.category || '未分类' }}</el-tag>
                <el-tag size="small" effect="plain" round :type="row.source === 'IMAGE' ? 'success' : 'info'">
                  {{ sourceLabel(row.source) }}
                </el-tag>
                <span v-if="row.skuCode" class="label-row__sku">{{ row.skuCode }}</span>
              </div>
            </div>
            <el-icon class="label-row__arrow"><ArrowRight /></el-icon>
          </div>
        </div>
      </el-card>
    </div>

    <input ref="fileInput" type="file" accept="image/*" class="hidden-input" @change="onFilePicked" />

    <DetailDrawer v-model="resultOpen" title="识别结果" :subtitle="recognition?.labelNo" size="820px">
      <template v-if="recognition">
        <div class="drawer-section">
          <div class="evidence-preview-wrap">
            <img v-if="recognition.image?.originalUrl" :src="recognition.image.originalUrl" class="recognition-image" alt="标签原图" />
            <div v-else class="evidence-thumb__hint">这次识别没有返回原图，字段仍可正常核对。</div>
          </div>
          <div class="tag-row" style="margin-top: 10px">
            <el-tag size="small" effect="plain">数据来源 {{ dataSourceLabel(recognition.dataSource) }}</el-tag>
            <el-tag size="small" effect="plain">图像处理 {{ recognition.image?.rectified ? '已透视矫正' : '未矫正' }}</el-tag>
            <el-tag size="small" effect="plain">识别字段 {{ recognition.fields?.length || 0 }}</el-tag>
            <el-tag v-if="recognition.image?.originalWidth" size="small" effect="plain">
              原图 {{ recognition.image.originalWidth }} × {{ recognition.image.originalHeight }}
            </el-tag>
          </div>
        </div>

        <el-alert
          v-if="recognition.warning"
          :title="recognition.warning"
          type="warning"
          :closable="false"
          show-icon
          class="drawer-alert"
        />
        <el-alert
          v-if="recognition.qualityAdvice"
          :title="recognition.qualityAdvice"
          type="info"
          :closable="false"
          show-icon
          class="drawer-alert"
        />

        <div class="drawer-section">
          <h4 class="drawer-section__title">字段与置信度</h4>
          <el-table :data="recognition.fields" size="small" max-height="420" border>
            <el-table-column prop="fieldLabel" label="字段" width="130" />
            <el-table-column label="值" min-width="150">
              <template #default="{ row }">
                <span>{{ row.fieldValue || '—' }}</span>
                <span v-if="row.unit" class="unit-text">{{ row.unit }}</span>
              </template>
            </el-table-column>
            <el-table-column label="置信度" width="90" align="right">
              <template #default="{ row }">
                <span :class="['conf', isLow(row) ? 'conf--low' : '']">{{ formatConfidence(row.confidence) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="source" label="来源" width="92" />
            <el-table-column prop="engine" label="引擎" width="120" show-overflow-tooltip />
          </el-table>
          <p class="drawer-note">低于 85% 的字段标黄，报告页会把它判为“需核实”，需要人工对照原图确认。</p>
        </div>
      </template>

      <template #footer>
        <el-button @click="resultOpen = false">关闭</el-button>
        <el-button type="primary" @click="goRecognitionReport">查看报告</el-button>
      </template>
    </DetailDrawer>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowRight } from '@element-plus/icons-vue'
import PageHeader from '../components/PageHeader.vue'
import DetailDrawer from '../components/DetailDrawer.vue'
import { api } from '../api'

interface LabelRow {
  id: number
  labelNo: string
  productName?: string
  category?: string
  skuCode?: string
  source?: string
  status?: string
}

const router = useRouter()
const labels = ref<LabelRow[]>([])
const saving = ref(false)
const recognizing = ref(false)
const resultOpen = ref(false)
const recognition = ref<any>(null)
const fileInput = ref<HTMLInputElement>()

const form = reactive({
  productName: '',
  category: '糕点',
  skuCode: '',
  netContent: '',
  productionDate: '',
  shelfLifeDays: 180 as number,
  rawText: ''
})

const example = '酥皮桃酥\n配料：小麦粉、黄油（≥12%）、白砂糖、鸡蛋、食用盐、食品添加剂（碳酸氢钠）\n净含量：200g\n营养成分表：能量 2100kJ 6%、蛋白质 6.5g 11%、脂肪 24.0g 40%、碳水化合物 62.0g 21%、钠 320mg 16%、饱和脂肪 9.0g 45%\n生产日期：2027-02-10\n保质期：180天\n贮存条件：请置于阴凉干燥处，避免阳光直射\n生产者：青岛标镜食品有限公司 山东省青岛市市北区示例路 88 号 0532-88886666\n食品生产许可证编号：SC11337010200123\n产品标准号：GB/T 20980\n温馨提示：零添加防腐剂，请放心食用'

function fillExample() {
  form.productName = '酥皮桃酥'
  form.category = '糕点'
  form.skuCode = 'SKU-CAKE-001'
  form.netContent = '200g'
  form.productionDate = '2027-02-10'
  form.shelfLifeDays = 180
  form.rawText = example
}

async function loadLabels() {
  labels.value = await api.listLabels()
}

async function submit() {
  if (!form.rawText.trim()) {
    ElMessage.warning('先把标签文字粘进来')
    return
  }
  saving.value = true
  try {
    const created: any = await api.createLabel({
      productName: form.productName || '未命名标签',
      category: form.category,
      skuCode: form.skuCode || undefined,
      netContent: form.netContent || undefined,
      productionDate: form.productionDate || undefined,
      shelfLifeDays: form.shelfLifeDays,
      source: 'TEXT',
      rawText: form.rawText
    })
    ElMessage.success(`已保存 ${created.labelNo}`)
    await loadLabels()
    router.push(`/report/${created.id}`)
  } catch {
    // 错误提示由 http 拦截器统一处理
  } finally {
    saving.value = false
  }
}

function openReport(id: number) {
  router.push(`/report/${id}`)
}

function pickImage() {
  fileInput.value?.click()
}

async function onFilePicked(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (!file.type.startsWith('image/')) {
    ElMessage.error('只支持图片文件')
    return
  }
  if (file.size > 20 * 1024 * 1024) {
    ElMessage.error('图片超过 20MB，请压缩后再传')
    return
  }
  recognizing.value = true
  try {
    recognition.value = await api.recognition(file, {
      productName: form.productName || undefined,
      category: form.category,
      skuCode: form.skuCode || undefined
    })
    resultOpen.value = true
    await loadLabels()
  } catch {
    // 质量不合格等错误由拦截器提示
  } finally {
    recognizing.value = false
  }
}

function goRecognitionReport() {
  const id = recognition.value?.labelId
  resultOpen.value = false
  if (id) router.push(`/report/${id}`)
}

function sourceLabel(source?: string) {
  if (source === 'IMAGE') return '图片识别'
  if (source === 'ITEM') return '逐项录入'
  if (source === 'BATCH') return '批量导入'
  return '文字录入'
}

function dataSourceLabel(source?: string) {
  if (!source) return '未知'
  if (source.startsWith('PRESET')) return '预置结果（演示环境）'
  if (source === 'OCR') return '真实 OCR'
  return source
}

function formatConfidence(value?: string) {
  if (!value) return '—'
  const num = Number(value)
  return Number.isFinite(num) ? `${Math.round(num * 100)}%` : value
}

function isLow(row: any) {
  return Number(row.confidence) < 0.85 || row.lowConfidence === true
}

onMounted(loadLabels)
</script>

<style scoped>
.check-layout {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(360px, 0.85fr);
  gap: 16px;
  align-items: start;
}

.check-form {
  display: flex;
  flex-direction: column;
}

.form-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.char-count {
  margin-top: 4px;
  font-size: 12px;
  color: var(--ink-500);
  text-align: right;
}

.submit-btn {
  width: 100%;
  margin-top: 4px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}

.label-list {
  display: flex;
  flex-direction: column;
  max-height: 620px;
  overflow-y: auto;
}

.label-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 6px;
  border-bottom: 1px solid var(--line);
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.16s ease;
}

.label-row:last-child {
  border-bottom: 0;
}

.label-row:hover,
.label-row:focus-visible {
  background: #f3f8f6;
  outline: none;
}

.label-row:focus-visible {
  box-shadow: inset 0 0 0 2px rgba(20, 97, 92, 0.35);
}

.label-row__main {
  min-width: 0;
  flex: 1;
}

.label-row__no {
  font-family: 'JetBrains Mono', monospace;
  font-size: 11px;
  color: var(--ink-500);
}

.label-row__name {
  margin: 2px 0 5px;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-900);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.label-row__meta {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.label-row__sku {
  font-size: 11px;
  color: var(--ink-400);
}

.label-row__arrow {
  flex: none;
  color: #b6c4c1;
}

.label-row:hover .label-row__arrow {
  color: var(--brand-600, #14615c);
}

.empty-block {
  padding: 42px 12px;
  text-align: center;
  color: var(--ink-500);
  font-size: 13px;
  line-height: 1.8;
}

.hidden-input {
  display: none;
}

.evidence-preview-wrap {
  height: 300px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #f6f8f8;
  display: grid;
  place-items: center;
  overflow: hidden;
}

.recognition-image {
  width: 100%;
  height: 100%;
  object-fit: contain;
}

.drawer-alert {
  margin-bottom: 14px;
}

.unit-text {
  margin-left: 4px;
  color: var(--ink-500);
  font-size: 12px;
}

.conf {
  font-family: 'JetBrains Mono', monospace;
  font-size: 12px;
}

.conf--low {
  color: #a4661a;
  background: #fdf3e2;
  padding: 1px 5px;
  border-radius: 5px;
}

.drawer-note {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--ink-500);
  line-height: 1.7;
}

@media (max-width: 1100px) {
  .check-layout {
    grid-template-columns: 1fr;
  }
}
</style>
