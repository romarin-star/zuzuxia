<script setup>
/**
 * 取件点小地图（类美团）：地图可点，右下角「导航」直接调起地图 App。
 *
 * 合规：只用腾讯位置服务 + GCJ-02 坐标；未配置 VITE_TMAP_KEY 时退化为
 * 占位图，但「导航」按钮始终可用（走高德/百度的 URI 接口，无需密钥）。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { loadTMap, needsKey } from '@/utils/tmap'
import { currentGcjPosition, isMobileUA } from '@/utils/geo'

const props = defineProps({
  latitude: { type: [Number, String], default: null },
  longitude: { type: [Number, String], default: null },
  name: { type: String, default: '' },
  height: { type: Number, default: 190 }
})

const hasCoord = computed(
  () =>
    props.latitude !== null &&
    props.latitude !== '' &&
    props.longitude !== null &&
    props.longitude !== '' &&
    Number.isFinite(Number(props.latitude)) &&
    Number.isFinite(Number(props.longitude))
)
const lat = computed(() => Number(props.latitude))
const lng = computed(() => Number(props.longitude))
const fmt = (v) => (v == null || !Number.isFinite(Number(v)) ? '—' : Number(v).toFixed(6))
const coordText = computed(() => `${fmt(lat.value)}, ${fmt(lng.value)}`)

const mapEl = ref(null)
const status = ref('')
let map = null
let marker = null
let disposed = false

const encodedName = computed(() => encodeURIComponent(props.name || '取件点'))
const tmapKey = (import.meta.env.VITE_TMAP_KEY || '').trim()

/**
 * 三家地图的导航入口（实测结论）：
 * - 高德：网页/App 都能直接出路线，无需起点
 * - 腾讯：网页版必须带起点坐标，否则只落一个点；App 的 routeplan 可以自己定位
 * - 百度：网页版不认 URL 参数（永远空白），只有 App 的 URI 可用
 */
const providers = computed(() => ({
  tencent: { label: '腾讯地图', desktop: !!tmapKey, mobile: true },
  amap: { label: '高德地图', desktop: true, mobile: true },
  baidu: { label: '百度地图', desktop: false, mobile: true }
}))

function readPref() {
  try {
    return localStorage.getItem('zzx.nav.provider') || ''
  } catch {
    return ''
  }
}

function savePref(cmd) {
  try {
    localStorage.setItem('zzx.nav.provider', cmd)
  } catch {}
}

const pref = ref(readPref() || (tmapKey ? 'tencent' : 'amap'))
const mobile = isMobileUA()
/** 桌面端只有能真正出路线的那几家可选 */
const usable = (key) => !!providers.value[key]?.[mobile ? 'mobile' : 'desktop']
const currentProvider = computed(() => (usable(pref.value) ? pref.value : 'amap'))
const navLabel = computed(() => `${(providers.value[currentProvider.value]?.label || '地图').replace('地图', '')}导航`)

function webUrl(key, origin) {
  if (key === 'tencent' && origin) {
    // 腾讯网页版：起点必须是具体坐标，否则不规划路线
    return `https://apis.map.qq.com/uri/v1/routeplan?type=drive&from=${encodeURIComponent('我的位置')}&fromcoord=${origin.lat},${origin.lng}&to=${encodedName.value}&tocoord=${lat.value},${lng.value}&policy=REAL_TRAFFIC&referer=${tmapKey}`
  }
  if (key === 'amap') {
    return `https://uri.amap.com/navigation?to=${lng.value},${lat.value},${encodedName.value}&mode=car&callnative=1&src=zuzuxia&coordinate=gaode`
  }
  return null
}

function appUrl(key) {
  if (key === 'tencent') return `qqmap://map/routeplan?type=drive&to=${encodedName.value}&tocoord=${lat.value},${lng.value}&referer=${tmapKey}`
  if (key === 'baidu') return `baidumap://map/direction?destination=latlng:${lat.value},${lng.value}|name=${encodedName.value}&coord_type=gcj02&mode=driving&src=webapp.zuzuxia`
  return `https://uri.amap.com/navigation?to=${lng.value},${lat.value},${encodedName.value}&mode=car&callnative=1&src=zuzuxia&coordinate=gaode`
}

