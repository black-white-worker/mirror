<template>
  <div class="login-page">
    <section class="login-brand">
      <div class="login-brand__mark">
        <div class="brand-symbol brand-symbol--large">
          <el-icon :size="26"><Aim /></el-icon>
        </div>
        <div>
          <div class="login-brand__name">标镜</div>
          <div class="login-brand__sub">Label audit workspace</div>
        </div>
      </div>

      <h1 class="login-brand__title">一张标签，两版标准，<br />一次说清哪里要改。</h1>
      <p class="login-brand__desc">
        把 GB 7718 与 GB 28050 拆成可执行规则，同一张标签分别按 2011 与 2025 两版判定，
        给出逐条结论、条款依据与整改建议；再按 2027-03-16 实施日倒推禁售日，落到 SKU、包材与库存台账。
      </p>

      <ul class="login-brand__points">
        <li><span>01</span>识别只进入口，判定归规则引擎，结论可解释、可追溯</li>
        <li><span>02</span>结论分已通过、不一致、需核实、信息不足四态，不硬判</li>
        <li><span>03</span>每次核对留一条会话快照，历史结论不被后续重算覆盖</li>
      </ul>

      <p class="login-brand__notice">仅辅助核对，不构成合规认定；以标准正式文本与监管结论为准。</p>
    </section>

    <section class="login-panel">
      <div class="login-card">
        <div class="login-card__head">
          <span class="bj-kicker">SIGN IN</span>
          <h2>登录工作台</h2>
          <p>账号用于隔离你的标签、核对会话与台账视图。</p>
        </div>

        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
          <el-form-item label="账号" prop="username">
            <el-input v-model="form.username" size="large" placeholder="请输入账号" autocomplete="username" />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input
              v-model="form.password"
              size="large"
              type="password"
              show-password
              placeholder="请输入密码"
              autocomplete="current-password"
              @keyup.enter="submit"
            />
          </el-form-item>
          <el-button class="login-submit" type="primary" size="large" :loading="loading" @click="submit">
            进入工作台
          </el-button>
        </el-form>

        <div class="login-hint">
          <span>首次启动自动创建演示账号</span>
          <code>admin / admin123</code>
          <span>生产部署请用环境变量覆盖</span>
        </div>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Aim } from '@element-plus/icons-vue'
import { api } from '../api'
import { setAuth } from '../store/auth'

const router = useRouter()
const route = useRoute()
const formRef = ref<FormInstance>()
const loading = ref(false)

const form = reactive({ username: '', password: '' })

const rules: FormRules = {
  username: [{ required: true, message: '请输入账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

async function submit() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    const result: any = await api.login(form.username.trim(), form.password)
    setAuth(result.token, result.user)
    ElMessage.success('已登录')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/check'
    router.replace(redirect)
  } catch (e: any) {
    ElMessage.error(e?.message || '登录失败，请检查账号密码或 Redis 是否已启动')
  } finally {
    loading.value = false
  }
}
</script>
