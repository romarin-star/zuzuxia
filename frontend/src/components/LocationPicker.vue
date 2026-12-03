<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { XICHANG, loadTMap, needsKey } from '@/utils/tmap'

const props = defineProps({
  address: { type: String, default: '' },
  latitude: { type: [Number, String], default: null },
  longitude: { type: [Number, String], default: null }
})
const emit = defineEmits(['update:address', 'update:latitude', 'update:longitude'])

const mapEl = ref(null)
const text = ref(props.address || '')
const lat = ref(props.latitude ? Number(props.latitude) : null)
const lng = ref(props.longitude ? Number(props.longitude) : null)
const status = ref('')
const locating = ref(false)

let map = null
let marker = null
let geocoder = null

const PIN = 'data:image/svg+xml,' + encodeURIComponent(
  `<svg xmlns="http://www.w3.org/2000/svg" width="28" height="36" viewBox="0 0 28 36">
    <path d="M14 1C7.4 1 2 6.3 2 12.9 2 21.4 14 34.5 14 34.5s12-13.1 12-21.6C26 6.3 20.6 1 14 1z"
      fill="#fe1251" stroke="#ffffff" stroke-width="2"/>
    <circle cx="14" cy="12.6" r="4.4" fill="#ffffff"/>
  </svg>`
)

function sync() {
  emit('update:address', text.value)
  emit('update:latitude', lat.value)
  emit('update:longitude', lng.value)
}

function movePin(latitude, longitude) {
  lat.value = Number(latitude.toFixed(7))
  lng.value = Number(longitude.toFixed(7))
  if (marker) {
    marker.setGeometries([{ id: 'pick', styleId: 'pin', position: new window.TMap.LatLng(lat.value, lng.value) }])
  }
  sync()
  reverseGeocode(lat.value, lng.value)
}

function reverseGeocode(latitude, longitude) {
  if (!geocoder) return
  geocoder.getAddress({ location: new window.TMap.LatLng(latitude, longitude) })
    .then((res) => {
      const addr = res?.result?.address || res?.result?.formatted_addresses?.recommend || ''
      if (addr) {
        text.value = addr
        sync()
      }
    })
    .catch(() => fallbackAddress(latitude, longitude))
}

/** 地图服务不可用时，用最近的地标名兜底，避免地址栏空白 */
const LANDMARKS = [
  ['本地高校南区', 27.8862, 102.2641], ['本地高校北区', 27.9062, 102.2320],
  ['月城广场', 27.8915, 102.2688], ['邛海湿地公园', 27.8409, 102.2837],
  ['火把广场', 27.8836, 102.2701], ['航天大道', 27.8941, 102.2643],
  ['建昌路', 27.8977, 102.2712], ['川兴镇', 27.8672, 102.3095],
  ['西昌西站', 27.8631, 102.2344], ['西昌古城', 27.8897, 102.2601],
  ['民族风情园', 27.8799, 102.2554], ['凉山州第一人民医院', 27.8904, 102.2690]
]

function fallbackAddress(latitude, longitude) {
  let best = null, min = Infinity
  for (const [name, la, ln] of LANDMARKS) {
    const d = Math.hypot(la - latitude, ln - longitude)
    if (d < min) { min = d; best = name }
  }
  const dist = Math.round(min * 111000)
  if (text.value && !text.value.includes('附近')) return
  text.value = best ? `${best}附近（约 ${dist} 米）` : `西昌市区（${latitude.toFixed(5)}, ${longitude.toFixed(5)}）`
  sync()
}

const mapLoaded = ref(false)
const mapReady = computed(() => mapLoaded.value)

/** WGS-84（浏览器 GPS）→ GCJ-02（腾讯地图），不转换会有 300–500 米偏移 */
function wgs84ToGcj02(latitude, longitude) {
  const PI = Math.PI
  const a = 6378245.0
  const ee = 0.00669342162296594323
  const outOfChina = (lat, lng) => lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271
  if (outOfChina(latitude, longitude)) return { latitude, longitude }
  const transformLat = (x, y) => {
    let ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
    ret += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0
    ret += (20.0 * Math.sin(y * PI) + 40.0 * Math.sin(y / 3.0 * PI)) * 2.0 / 3.0
    ret += (160.0 * Math.sin(y / 12.0 * PI) + 320 * Math.sin(y * PI / 30.0)) * 2.0 / 3.0
    return ret
  }
  const transformLng = (x, y) => {
    let ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
    ret += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0
    ret += (20.0 * Math.sin(x * PI) + 40.0 * Math.sin(x / 3.0 * PI)) * 2.0 / 3.0
    ret += (150.0 * Math.sin(x / 12.0 * PI) + 300.0 * Math.sin(x / 30.0 * PI)) * 2.0 / 3.0
    return ret
  }
  const radLat = latitude / 180.0 * PI
  let magic = Math.sin(radLat)
  magic = 1 - ee * magic * magic
  const sqrtMagic = Math.sqrt(magic)
  const dLat = (transformLat(longitude - 105.0, latitude - 35.0) * 180.0) / ((a * (1 - ee)) / (magic * sqrtMagic) * PI)
  const dLng = (transformLng(longitude - 105.0, latitude - 35.0) * 180.0) / (a / sqrtMagic * Math.cos(radLat) * PI)
  return { latitude: latitude + dLat, longitude: longitude + dLng }
}

