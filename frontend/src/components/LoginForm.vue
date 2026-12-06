<script setup>
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { register as registerApi } from '@/api/auth'

const props = defineProps({
  initialMode: {
    type: String,
    default: 'login'
  },
  reason: {
    type: String,
    default: ''
  },
  hideBrand: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits(['success', 'mode-change'])

const userStore = useUserStore()

const mode = ref(props.initialMode === 'register' ? 'register' : 'login')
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
  ],
  phone: [
    {
      validator: (_rule, value, callback) => {
        if (mode.value !== 'register') return callback()
        const v = (value || '').trim()
        if (!v) return callback(new Error('请输入手机号'))
        if (!/^\d{11}$/.test(v)) return callback(new Error('手机号必须为 11 位数字'))
        callback()
      },
      trigger: ['blur', 'change']
    }
  ]
}

watch(
  () => props.initialMode,
  (val) => {
    const next = val === 'register' ? 'register' : 'login'
    if (mode.value !== next) {
      mode.value = next
      formRef.value?.clearValidate()
    }
  }
)

function setMode(next) {
  if (mode.value === next) return
  mode.value = next
  formRef.value?.clearValidate()
  emit('mode-change', next)
}

async function handleSubmit() {
  if (loading.value) return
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
      emit('success')
    } else {
      await registerApi({
        username: form.username,
        password: form.password,
        nickname: form.nickname || form.username,
        phone: form.phone.trim()
      })
      ElMessage.success('注册成功，请登录')
      setMode('login')
    }
  } catch {
    // 错误提示已由 axios 响应拦截器统一处理
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-form">
    <div v-if="!hideBrand" class="brand">
      <div class="brand-ring">
        <img src="/logo-192.png" width="38" height="38" alt="" />
      </div>
      <div>
        <div class="brand-title">租租侠</div>
        <div class="brand-sub">闲置物品租赁平台</div>
      </div>
    </div>

    <!-- 登录 / 注册切换胶囊 -->
    <div class="auth-tabs" role="tablist" aria-label="登录或注册">
      <span
        class="auth-tab-slider"
        :class="{ 'is-register': mode === 'register' }"
        aria-hidden="true"
      />
      <button
        type="button"
        role="tab"
        class="auth-tab-btn"
        :class="{ 'is-active': mode === 'login' }"
        :aria-selected="mode === 'login'"
        @click="setMode('login')"
      >
        账号登录
      </button>
      <button
        type="button"
        role="tab"
        class="auth-tab-btn"
        :class="{ 'is-active': mode === 'register' }"
        :aria-selected="mode === 'register'"
        @click="setMode('register')"
      >
        免费注册
      </button>
    </div>

    <div v-if="reason" class="auth-reason" role="status">
      <el-icon class="auth-reason-icon"><InfoFilled /></el-icon>
      <span>{{ reason }}</span>
    </div>

    <Transition name="auth-copy-fade" mode="out-in">
      <div :key="mode" class="auth-copy-block">
        <h1 class="login-heading">{{ mode === 'login' ? '欢迎回到租租侠' : '创建你的租租侠账号' }}</h1>
        <p class="login-subtitle">
          {{ mode === 'login' ? '登录账号，继续探索同城好物或管理你的租赁订单。' : '1 分钟完成注册，按天租好物，也让闲置轻松生金。' }}
        </p>
      </div>
    </Transition>

    <el-form
      ref="formRef"
      :model="form"
      :rules="rules"
      label-position="top"
      size="large"
      class="auth-el-form"
      @submit.prevent="handleSubmit"
    >
      <el-form-item label="用户名" prop="username">
        <el-input
          v-model="form.username"
          placeholder="请输入 4–50 位用户名"
          clearable
          autocomplete="username"
          @keyup.enter="handleSubmit"
        >
          <template #prefix><el-icon><User /></el-icon></template>
        </el-input>
      </el-form-item>

      <el-form-item label="密码" prop="password">
        <el-input
          v-model="form.password"
          type="password"
          placeholder="请输入 6–32 位密码"
          show-password
          :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
          @keyup.enter="handleSubmit"
        >
          <template #prefix><el-icon><Lock /></el-icon></template>
        </el-input>
      </el-form-item>

      <div class="auth-reg-collapse" :class="{ 'is-open': mode === 'register' }" :aria-hidden="mode !== 'register'">
        <div class="auth-reg-collapse-inner">
          <div class="auth-reg-row">
            <el-form-item label="昵称">
              <el-input
                v-model="form.nickname"
                :tabindex="mode === 'register' ? 0 : -1"
                placeholder="不填默认同用户名"
                clearable
                @keyup.enter="handleSubmit"
              />
            </el-form-item>
            <el-form-item label="手机号" prop="phone" :required="mode === 'register'">
              <el-input
                v-model="form.phone"
                :tabindex="mode === 'register' ? 0 : -1"
                maxlength="11"
                inputmode="numeric"
                placeholder="请输入 11 位手机号"
                clearable
                @keyup.enter="handleSubmit"
              />
            </el-form-item>
          </div>
        </div>
      </div>

      <el-button
        type="primary"
        size="large"
        class="submit-btn"
        :loading="loading"
        @click="handleSubmit"
      >
        {{ mode === 'login' ? '立即登录' : '注册并开始使用' }}
      </el-button>
    </el-form>
  </div>
</template>

<style scoped>
.brand {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 22px;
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
  color: var(--ink-strong, #1d1d1d);
}

.brand-sub {
  font-size: 12px;
  color: var(--subtle, #7a7a7a);
}

.auth-tabs {
  position: relative;
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  padding: 4px;
  margin-bottom: 24px;
  border-radius: 999px;
  background: var(--surface, #f5f5f6);
  border: 1px solid var(--line, #efefef);
}

.auth-tab-slider {
  position: absolute;
  top: 4px;
  left: 4px;
  width: calc(50% - 4px);
  height: calc(100% - 8px);
  border-radius: 999px;
  background: #ffffff;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.08);
  transition: transform 0.28s cubic-bezier(0.22, 1, 0.36, 1);
  pointer-events: none;
}

.auth-tab-slider.is-register {
  transform: translateX(100%);
}

.auth-tab-btn {
  position: relative;
  z-index: 1;
  height: 36px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  font: inherit;
  font-size: 13.5px;
  font-weight: 700;
  color: var(--muted, #666);
  cursor: pointer;
  transition: color 0.18s ease;
}

.auth-tab-btn.is-active {
  color: var(--ink-strong, #1d1d1d);
}

.auth-reason {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 14px;
  margin-bottom: 18px;
  border-radius: 12px;
  background: var(--brand-soft, #fff0f4);
  border: 1px solid var(--brand-line, #ffd3de);
  color: var(--brand-deep, #cf0d40);
  font-size: 13px;
  font-weight: 600;
  line-height: 1.5;
}

.auth-reason-icon {
  flex: none;
  font-size: 16px;
}

.login-heading {
  font-family: var(--font-display, inherit);
  font-size: 28px;
  font-weight: 900;
  letter-spacing: -0.03em;
  color: var(--ink-strong, #1d1d1d);
  margin: 0 0 8px;
  line-height: 1.22;
}

.login-subtitle {
  font-size: 14px;
  line-height: 1.6;
  color: var(--muted, #636369);
  margin: 0 0 24px;
}

.auth-el-form :deep(.el-form-item) {
  margin-bottom: 18px;
}

.auth-el-form :deep(.el-form-item__label) {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink, #333);
  padding-bottom: 6px;
}

.auth-el-form :deep(.el-input__wrapper) {
  border-radius: 12px;
  padding-inline: 14px;
  box-shadow: 0 0 0 1px var(--line-strong, #e2e2e6) inset;
  background: #fafafa;
  transition: background-color 0.16s ease, box-shadow 0.16s ease;
}

.auth-el-form :deep(.el-input__wrapper:hover) {
  background: #ffffff;
  box-shadow: 0 0 0 1px #cfcfd6 inset;
}

.auth-el-form :deep(.el-input__wrapper.is-focus) {
  background: #ffffff;
  box-shadow: 0 0 0 1.5px var(--brand, #fe1251) inset, 0 0 0 4px rgba(254, 18, 81, 0.1);
}

.auth-copy-fade-enter-active,
.auth-copy-fade-leave-active {
  transition: opacity 0.2s cubic-bezier(0.22, 1, 0.36, 1), transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
}

.auth-copy-fade-enter-from {
  opacity: 0;
  transform: translateY(6px);
}

.auth-copy-fade-leave-to {
  opacity: 0;
  transform: translateY(-4px);
}

.auth-reg-collapse {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition:
    grid-template-rows 0.32s cubic-bezier(0.22, 1, 0.36, 1),
    opacity 0.24s ease;
}

.auth-reg-collapse.is-open {
  grid-template-rows: 1fr;
  opacity: 1;
}

.auth-reg-collapse-inner {
  overflow: hidden;
}

.auth-reg-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.submit-btn {
  width: 100%;
  margin-top: 6px;
  font-size: 15.5px;
  font-weight: 700;
  height: 46px;
  border-radius: 999px;
  box-shadow: 0 10px 24px -10px rgba(254, 18, 81, 0.55);
  transition: transform 0.18s cubic-bezier(0.22, 1, 0.36, 1), box-shadow 0.18s ease, background-color 0.18s ease;
}

.submit-btn:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: 0 14px 28px -10px rgba(254, 18, 81, 0.62);
}

.submit-btn:active:not(:disabled) {
  transform: translateY(0) scale(0.985);
}

@media (max-width: 520px) {
  .auth-reg-row {
    grid-template-columns: 1fr;
  }
}
</style>
