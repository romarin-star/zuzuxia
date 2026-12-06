<script setup>
/**
 * 独立左右分屏登录 / 注册页（/login、/register）。
 *
 * 左侧：租租侠品牌主视觉与核心价值主张；
 * 右侧：登录与注册切换表单。
 */
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import LoginForm from '@/components/LoginForm.vue'
import { useAuthModalStore } from '@/stores/authModal'
import brandHeroImg from '@/assets/promo/login-brand-hero.jpg'
import '@/styles/user-theme.css'

const route = useRoute()
const router = useRouter()
const authModal = useAuthModalStore()

const initialMode = computed(() => (route.query.mode === 'register' ? 'register' : 'login'))
const reason = computed(() => (typeof route.query.reason === 'string' ? route.query.reason : ''))

const brandHighlights = [
  { icon: 'Lock', title: '押金平台托管', desc: '验收完好原额退回钱包' },
  { icon: 'DocumentChecked', title: '电子合同留痕', desc: '支付生效自动发送双方' },
  { icon: 'Location', title: '同城验机交接', desc: '实名信用透明可查' }
]

function handleModeChange(nextMode) {
  const nextQuery = { ...route.query }
  if (nextMode === 'register') nextQuery.mode = 'register'
  else delete nextQuery.mode
  router.replace({ path: '/login', query: nextQuery })
}

function handleSuccess() {
  const raw = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  const target = raw.startsWith('/') && !raw.startsWith('//') && !raw.startsWith('/login') ? raw : ''
  if (target) {
    authModal.close()
    router.replace(target)
    return
  }
  if (authModal.completeLogin(router)) return
  router.replace('/')
}
</script>

<template>
  <div class="login-page">
    <!-- 左侧：品牌主视觉分屏 -->
    <section class="login-brand-pane" aria-label="租租侠品牌介绍">
      <div class="brand-canvas">
        <img :src="brandHeroImg" alt="租租侠同城闲置好物实拍陈列" class="brand-hero-img" />
        <div class="brand-scrim-top" aria-hidden="true" />
        <div class="brand-scrim-bottom" aria-hidden="true" />

        <!-- 左上角品牌标识 -->
        <div class="brand-top-bar">
          <router-link to="/" class="brand-logo-link">
            <span class="brand-logo-badge">
              <img src="/logo-192.png" alt="" width="24" height="24" />
            </span>
            <span class="brand-logo-name">租租侠</span>
            <span class="brand-logo-tag">同城闲置按天租</span>
          </router-link>
        </div>

        <!-- 左下角品牌叙事 + 核心卖点 -->
        <div class="brand-story">
          <p class="brand-kicker">SHARE MORE · OWN LESS</p>
          <h2 class="brand-headline">
            想用的好物，<br />
            按天租，不必买。
          </h2>
          <p class="brand-desc">
            连接身边闲置的摄影器材、露营装备、影音设备与数码配件，让高单价好物触手可及，也让闲置轻松生金。
          </p>

          <div class="brand-pillars">
            <div v-for="item in brandHighlights" :key="item.title" class="brand-pillar">
              <span class="brand-pillar-icon">
                <el-icon :size="15"><component :is="item.icon" /></el-icon>
              </span>
              <div class="brand-pillar-copy">
                <strong>{{ item.title }}</strong>
                <span>{{ item.desc }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- 右侧：登录注册表单分屏 -->
    <section class="login-form-pane">
      <header class="form-top-nav">
        <router-link to="/" class="back-home-link">
          <el-icon :size="14"><ArrowLeft /></el-icon>
          <span>返回物品大厅</span>
        </router-link>
        <router-link to="/help/about" class="help-link">了解平台规则</router-link>
      </header>

      <div class="form-stage">
        <div class="form-box">
          <!-- 移动端紧凑品牌条（桌面端左侧已展示） -->
          <router-link to="/" class="mobile-brand">
            <img src="/logo-192.png" alt="" width="30" height="30" />
            <strong>租租侠</strong>
            <span>同城闲置租赁平台</span>
          </router-link>

          <LoginForm
            :initial-mode="initialMode"
            :reason="reason"
            hide-brand
            @mode-change="handleModeChange"
            @success="handleSuccess"
          />
        </div>
      </div>

      <footer class="form-foot-note">
        <span>登录或注册即表示同意</span>
        <router-link to="/help/terms">用户协议</router-link>
        <span>与</span>
        <router-link to="/help/privacy">隐私说明</router-link>
      </footer>
    </section>
  </div>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  display: grid;
  grid-template-columns: minmax(0, 1.08fr) minmax(0, 0.92fr);
  background: #ffffff;
  font-family: var(--font-ui, 'Inter', 'PingFang SC', system-ui, sans-serif);
}