async function navTo(key) {
  if (!hasCoord.value) return
  if (!usable(key)) {
    ElMessage.warning(`${providers.value[key].label}网页版不支持直接规划路线，已改用高德`)
    key = 'amap'
  }
  if (mobile) {
    window.location.href = appUrl(key)
    return
  }
  const origin = key === 'tencent' ? await currentGcjPosition() : null
  if (key === 'tencent' && !origin) {
    ElMessage.info('腾讯地图网页版需要起点位置，浏览器未给定位，已改用高德')
    key = 'amap'
  }
  const url = webUrl(key, origin)
  if (!url) {
    ElMessage.warning('这条路线打不开，请稍后重试')
    return
  }
  window.open(url, '_blank', 'noopener,noreferrer')
  ElMessage.success(`已用${providers.value[key].label}打开路线`)
}

/** 一键导航：按上次选择直接进路线 */
function startNav() {
  return navTo(currentProvider.value)
}

function onCommand(cmd) {
  if (cmd === 'copy') return copyCoord()
  if (cmd === 'tencentView') {
    window.open(`https://map.qq.com/?type=marker&marker=${lat.value},${lng.value}`, '_blank', 'noopener,noreferrer')
    return ElMessage.info('已打开腾讯地图点位')
  }
  pref.value = cmd
  savePref(cmd)
  return navTo(cmd)
}

