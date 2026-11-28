<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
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
    .catch(() => {})
}

async function locate() {
  locating.value = true
  try {
    map?.setCenter(new window.TMap.LatLng(XICHANG.latitude, XICHANG.longitude))
    map?.setZoom(14)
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
      <el-button :loading="locating" @click="locate">定位到西昌</el-button>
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