/* ── 左侧品牌分屏 ── */
.login-brand-pane {
  padding: 18px 0 18px 18px;
  display: flex;
  min-height: 100vh;
}

.brand-canvas {
  position: relative;
  flex: 1;
  border-radius: 26px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  background: #f5efe7;
  box-shadow: 0 20px 56px -28px rgba(24, 24, 27, 0.32);
}

.brand-hero-img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: center 36%;
  user-select: none;
  animation: zzx-soft-zoom 1.15s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)) both;
  transition: transform 0.9s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1));
}

.brand-canvas:hover .brand-hero-img {
  transform: scale(1.028);
}

.brand-scrim-top {
  position: absolute;
  inset: 0 0 auto 0;
  height: 150px;
  background: linear-gradient(
    180deg,
    rgba(255, 252, 248, 0.84) 0%,
    rgba(255, 252, 248, 0.36) 56%,
    transparent 100%
  );
  pointer-events: none;
}

.brand-scrim-bottom {
  position: absolute;
  inset: auto 0 0 0;
  height: 64%;
  background: linear-gradient(
    0deg,
    rgba(18, 14, 13, 0.92) 0%,
    rgba(18, 14, 13, 0.72) 48%,
    rgba(18, 14, 13, 0.28) 76%,
    transparent 100%
  );
  pointer-events: none;
}

.brand-top-bar {
  position: relative;
  z-index: 2;
  padding: 28px 32px;
}

.brand-logo-link {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  padding: 7px 14px 7px 8px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.84);
  backdrop-filter: blur(12px);
  border: 1px solid rgba(255, 255, 255, 0.72);
  box-shadow: 0 6px 20px -8px rgba(0, 0, 0, 0.14);
  text-decoration: none;
  animation: zzx-fade-up 0.55s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)) both;
  transition: transform 0.2s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)), background-color 0.2s ease;
}

.brand-logo-link:hover {
  transform: translateY(-2px);
  background: rgba(255, 255, 255, 0.96);
}

.brand-logo-badge {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: #fff0f4;
  display: grid;
  place-items: center;
  flex: none;
}

.brand-logo-name {
  font-family: var(--font-display, inherit);
  font-size: 17px;
  font-weight: 900;
  letter-spacing: -0.03em;
  color: #1d1d1d;
}

.brand-logo-tag {
  padding-left: 8px;
  border-left: 1px solid rgba(0, 0, 0, 0.12);
  font-size: 12px;
  font-weight: 600;
  color: #595959;
}

.brand-story {
  position: relative;
  z-index: 2;
  padding: 32px 36px 34px;
  color: #ffffff;
}

.brand-kicker {
  margin: 0 0 10px;
  font-size: 11px;
  font-weight: 800;
  letter-spacing: 0.18em;
  color: #ff9ab5;
  text-shadow: 0 1px 10px rgba(0, 0, 0, 0.45);
  animation: zzx-fade-up 0.55s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)) 0.08s both;
}

.brand-headline {
  margin: 0 0 12px;
  font-family: var(--font-display, inherit);
  font-size: clamp(28px, 2.7vw, 38px);
  font-weight: 900;
  letter-spacing: -0.03em;
  line-height: 1.22;
  color: #ffffff;
  text-shadow: 0 2px 16px rgba(0, 0, 0, 0.36);
  animation: zzx-fade-up 0.6s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)) 0.14s both;
}

