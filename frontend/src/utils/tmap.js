/**
 * 腾讯地图 GL JS 加载器。
 *
 * 合规约定：只用腾讯位置服务，坐标走 GCJ-02。
 * - 默认模式：不写 key，SDK 请求走 WorkBuddy 运行时代理（__WB_HTTP_PORT__ / __WB_TMAP_SECRET__ 由运行时代换）
 * - 自带密钥：在 .env 里配 VITE_TMAP_KEY，走非默认模式
 */
const SRC = 'https://map.qq.com/api/gljs?v=1.exp&libraries=service'

let loading = null

export function tmapKey() {
  return (import.meta.env.VITE_TMAP_KEY || '').trim()
}

/** 是否需要用户自行配置密钥（无 key 且不在 WorkBuddy 预览代理下） */
export function needsKey() {
  return !tmapKey() && !window.__WB_TMAP_PROXY_READY__
}

export function loadTMap() {
  if (window.TMap) return Promise.resolve(window.TMap)
  if (loading) return loading

  const key = tmapKey()
  if (key) {
    // 非默认场景：自带密钥
    loading = inject(key ? `${SRC}&key=${key}` : SRC)
  } else {
    // 默认场景：代理模式，前端不出现任何密钥
    window._TMapSecurityConfig = {
      serviceHost: 'http://127.0.0.1:__WB_HTTP_PORT__/_TMapService/_wbt/__WB_TMAP_SECRET__'
    }
    loading = inject(SRC)
  }
  return loading
}

function inject(src) {
  return new Promise((resolve, reject) => {
    const el = document.createElement('script')
    el.src = src
    el.async = true
    el.onload = () => (window.TMap ? resolve(window.TMap) : reject(new Error('SDK 已加载但未暴露 TMap')))
    el.onerror = () => reject(new Error('地图 SDK 加载失败（检查网络或密钥配置）'))
    document.head.appendChild(el)
  })
}

/** 西昌市中心（GCJ-02） */
export const XICHANG = { latitude: 27.894, longitude: 102.2643 }
