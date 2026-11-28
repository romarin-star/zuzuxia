<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { register as registerApi } from '@/api/auth'
import '@/styles/user-theme.css'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const mode = ref('login') // login | register
const loading = ref(false)
const formRef = ref()

const form = reactive({
  username: '',
  password: '',
  nickname: '',
  phone: ''
})

const rules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 4, max: 50, message: '用户名长度 4-50 位', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 32, message: '密码长度 6-32 位', trigger: 'blur' }
  ]
}

async function handleSubmit() {
  try {
    await formRef.value.validate()
  } catch {
    return
  }

  loading.value = true
  try {
    if (mode.value === 'login') {
      await userStore.login({ username: form.username, password: form.password })
      ElMessage.success('登录成功')
      router.push(route.query.redirect || '/')
    } else {
      await registerApi({
        username: form.username,
        password: form.password,
        nickname: form.nickname || form.username,
        phone: form.phone
      })
      ElMessage.success('注册成功，请登录')
      mode.value = 'login'
    }
  } catch {
    // 错误提示已由 axios 响应拦截器统一处理
  } finally {
    loading.value = false
  }
}

function switchMode() {
  mode.value = mode.value === 'login' ? 'register' : 'login'
  formRef.value?.clearValidate()
}
</script>

<template>
  <div class="login-page">
    <el-card class="login-card" shadow="never">
      <div class="brand">
        <div class="brand-ring">
          <svg viewBox="0 0 40 40" width="38" height="38" fill="none" aria-hidden="true">
            <path d="M30.5 12.4A12.6 12.6 0 0 0 8.4 18.6" stroke="#fe1251" stroke-width="5.4" stroke-linecap="round" />
            <path d="M9.5 27.6a12.6 12.6 0 0 0 22.1-6.2" stroke="#fe1251" stroke-width="5.4" stroke-linecap="round" />
            <circle cx="31.6" cy="17.4" r="2.9" fill="#fe1251" />
          </svg>
        </div>
        <div>
          <div class="brand-title">租租侠</div>
          <div class="brand-sub">闲置物品租赁平台</div>
        </div>
      </div>

      <h2 class="login-heading">{{ mode === 'login' ? '欢迎回来' : '创建账号' }}</h2>
      <p class="login-subtitle">{{ mode === 'login' ? '登录你的账号，继续探索好物。' : '注册成为租租侠用户，开始你的共享旅程。' }}</p>

      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-position="top"
        size="large"
        @submit.prevent="handleSubmit"
      >
        <el-form-item label="用户名" prop="username">
          <el-input v-model="form.username" placeholder="请输入用户名" clearable>
            <template #prefix><el-icon><User /></el-icon></template>
          </el-input>
        </el-form-item>

        <el-form-item label="密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            placeholder="请输入密码"
            show-password
            @keyup.enter="handleSubmit"
          >
            <template #prefix><el-icon><Lock /></el-icon></template>
          </el-input>
        </el-form-item>

        <template v-if="mode === 'register'">
          <el-form-item label="昵称">
            <el-input v-model="form.nickname" placeholder="不填则默认与用户名相同" clearable />
          </el-form-item>
          <el-form-item label="手机号">
            <el-input v-model="form.phone" placeholder="选填" clearable />
          </el-form-item>
        </template>

        <el-button
          type="primary"
          size="large"
          class="submit-btn"
          :loading="loading"
          @click="handleSubmit"
        >
          {{ mode === 'login' ? '登 录' : '注 册' }}
        </el-button>
      </el-form>

      <div class="switch">
        <el-link type="primary" underline="never" @click="switchMode">
          {{ mode === 'login' ? '还没有账号？去注册' : '已有账号？去登录' }}
        </el-link>
      </div>

      <el-alert type="info" :closable="false" class="demo-tip">
        <div>演示账号（需先导入 docs/db/data.sql）：</div>
        <div>管理员 <code>admin / admin123</code></div>
        <div>普通用户 <code>demo01 / 123456</code></div>
      </el-alert>
    </el-card>
  </div>
</template>

<style scoped>
.login-page {
  font-family: var(--font-ui, inherit);
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--grover-surface-alt, #f7f7f7);
  padding: 20px;
}

.login-card {
  width: 100%;
  max-width: 420px;
  border-radius: 22px;
  border-color: var(--grover-border, #e7e7e7);
  padding: 8px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 28px;
}

.brand-ring {
  display: flex;
  align-items: center;
  justify-content: center;
}

.brand-title {
  font-family: var(--font-display, inherit);
  font-size: 21px;
  font-weight: 900;
  letter-spacing: -0.04em;
  color: var(--grover-ink, #282828);
}

.brand-sub {
  font-size: 12px;
  color: var(--grover-subtle, #8a8a8a);
}

.login-heading {
  font-family: var(--font-display, inherit);
  font-size: 26px;
  font-weight: 900;
  letter-spacing: -0.035em;
  color: var(--grover-ink, #282828);
  margin: 0 0 6px;
  letter-spacing: -0.02em;
}

.login-subtitle {
  font-size: 14px;
  color: var(--grover-muted, #545454);
  margin: 0 0 24px;
}

.submit-btn {
  width: 100%;
  margin-top: 4px;
  font-size: 16px;
  height: 44px;
}

.switch {
  text-align: center;
  margin-top: 16px;
}

.demo-tip {
  margin-top: 20px;
  font-size: 12px;
  border-radius: 12px;
}

code {
  background: rgba(0, 0, 0, 0.05);
  padding: 2px 6px;
  border-radius: 4px;
  font-size: 12px;
}
</style>
