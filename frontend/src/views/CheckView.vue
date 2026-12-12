<template>
  <div class="page">
    <el-alert type="info" :closable="false" show-icon class="tip">
      三个入口共用一套结构化字段与规则引擎：粘贴文字、逐项录入、上传照片。识别结果一律允许人工修改。
    </el-alert>

    <el-row :gutter="16">
      <el-col :span="14">
        <el-card shadow="never">
          <template #header>
            <div class="card-head">
              <span>录入标签</span>
              <div>
                <el-button link @click="fillDemo">填入示例</el-button>
                <el-button size="small" @click="onPickImage">
                  <el-icon><Upload /></el-icon> 上传标签照片
                </el-button>
                <input ref="fileInput" type="file" accept="image/*" hidden @change="onFile" />
              </div>
            </div>
          </template>

          <el-form :model="form" label-width="88px" size="default">
            <el-row :gutter="12">
              <el-col :span="12">
                <el-form-item label="产品名称">
                  <el-input v-model="form.productName" placeholder="例如 酥皮桃酥" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="品类">
                  <el-select v-model="form.category" style="width: 100%">
                    <el-option label="糕点" value="糕点" />
                    <el-option label="饮料" value="饮料" />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="SKU">
                  <el-input v-model="form.skuCode" placeholder="用于和包材台账对齐" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="净含量">
                  <el-input v-model="form.netContent" placeholder="200g / 500mL" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="生产日期">
                  <el-date-picker v-model="form.productionDate" type="date" value-format="YYYY-MM-DD"
                                  style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="保质期(天)">
                  <el-input-number v-model="form.shelfLifeDays" :min="0" :controls="false"
                                   style="width: 100%" />
                </el-form-item>
              </el-col>
            </el-row>

            <el-form-item label="标签文字">
              <el-input v-model="form.rawText" type="textarea" :rows="10"
                        placeholder="把标签内容整段粘进来：名称、净含量、配料、生产者、许可证号、日期、营养成分表……" />
            </el-form-item>

            <div class="actions">
              <el-button type="primary" :loading="saving" @click="submit">保存并解析字段</el-button>
              <span class="hint">解析结果可在报告页逐字段修改，改完只重算依赖该字段的规则</span>
            </div>
          </el-form>
        </el-card>
      </el-col>

      <el-col :span="10">
        <el-card shadow="never">
          <template #header>
            <div class="card-head">
              <span>最近标签</span>
              <el-button link @click="loadLabels">刷新</el-button>
            </div>
          </template>
          <el-table :data="labels" size="small" height="420" @row-dblclick="(r:any) => goReport(r.id)">
            <el-table-column prop="labelNo" label="编号" width="92" />
            <el-table-column prop="productName" label="产品" />
            <el-table-column prop="category" label="品类" width="64" />
            <el-table-column label="操作" width="120">
              <template #default="{ row }">
                <el-button link type="primary" @click="checkNow(row.id)">核对</el-button>
                <el-button link @click="goReport(row.id)">报告</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="hint">双击一行直接进报告。</div>
        </el-card>
      </el-col>
    </el-row>

    <el-dialog v-model="ocrVisible" title="识别结果（已落库）" width="780px">
      <el-alert type="warning" :closable="false" show-icon
                :title="ocrWarning || '识别结果需要人工确认后再核对'" />
      <div class="hint" style="margin: 8px 0">
        数据来源：{{ ocrDataSource }} ·
        {{ ocrRectified ? '已透视矫正' : '未矫正（原图直接识别）' }} ·
        字段 {{ ocrFields.length }} 个
      </div>
      <el-table :data="ocrFields" size="small" max-height="380">
        <el-table-column prop="fieldLabel" label="字段" width="120" />
        <el-table-column prop="fieldValue" label="值" />
        <el-table-column prop="unit" label="单位" width="60" />
        <el-table-column label="置信度" width="80">
          <template #default="{ row }">
            <span :class="row.confidence < 0.85 ? 'low' : ''">{{ (row.confidence * 100).toFixed(0) }}%</span>
          </template>
        </el-table-column>
        <el-table-column prop="source" label="来源" width="70" />
        <el-table-column prop="engine" label="引擎" width="80" />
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
.page { display: flex; flex-direction: column; gap: 14px; }
.tip { border-radius: 8px; }
.card-head { display: flex; align-items: center; justify-content: space-between; }
.actions { display: flex; align-items: center; gap: 12px; }
.hint { color: #909399; font-size: 12px; }
.low { color: #e6a23c; font-weight: 600; }
</style>