async function copyCoord() {
  try {
    await navigator.clipboard.writeText(coordText.value)
    ElMessage.success('坐标已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

async function initMap() {
  if (!hasCoord.value || !mapEl.value) return
  if (needsKey()) {
    status.value = 'no-key'
    return
  }
  status.value = 'loading'
  try {
    const TMap = await loadTMap()
    if (disposed || !mapEl.value || !hasCoord.value) return
    if (map) {
      map.destroy?.()
      map = null
      marker = null
    }
    const pos = new TMap.LatLng(lat.value, lng.value)
    map = new TMap.Map(mapEl.value, {
      center: pos,
      zoom: 15,
      pitch: 0,
      viewMode: '2D'
    })
    // 自绘 SVG 标记，不引用官方 demo 图片
    const pin = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(
      `<svg xmlns="http://www.w3.org/2000/svg" width="34" height="44" viewBox="0 0 34 44">
         <path d="M17 43C17 43 32 26.5 32 16.5C32 7.4 25.3 1 17 1C8.7 1 2 7.4 2 16.5C2 26.5 17 43 17 43Z" fill="#fe1251" stroke="#ffffff" stroke-width="2"/>
         <circle cx="17" cy="16" r="6" fill="#ffffff"/>
       </svg>`
    )
    marker = new TMap.MultiMarker({
      map,
      styles: { pickup: new TMap.MarkerStyle({ width: 34, height: 44, anchor: { x: 17, y: 43 }, src: pin }) },
      geometries: [{ id: 'pickup', styleId: 'pickup', position: pos }]
    })
    status.value = ''
  } catch (e) {
    if (!disposed) status.value = 'fail'
    console.warn('[minimap]', e.message)
  }
}

onMounted(initMap)
onBeforeUnmount(() => {
  disposed = true
  marker?.setMap?.(null)
  marker = null
  map?.destroy?.()
  map = null
})
watch(() => [props.latitude, props.longitude], () => {
  if (!hasCoord.value) return
  if (!map) {
    if (status.value !== 'loading') initMap()
    return
  }
  if (!window.TMap) return
  const pos = new window.TMap.LatLng(lat.value, lng.value)
  map.setCenter?.(pos)
  marker?.updateGeometries?.([{ id: 'pickup', styleId: 'pickup', position: pos }])
})
</script>

<template>
  <div class="mini-map" :style="{ height: height + 'px' }">
    <div ref="mapEl" class="mini-map-canvas" />

    <!-- 无密钥 / 加载失败时的占位：仍是可点的"地图感"底图 -->
    <a
      v-if="status === 'no-key' || status === 'fail'"
      class="mini-map-fallback"
      :href="webUrl('amap')"
      target="_blank"
      rel="noopener noreferrer"
    >
      <span class="fallback-pin">📍</span>
      <strong>{{ name || '取件点' }}</strong>
      <span class="fallback-hint">
        {{ status === 'no-key' ? '小地图需配置腾讯位置服务密钥，点此处直接用高德打开' : '地图加载失败，点此处用高德打开' }}
      </span>
    </a>

    <span v-else-if="status === 'loading'" class="mini-map-loading">地图加载中…</span>

    <!-- 右下角导航按钮 -->
    <div v-if="hasCoord" class="nav-group">
      <button type="button" class="nav-btn" @click="startNav" :title="`用${providers[currentProvider].label}导航到取件点`">
        <el-icon :size="15"><Position /></el-icon>
        {{ navLabel }}
      </button>
      <el-dropdown trigger="click" placement="bottom-start" @command="onCommand">
        <button type="button" class="nav-more" aria-label="换用其他地图">
          <el-icon :size="13"><ArrowDown /></el-icon>
        </button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="tencent" :disabled="!usable('tencent')">
              腾讯地图导航<span v-if="currentProvider === 'tencent'" class="cur-tag">默认</span>
              <span v-else-if="!usable('tencent')" class="hint-tag">需配置密钥</span>
            </el-dropdown-item>
            <el-dropdown-item command="amap">
              高德地图导航<span v-if="currentProvider === 'amap'" class="cur-tag">默认</span>
            </el-dropdown-item>
            <el-dropdown-item v-if="mobile" command="baidu">
              百度地图导航<span v-if="currentProvider === 'baidu'" class="cur-tag">默认</span>
            </el-dropdown-item>
            <el-dropdown-item command="tencentView" divided>仅在腾讯地图查看点位</el-dropdown-item>
            <el-dropdown-item command="copy">复制坐标</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </div>
  </div>
</template>

<style scoped>
.mini-map {
  position: relative;
  width: 100%;
  overflow: hidden;
  border-radius: 14px;
  border: 1px solid var(--line, #f1f1f1);
  background: var(--surface, #f7f7f7);
}
.mini-map-canvas {
  width: 100%;
  height: 100%;
}
/* 地图容器内部有 z-index:1000 的事件层，按钮要独立成层压在上面 */
.mini-map-canvas {
  z-index: 0;
}
/* el-dropdown 自带 position:relative，会让按钮以它为基准定位，这里还原成 .mini-map */
.mini-map :deep(.el-dropdown) {
  position: static;
}
.mini-map-fallback {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  text-decoration: none;
  color: var(--ink, #333);
  background:
    radial-gradient(circle at 22% 26%, rgba(254, 18, 81, 0.1), transparent 42%),
    repeating-linear-gradient(0deg, #f2f2f2 0 1px, transparent 1px 34px),
    repeating-linear-gradient(90deg, #f2f2f2 0 1px, transparent 1px 34px),
    #fafafa;
}
.fallback-pin {
  font-size: 26px;
  line-height: 1;
}
.mini-map-fallback strong {
  font-size: 14px;
}
.fallback-coord {
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: var(--muted, #6b6b6b);
}
.fallback-hint {
  font-size: 11px;
  color: var(--subtle, #8f8f8f);
  text-align: center;
  padding: 0 16px;
}
.mini-map-loading {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  font-size: 12px;
  color: var(--subtle, #8f8f8f);
}
.nav-group {
  position: absolute;
  left: 12px;
  top: 12px;
  z-index: 1100;
  display: inline-flex;
  align-items: stretch;
  border-radius: 999px;
  overflow: hidden;
  box-shadow: 0 6px 16px rgba(254, 18, 81, 0.32);
}
.nav-group .nav-btn {
  border-radius: 0;
  box-shadow: none;
}
.hint-tag {
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--surface, #f2f2f2);
  color: var(--subtle, #8f8f8f);
  font-size: 10px;
}
.cur-tag {
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--brand, #fe1251);
  color: #fff;
  font-size: 10px;
}
.nav-more {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  border: 0;
  border-left: 1px solid rgba(255, 255, 255, 0.32);
  background: var(--brand, #fe1251);
  color: #fff;
  cursor: pointer;
}
.nav-more:hover {
  background: #e01048;
}
.nav-btn {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 34px;
  padding: 0 14px 0 13px;
  border: 0;
  border-radius: 999px;
  background: var(--brand, #fe1251);
  color: #fff;
  font: inherit;
  font-size: 13px;
  font-weight: 700;
  cursor: pointer;
  transition: transform 0.12s ease, background 0.15s ease;
}
.nav-btn:hover {
  background: #e01048;
}
.nav-btn:active {
  transform: scale(0.97);
}
</style>
