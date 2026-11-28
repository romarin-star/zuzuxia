import { ref } from 'vue'

/**
 * 后端可达性状态。
 *
 * 单独成模块、不依赖 axios 与 router：App.vue 需要读它，
 * 若从 api/request 引入会形成 App → request → router → 页面 → request 的循环依赖。
 */
export const backendDown = ref(false)

/** 探活：命中一次就认为后端恢复 */
export async function probeBackend() {
  try {
    const res = await fetch('/api/categories', { headers: { accept: 'application/json' } })
    backendDown.value = !res.ok
    return res.ok
  } catch {
    backendDown.value = true
    return false
  }
}
