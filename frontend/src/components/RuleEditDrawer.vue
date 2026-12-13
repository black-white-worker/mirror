<template>
  <DetailDrawer
    :model-value="modelValue"
    :title="isEdit ? '修改规则' : '新增规则'"
    :subtitle="isEdit ? `${form.ruleCode} · 保存后生成新版本，历史版本保留` : '保存为 v1，并绑定到所选标准版本'"
    size="860px"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <el-form label-position="top" class="rule-form">
      <div class="rule-form__grid">
        <el-form-item label="规则编号" required>
          <el-input v-model="form.ruleCode" :disabled="isEdit" placeholder="如 BJ-STD-002" />
        </el-form-item>
        <el-form-item label="规则名称" required>
          <el-input v-model="form.ruleName" placeholder="如 执行标准号必须可追溯" />
        </el-form-item>
        <el-form-item label="标准号" required>
          <el-input v-model="form.standardCode" placeholder="如 GB 7718-2025" />
        </el-form-item>
        <el-form-item label="绑定标准版本" required>
          <el-select v-model="form.standardVersion" style="width: 100%">
            <el-option label="2025 版" value="2025" />
            <el-option label="2011 版" value="2011" />
          </el-select>
        </el-form-item>
        <el-form-item label="条款号">
          <el-input v-model="form.clauseNo" placeholder="如 4.1.7" />
        </el-form-item>
        <el-form-item label="处置级别">
          <el-select v-model="form.actionLevel" style="width: 100%">
            <el-option label="必须整改" value="MUST_FIX" />
            <el-option label="建议整改" value="SHOULD_FIX" />
            <el-option label="可优化" value="SUGGEST" />
          </el-select>
        </el-form-item>
        <el-form-item label="适用品类">
          <el-input v-model="form.categoryScope" placeholder="糕点,饮料；留空表示全部品类" />
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </div>

      <el-form-item label="期望值说明（给品控看的“到底要什么”）">
        <el-input v-model="form.expectedDesc" type="textarea" :rows="2" placeholder="例如：独立区域同时标示生产日期与保质期到期日" />
      </el-form-item>

      <el-form-item label="人话解释（问题清单和规则详情会展示）">
        <el-input v-model="form.humanText" type="textarea" :rows="2" placeholder="例如：生产日期和到期日要写在一起，不能只写生产日期让消费者自己算" />
      </el-form-item>

      <el-form-item label="条件树（JSON，服务端会校验结构与 type）" required>
        <el-input v-model="form.conditionJson" type="textarea" :rows="12" class="json-input" spellcheck="false" />
      </el-form-item>

      <div class="rule-form__actions">
        <el-button size="small" @click="formatJson">格式化 JSON</el-button>
        <el-button size="small" @click="resetCondition">恢复当前条件树</el-button>
        <el-button size="small" text type="primary" @click="insertExistsSample">插入 EXISTS 示例</el-button>
      </div>

      <el-collapse class="rule-form__advanced">
        <el-collapse-item title="高级字段（一般不用改）" name="advanced">
          <div class="rule-form__grid">
            <el-form-item label="检查类型">
              <el-select v-model="form.checkType" style="width: 100%">
                <el-option label="COMBINE（条件组合）" value="COMBINE" />
                <el-option label="SINGLE（单字段）" value="SINGLE" />
              </el-select>
            </el-form-item>
            <el-form-item label="计量基准">
              <el-select v-model="form.measurementBasis" style="width: 100%">
                <el-option label="NONE" value="NONE" />
                <el-option label="LENGTH" value="LENGTH" />
                <el-option label="MASS" value="MASS" />
                <el-option label="VOLUME" value="VOLUME" />
                <el-option label="ENERGY" value="ENERGY" />
              </el-select>
            </el-form-item>
            <el-form-item label="严重度">
              <el-select v-model="form.severity" style="width: 100%">
                <el-option label="WARN" value="WARN" />
                <el-option label="ERROR" value="ERROR" />
                <el-option label="INFO" value="INFO" />
              </el-select>
            </el-form-item>
            <el-form-item label="证据引用">
              <el-input v-model="form.evidenceRef" placeholder="可选，条款或内部依据编号" />
            </el-form-item>
          </div>
        </el-collapse-item>
      </el-collapse>
    </el-form>

    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" @click="save">
        {{ isEdit ? '保存为新版本' : '保存并绑定' }}
      </el-button>
    </template>
  </DetailDrawer>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import DetailDrawer from './DetailDrawer.vue'
import { api } from '../api'

const props = defineProps<{
  modelValue: boolean
  rule?: any | null
  defaultVersion?: string
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'saved', rule: any): void
}>()

const saving = ref(false)
const isEdit = computed(() => !!props.rule?.ruleCode)

