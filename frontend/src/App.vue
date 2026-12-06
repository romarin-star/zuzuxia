<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import { backendDown, probeBackend } from '@/utils/backendHealth'

const checking = ref(false)

async function retry() {
  checking.value = true
  try {
    // 后端回来了就整页重载，把第一次没加载出来的数据补上
    if (await probeBackend()) window.location.reload()
  } finally {
    checking.value = false
  }
}

// 后端恢复后自动收起提示
let timer = null
onMounted(() => {
  timer = setInterval(() => {
    if (backendDown.value) probeBackend()
  }, 8000)
})
onUnmounted(() => clearInterval(timer))
</script>

<template>
  <router-view v-slot="{ Component, route }">
    <Transition name="app-fade" mode="out-in">
      <component
        :is="Component"
        :key="route.path.startsWith('/admin') ? 'admin' : route.path === '/login' ? 'login' : 'user'"
      />
    </Transition>
  </router-view>

  <transition name="down-fade">
    <div v-if="backendDown" class="backend-down" role="status">
      <span class="dot" aria-hidden="true" />
      <span class="copy">
        <strong>服务暂不可用</strong>
        <span>暂时无法连接到服务器，请确认服务正常运行后点击右侧重试。</span>
      </span>
      <button type="button" :disabled="checking" @click="retry">
        {{ checking ? '检测中…' : '重试' }}
      </button>
    </div>
  </transition>
</template>

<style scoped>
.backend-down {
  position: fixed;
  left: 50%;
  bottom: 20px;
  z-index: 3000;
  display: flex;
  align-items: center;
  gap: 12px;
  max-width: min(720px, calc(100vw - 32px));
  padding: 12px 14px 12px 16px;
  border-radius: 14px;
  background: #2b2b2b;
  color: #fff;
  box-shadow: 0 12px 32px rgba(0, 0, 0, 0.22);
  transform: translateX(-50%);
}

.dot {
  width: 8px;
  height: 8px;
  flex: none;
  border-radius: 50%;
  background: #fe1251;
  animation: down-pulse 1.6s ease-in-out infinite;
}

@keyframes down-pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.35; }
}

.copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 12.5px;
  line-height: 1.5;
  color: rgba(255, 255, 255, 0.72);
}

.copy strong {
  font-size: 13.5px;
  font-weight: 700;
  color: #fff;
}

.backend-down button {
  flex: none;
  height: 32px;
  padding: 0 16px;
  border: 1.5px solid rgba(255, 255, 255, 0.4);
  border-radius: 999px;
  background: transparent;
  color: #fff;
  font-family: inherit;
  font-size: 12.5px;
  font-weight: 700;
  cursor: pointer;
  transition: background-color 0.16s ease, border-color 0.16s ease;
}

.backend-down button:hover:not(:disabled) {
  background: #fe1251;
  border-color: #fe1251;
}

.backend-down button:disabled {
  opacity: 0.6;
  cursor: default;
}

.down-fade-enter-active,
.down-fade-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}

.down-fade-enter-from,
.down-fade-leave-to {
  opacity: 0;
  transform: translate(-50%, 8px);
}

@media (prefers-reduced-motion: reduce) {
  .dot { animation: none; }
}
</style>