.brand-desc {
  margin: 0 0 22px;
  max-width: 490px;
  font-size: 14px;
  line-height: 1.7;
  color: rgba(255, 255, 255, 0.84);
  animation: zzx-fade-up 0.6s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)) 0.2s both;
}

.brand-pillars {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.brand-pillar {
  display: flex;
  align-items: flex-start;
  gap: 9px;
  padding: 11px 12px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.11);
  backdrop-filter: blur(12px);
  border: 1px solid rgba(255, 255, 255, 0.18);
  animation: zzx-fade-up 0.6s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)) both;
  transition: transform 0.24s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)), background-color 0.2s ease, border-color 0.2s ease;
}

.brand-pillar:nth-child(1) { animation-delay: 0.26s; }
.brand-pillar:nth-child(2) { animation-delay: 0.33s; }
.brand-pillar:nth-child(3) { animation-delay: 0.4s; }

.brand-pillar:hover {
  transform: translateY(-3px);
  background: rgba(255, 255, 255, 0.18);
  border-color: rgba(255, 255, 255, 0.34);
}

.brand-pillar-icon {
  width: 28px;
  height: 28px;
  border-radius: 9px;
  background: rgba(254, 18, 81, 0.86);
  color: #ffffff;
  display: grid;
  place-items: center;
  flex: none;
}

.brand-pillar-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.brand-pillar-copy strong {
  font-size: 12.5px;
  font-weight: 700;
  color: #ffffff;
  line-height: 1.3;
}

.brand-pillar-copy span {
  font-size: 11px;
  color: rgba(255, 255, 255, 0.76);
  line-height: 1.4;
}

/* ── 右侧表单分屏 ── */
.login-form-pane {
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  padding: 24px 40px 26px;
  background: #ffffff;
}

.form-top-nav {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.back-home-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 14px 0 10px;
  border-radius: 999px;
  background: var(--surface, #f7f7f7);
  color: var(--ink, #333);
  font-size: 13px;
  font-weight: 600;
  text-decoration: none;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.back-home-link:hover {
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
}

.help-link {
  font-size: 13px;
  font-weight: 600;
  color: var(--subtle, #6f6f6f);
  text-decoration: none;
  transition: color 0.15s ease;
}

.help-link:hover {
  color: var(--brand, #fe1251);
}

.form-stage {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 28px 0;
}

.form-box {
  width: 100%;
  max-width: 416px;
  animation: zzx-fade-up 0.55s var(--ease-spring, cubic-bezier(0.22, 1, 0.36, 1)) 0.1s both;
}

.mobile-brand {
  display: none;
  align-items: center;
  gap: 10px;
  margin-bottom: 22px;
  text-decoration: none;
}

.mobile-brand strong {
  font-family: var(--font-display, inherit);
  font-size: 20px;
  font-weight: 900;
  letter-spacing: -0.03em;
  color: var(--ink-strong, #1d1d1d);
}

.mobile-brand span {
  font-size: 12px;
  color: var(--subtle, #7a7a7a);
}

.form-foot-note {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--subtle, #7a7a82);
}

.form-foot-note a {
  color: var(--ink, #333);
  font-weight: 600;
  text-decoration: underline;
  text-underline-offset: 2px;
}

.form-foot-note a:hover {
  color: var(--brand, #fe1251);
}

@media (max-width: 1120px) {
  .login-page {
    grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  }
  .brand-top-bar {
    padding: 22px 24px;
  }
  .brand-story {
    padding: 24px 26px 26px;
  }
  .brand-pillars {
    grid-template-columns: 1fr;
  }
  .login-form-pane {
    padding: 22px 28px 24px;
  }
}

@media (max-width: 760px) {
  .login-page {
    grid-template-columns: 1fr;
  }
  .login-brand-pane {
    display: none;
  }
  .login-form-pane {
    padding: 20px 22px 24px;
  }
  .mobile-brand {
    display: inline-flex;
  }
}
</style>