const empty = () => ({
  ruleCode: '',
  ruleName: '',
  standardCode: 'GB 7718-2025',
  standardVersion: props.defaultVersion || '2025',
  clauseNo: '',
  categoryScope: '糕点,饮料',
  checkType: 'COMBINE',
  measurementBasis: 'NONE',
  severity: 'WARN',
  actionLevel: 'SHOULD_FIX',
  expectedDesc: '',
  humanText: '',
  evidenceRef: '',
  enabled: true,
  conditionJson: JSON.stringify({
    type: 'CONDITION',
    op: 'EXISTS',
    field: 'standard_no',
    note: '执行标准号必须标示'
  }, null, 2)
})

const form = reactive<any>(empty())

function conditionOf(rule: any): string {
  if (!rule) return empty().conditionJson
  const source = rule.condition ?? safeParse(rule.conditionJson)
  try {
    return JSON.stringify(source ?? {}, null, 2)
  } catch {
    return empty().conditionJson
  }
}

function safeParse(text?: string) {
  try {
    return text ? JSON.parse(text) : null
  } catch {
    return null
  }
}

function resetFromRule() {
  const rule = props.rule
  if (!rule) {
    Object.assign(form, empty())
    return
  }
  Object.assign(form, {
    ruleCode: rule.ruleCode || '',
    ruleName: rule.ruleName || '',
    standardCode: rule.standardCode || '',
    standardVersion: rule.standardVersion || props.defaultVersion || '2025',
    clauseNo: rule.clauseNo || '',
    categoryScope: rule.categoryScope || '',
    checkType: rule.checkType || 'COMBINE',
    measurementBasis: rule.measurementBasis || 'NONE',
    severity: rule.severity || 'WARN',
    actionLevel: rule.actionLevel || 'SHOULD_FIX',
    expectedDesc: rule.expectedDesc || '',
    humanText: rule.humanText || '',
    evidenceRef: rule.evidenceRef || '',
    enabled: rule.enabled !== 0,
    conditionJson: conditionOf(rule)
  })
}

watch(() => props.modelValue, (open) => {
  if (open) resetFromRule()
})

watch(() => props.rule, () => {
  if (props.modelValue) resetFromRule()
})

function formatJson() {
  const parsed = safeParse(form.conditionJson)
  if (!parsed) {
    ElMessage.warning('JSON 语法不合法，先修好再格式化')
    return
  }
  form.conditionJson = JSON.stringify(parsed, null, 2)
}

function resetCondition() {
  form.conditionJson = conditionOf(props.rule)
}

function insertExistsSample() {
  form.conditionJson = JSON.stringify({
    type: 'CONDITION',
    op: 'EXISTS',
    field: 'standard_no',
    note: '执行标准号必须标示'
  }, null, 2)
}

async function save() {
  if (!form.ruleCode.trim() || !form.ruleName.trim()) {
    ElMessage.warning('规则编号和名称不能为空')
    return
  }
  if (!safeParse(form.conditionJson)) {
    ElMessage.error('条件树不是合法 JSON')
    return
  }
  const payload = {
    ruleCode: form.ruleCode.trim().toUpperCase(),
    ruleName: form.ruleName.trim(),
    standardCode: form.standardCode.trim(),
    standardVersion: form.standardVersion,
    clauseNo: form.clauseNo.trim() || null,
    categoryScope: form.categoryScope.trim() || null,
    checkType: form.checkType,
    measurementBasis: form.measurementBasis,
    severity: form.severity,
    actionLevel: form.actionLevel,
    conditionJson: form.conditionJson,
    expectedDesc: form.expectedDesc.trim() || null,
    humanText: form.humanText.trim() || null,
    evidenceRef: form.evidenceRef.trim() || null,
    enabled: form.enabled
  }
  saving.value = true
  try {
    const saved: any = isEdit.value
      ? await api.updateRule(props.rule.ruleCode, props.rule.standardVersion || form.standardVersion, payload)
      : await api.createRule(payload)
    ElMessage.success(isEdit.value
      ? `已保存为 v${saved.version}，并绑定 ${saved.standardVersion} 版`
      : `已新增 ${saved.ruleCode} v1，并绑定 ${saved.standardVersion} 版`)
    emit('saved', saved)
    emit('update:modelValue', false)
  } catch {
    // 服务端校验错误由 http 拦截器提示
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.rule-form__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
}

.rule-form__actions {
  display: flex;
  gap: 8px;
  margin: -6px 0 14px;
}

.rule-form__advanced {
  margin-top: 4px;
  border-top: 1px solid var(--line);
  border-bottom: none;
}

.json-input :deep(textarea) {
  font-family: 'JetBrains Mono', monospace;
  font-size: 12px;
  line-height: 1.7;
  background: #0f1a1f;
  color: #cfe8e2;
}

@media (max-width: 900px) {
  .rule-form__grid {
    grid-template-columns: 1fr;
  }
}
</style>