/** 定位到我：优先用浏览器定位，拿不到就回到市区让人手动点 */
async function locate() {
  if (!map) {
    ElMessage.warning(needsKey() ? '地图未加载，请先配置密钥' : '地图还在加载，请稍候')
    return
  }
  locating.value = true
  try {
    const pos = await new Promise((resolve, reject) => {
      if (!navigator.geolocation) return reject(new Error('浏览器不支持定位'))
      navigator.geolocation.getCurrentPosition(resolve, reject, { timeout: 8000, maximumAge: 60000 })
    })
    const gcj = wgs84ToGcj02(pos.coords.latitude, pos.coords.longitude)
    map.setCenter(new window.TMap.LatLng(gcj.latitude, gcj.longitude))
    map.setZoom(16)
    movePin(gcj.latitude, gcj.longitude)
    ElMessage.success('已定位到当前位置，可拖动地图微调后重新点选')
  } catch (err) {
    map.setCenter(new window.TMap.LatLng(XICHANG.latitude, XICHANG.longitude))
    map.setZoom(13)
    if (!window.isSecureContext) {
      ElMessage.warning('当前不是 https 或 localhost，浏览器禁止网页定位；请用 localhost 打开，或直接在图上点选')
    } else if (err?.code === 1) {
      ElMessage.warning('定位权限被拒绝。点地址栏左侧的图标，把「位置」改成允许后再试')
    } else if (err?.code === 3) {
      ElMessage.warning('定位超时，可能没开系统定位服务；先在地图上点选也可以')
    } else {
      ElMessage.warning('这台设备没给出位置，已回到西昌市区，请在地图上点选')
    }
  } finally {
    locating.value = false
  }
}

onMounted(async () => {
  if (needsKey()) {
    status.value = '地图需要配置腾讯位置服务密钥：在 frontend/.env 写入 VITE_TMAP_KEY=你的Key 后重启。密钥申请：https://lbs.qq.com/dev/console/application/mine'
    return
  }
  status.value = '地图加载中…'
  try {
    await loadTMap()
    geocoder = new window.TMap.service.Geocoder()
    map = new window.TMap.Map(mapEl.value, {
      center: new window.TMap.LatLng(lat.value ?? XICHANG.latitude, lng.value ?? XICHANG.longitude),
      zoom: lat.value ? 16 : 13,
      pitch: 0,
      rotation: 0,
      viewMode: '2D'
    })
    marker = new window.TMap.MultiMarker({
      map,
      styles: { pin: new window.TMap.MarkerStyle({ width: 28, height: 36, anchor: { x: 14, y: 36 }, src: PIN }) },
      geometries: lat.value
        ? [{ id: 'pick', styleId: 'pin', position: new window.TMap.LatLng(lat.value, lng.value) }]
        : []
    })
    map.on('click', (evt) => {
      if (evt?.latLng) movePin(evt.latLng.lat, evt.latLng.lng)
    })
    mapLoaded.value = true
    status.value = ''
  } catch (e) {
    status.value = '地图没加载出来：' + e.message + '。可以先手动填写交接地点。'
  }
})

onBeforeUnmount(() => {
  map?.destroy?.()
  map = null
})

watch(() => props.address, (v) => { if (v !== text.value) text.value = v })

defineExpose({ locate })
</script>

<template>
  <div class="loc-picker">
    <div class="loc-row">
      <el-input
        :model-value="text"
        maxlength="200"
        show-word-limit
        placeholder="在地图上点选取件点，或直接填写交接地点"
        @update:model-value="(v) => { text = v; sync() }"
      />
      <el-button :loading="locating" :disabled="!mapReady" @click="locate">使用我的位置</el-button>
    </div>

    <div ref="mapEl" class="loc-map">
      <p v-if="status" class="loc-status">{{ status }}</p>
    </div>

    <p class="loc-hint">
      <template v-if="lat !== null && lng !== null">
        已选坐标 {{ lat }}, {{ lng }}（GCJ-02）
      </template>
      <template v-else>在地图上点一下确定取件点，坐标会随物品一起保存</template>
    </p>
  </div>
</template>

<style scoped>
.loc-picker {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100%;
}

.loc-row {
  display: flex;
  gap: 10px;
  align-items: center;
}

.loc-map {
  position: relative;
  height: 300px;
  border: 1px solid var(--line);
  border-radius: 14px;
  overflow: hidden;
  background: var(--surface);
}

.loc-status {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  margin: 0;
  padding: 24px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--muted);
  text-align: center;
}

.loc-hint {
  margin: 0;
  font-size: 12.5px;
  color: var(--muted);
}
</style>
