<script setup>
/**
 * 地址地图选点器（腾讯地图 GL JS + GCJ-02）。
 *
 * 支持：
 * 1. 关键词联想搜索地点（全国范围），选中后自动定位并回填省市区、详细地址、地标名与坐标；
 * 2. 点击地图任意位置落点，自动逆地理编码回填省市区与详细地址；
 * 3. 一键「定位到我」（浏览器定位 WGS-84 自动转 GCJ-02）。
 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/api/request'
import { loadTMap, needsKey } from '@/utils/tmap'
import {
  buildGeocodeCandidates,
  gcj02ToWgs84,
  locateCurrentPosition,
  mergeRegionAndAddress,
  wgs84ToGcj02
} from '@/utils/geo'

const DEFAULT_CENTER = { lat: 27.8862, lng: 102.2641 }
const TMAP_SVC_TIMEOUT = 4000
const NOMINATIM_TIMEOUT = 4500

const props = defineProps({
  latitude: { type: [Number, String], default: null },
  longitude: { type: [Number, String], default: null },
  region: { type: String, default: '' },
  address: { type: String, default: '' },
  height: { type: [Number, String], default: 360 }
})

const emit = defineEmits(['pick', 'locate'])

const mapEl = ref(null)
const status = ref('')
const mapReady = ref(false)
const locating = ref(false)
const resolving = ref(false)

const keyword = ref('')
const searching = ref(false)
const suggestions = ref([])
const showSuggestions = ref(false)
const pickedLat = ref(toNum(props.latitude))
const pickedLng = ref(toNum(props.longitude))
const pickedPreview = ref('')

let map = null
let marker = null
let geocoder = null
let suggestionSvc = null
let tmapWebServiceBlocked = false
let searchTimer = null
let geocodeSeq = 0
let searchSeq = 0

const PIN =
  'data:image/svg+xml;charset=utf-8,' +
  encodeURIComponent(
    `<svg xmlns="http://www.w3.org/2000/svg" width="32" height="42" viewBox="0 0 32 42">
      <path d="M16 1C8.3 1 2 7.2 2 14.9C2 24.8 16 40.2 16 40.2S30 24.8 30 14.9C30 7.2 23.7 1 16 1Z"
        fill="#fe1251" stroke="#ffffff" stroke-width="2"/>
      <circle cx="16" cy="14.5" r="5" fill="#ffffff"/>
    </svg>`
  )

function toNum(v) {
  if (v === null || v === undefined || v === '') return null
  const n = Number(v)
  return Number.isFinite(n) ? n : null
}

function buildRegion(province, city, district) {
  const parts = []
  for (const raw of [province, city, district]) {
    const s = String(raw || '').trim()
    if (s && !parts.includes(s)) parts.push(s)
  }
  return parts.join(' ')
}

function stripRegionPrefix(fullText, province, city, district) {
  let out = String(fullText || '').trim()
  for (const seg of [province, city, district]) {
    const s = String(seg || '').trim()
    if (s && out.startsWith(s)) {
      out = out.slice(s.length).trim()
    }
  }
  return out
}

function setMarker(lat, lng, pan = false, zoom = null) {
  pickedLat.value = Number(lat.toFixed(7))
  pickedLng.value = Number(lng.toFixed(7))
  if (!map || !marker || !window.TMap) return
  const pos = new window.TMap.LatLng(pickedLat.value, pickedLng.value)
  marker.setGeometries([{ id: 'addr-pick', styleId: 'pin', position: pos }])
  if (pan) map.setCenter(pos)
  if (zoom != null) map.setZoom(zoom)
}

function parseNominatimPlace(data) {
  const addr = data?.address || {}
  const state = addr.state || addr.province || ''
  const pref = addr.region || ''
  const city = addr.city || ''
  const county = addr.county || addr.city_district || addr.district || ''
  const region = buildRegion(state, pref || city, county || (pref ? city : ''))

  const town = addr.suburb || addr.town || addr.village || ''
  const road = [addr.road || addr.pedestrian || addr.footway || '', addr.house_number || ''].filter(Boolean).join('')
  const poi = String(data?.name || addr.amenity || addr.building || addr.leisure || addr.tourism || '').trim()

  const detailParts = []
  for (const part of [town, road, poi]) {
    const s = String(part || '').trim()
    if (!s) continue
    if (region.includes(s)) continue
    if (detailParts.some((p) => p.includes(s))) continue
    detailParts.push(s)
  }
  const detail = detailParts.join(' ') || stripRegionPrefix(data?.display_name || '', state, pref || city, county)
  const landmark = poi || road || town || region
  const rawPost = String(addr.postcode || '').trim()
  const postalCode = /^\d{6}$/.test(rawPost) ? rawPost : ''
  return { region, address: detail, location: String(landmark || '').slice(0, 100), postalCode }
}

function withTimeout(promise, ms = TMAP_SVC_TIMEOUT) {
  let timer = null
  return Promise.race([
    promise,
    new Promise((_, reject) => {
      timer = setTimeout(() => {
        const err = new Error('TIMEOUT')
        err.code = 'TIMEOUT'
        reject(err)
      }, ms)
    })
  ]).finally(() => {
    if (timer) clearTimeout(timer)
  })
}

async function fetchJsonWithTimeout(url, ms = NOMINATIM_TIMEOUT) {
  const ctrl = typeof AbortController !== 'undefined' ? new AbortController() : null
  const timer = ctrl ? setTimeout(() => ctrl.abort(), ms) : null
  try {
    const resp = await fetch(url, { signal: ctrl?.signal })
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`)
    return await resp.json()
  } catch (err) {
    if (err?.name === 'AbortError') {
      const e = new Error('TIMEOUT')
      e.code = 'TIMEOUT'
      throw e
    }
    throw err
  } finally {
    if (timer) clearTimeout(timer)
  }
}

async function nominatimReverse(gcjLat, gcjLng) {
  const wgs = gcj02ToWgs84(gcjLat, gcjLng)
  const url =
    `https://nominatim.openstreetmap.org/reverse?format=jsonv2&addressdetails=1&accept-language=zh-CN` +
    `&lat=${encodeURIComponent(wgs.latitude.toFixed(6))}&lon=${encodeURIComponent(wgs.longitude.toFixed(6))}`
  const data = await fetchJsonWithTimeout(url)
  return parseNominatimPlace(data)
}

async function nominatimSearch(q) {
  const url =
    `https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&accept-language=zh-CN&countrycodes=cn&limit=8` +
    `&q=${encodeURIComponent(q)}`
  const list = await fetchJsonWithTimeout(url)
  if (!Array.isArray(list)) return []
  return list
    .filter((it) => it?.lat != null && it?.lon != null)
    .map((it) => {
      const gcj = wgs84ToGcj02(Number(it.lat), Number(it.lon))
      const parsed = parseNominatimPlace(it)
      const title = String(it.name || parsed.location || parsed.address || parsed.region).trim()
      return {
        id: `osm-${it.place_id || `${gcj.latitude}-${gcj.longitude}`}`,
        title,
        sub: [parsed.region, parsed.address].filter(Boolean).join(' '),
        region: parsed.region,
        address: parsed.address || title,
        location: parsed.location || title,
        postalCode: parsed.postalCode,
        lat: Number(gcj.latitude.toFixed(7)),
        lng: Number(gcj.longitude.toFixed(7))
      }
    })
}

async function backendLandmarkFallback(q) {
  try {
    const res = await request.post('/geo/parse', { text: q }, { silent: true, timeout: 3000 })
    if (res?.latitude != null && res?.longitude != null) {
      return {
        lat: Number(res.latitude),
        lng: Number(res.longitude),
        title: String(res.location || res.address || q),
        region: ''
      }
    }
  } catch {
    /* 本地地标库未命中时忽略 */
  }
  return null
}

async function backendReverseGeocode(gcjLat, gcjLng) {
  try {
    const res = await request.get('/geo/reverse', {
      params: { lat: gcjLat, lng: gcjLng },
      silent: true,
      timeout: 4000
    })
    if (res && (res.region || res.address)) {
      return {
        region: String(res.region || '').trim(),
        address: String(res.address || '').trim(),
        location: String(res.location || res.address || res.region || '').slice(0, 100),
        postalCode: String(res.postalCode || '').trim()
      }
    }
  } catch {
    /* 后端逆地理编码失败时继续尝试其他兜底 */
  }
  return null
}

async function pickCoordinate(lat, lng, { pan = false, zoom = null, fallbackRegion = '', fallbackAddress = '' } = {}) {
  setMarker(lat, lng, pan, zoom)
  const seq = ++geocodeSeq
  resolving.value = true
  try {
    let parsed = null
    if (geocoder && !tmapWebServiceBlocked) {
      try {
        const res = await withTimeout(
          geocoder.getAddress({
            location: new window.TMap.LatLng(pickedLat.value, pickedLng.value)
          })
        )
        if (seq !== geocodeSeq) return
        const result = res?.result || {}
        const comp = result.address_component || {}
        const region = buildRegion(comp.province, comp.city, comp.district)
        const rawRecommend = result.formatted_addresses?.recommend || ''
        const rawAddr = result.address || ''
        const detailFromAddr = stripRegionPrefix(rawAddr, comp.province, comp.city, comp.district)
        const detailFromRec = stripRegionPrefix(rawRecommend, comp.province, comp.city, comp.district)
        const streetPart = [comp.street, comp.street_number].filter(Boolean).join('')
        const detail = detailFromRec || detailFromAddr || streetPart || rawAddr
        const landmark =
          result.address_reference?.landmark_l2?.title ||
          result.address_reference?.famous_area?.title ||
          detail ||
          region
        parsed = {
          region,
          address: detail,
          location: String(landmark || '').slice(0, 100),
          postalCode: ''
        }
      } catch (err) {
        if (err?.status === 110) tmapWebServiceBlocked = true
      }
    }

    if (!parsed) {
      parsed = await backendReverseGeocode(pickedLat.value, pickedLng.value)
      if (seq !== geocodeSeq) return
    }

    if (!parsed) {
      try {
        parsed = await nominatimReverse(pickedLat.value, pickedLng.value)
        if (seq !== geocodeSeq) return
      } catch {
        parsed = null
      }
    }

    if (!parsed && (fallbackRegion || fallbackAddress)) {
      parsed = {
        region: fallbackRegion,
        address: fallbackAddress || fallbackRegion,
        location: (fallbackAddress || fallbackRegion).slice(0, 100),
        postalCode: ''
      }
    }

    if (parsed) {
      const finalRegion = parsed.region || fallbackRegion
      const finalAddress = parsed.address || fallbackAddress || finalRegion
      const finalLocation = (parsed.location || finalAddress || finalRegion).slice(0, 100)
      pickedPreview.value = [finalRegion, finalAddress].filter(Boolean).join(' ')
      emit('pick', {
        region: finalRegion,
        address: finalAddress,
        location: finalLocation,
        postalCode: parsed.postalCode || '',
        latitude: pickedLat.value,
        longitude: pickedLng.value
      })
      return true
    }

    pickedPreview.value = '已在地图上标记位置'
    emit('pick', {
      latitude: pickedLat.value,
      longitude: pickedLng.value
    })
    return false
  } finally {
    if (seq === geocodeSeq) resolving.value = false
  }
}

async function backendSearchPlaces(q, region = '') {
  try {
    const list = await request.get('/geo/search', {
      params: { q, region },
      silent: true,
      timeout: 5500
    })
    return Array.isArray(list) ? list : []
  } catch {
    return []
  }
}

function onKeywordInput(val) {
  clearTimeout(searchTimer)
  const q = String(val || '').trim()
  if (!q) {
    suggestions.value = []
    showSuggestions.value = false
    searching.value = false
    return
  }
  showSuggestions.value = true
  searching.value = true
  const seq = ++searchSeq
  searchTimer = setTimeout(async () => {
    try {
      let mapped = []
      if (suggestionSvc && !tmapWebServiceBlocked) {
        try {
          const res = await withTimeout(suggestionSvc.getSuggestions({ keyword: q }))
          if (seq !== searchSeq) return
          const list = Array.isArray(res?.data) ? res.data : []
          mapped = list
            .filter((it) => it?.location?.lat != null && it?.location?.lng != null)
            .slice(0, 8)
            .map((it) => {
              const region = buildRegion(it.province, it.city, it.district)
              const rawAddr = stripRegionPrefix(it.address || '', it.province, it.city, it.district)
              const title = String(it.title || '').trim()
              const detail =
                rawAddr && title && !rawAddr.includes(title)
                  ? `${rawAddr} ${title}`.trim()
                  : rawAddr || title
              return {
                id: it.id || `${it.location.lat}-${it.location.lng}-${title}`,
                title: title || detail || region,
                sub: [region, rawAddr].filter(Boolean).join(' '),
                region,
                address: detail || title,
                location: title || detail || region,
                postalCode: '',
                lat: Number(it.location.lat),
                lng: Number(it.location.lng)
              }
            })
        } catch (err) {
          if (err?.status === 110) tmapWebServiceBlocked = true
        }
      }

      if (!mapped.length) {
        mapped = await backendSearchPlaces(q, '')
        if (seq !== searchSeq) return
      }

      if (!mapped.length) {
        mapped = await nominatimSearch(q)
        if (seq !== searchSeq) return
      }
      suggestions.value = mapped
    } catch {
      if (seq !== searchSeq) return
      suggestions.value = []
    } finally {
      if (seq === searchSeq) searching.value = false
    }
  }, 300)
}

async function searchDirectly() {
  const q = keyword.value.trim()
  if (!q) return
  if (suggestions.value.length) {
    selectSuggestion(suggestions.value[0])
    return
  }
  searching.value = true
  try {
    if (geocoder && !tmapWebServiceBlocked) {
      try {
        const res = await withTimeout(geocoder.getLocation({ address: q }))
        const loc = res?.result?.location
        if (loc?.lat != null && loc?.lng != null) {
          showSuggestions.value = false
          await pickCoordinate(Number(loc.lat), Number(loc.lng), { pan: true, zoom: 16 })
          return
        }
      } catch (err) {
        if (err?.status === 110) tmapWebServiceBlocked = true
      }
    }
    const backendFound = await backendSearchPlaces(q, '')
    if (backendFound.length) {
      selectSuggestion(backendFound[0])
      return
    }
    const found = await nominatimSearch(q)
    if (found.length) {
      selectSuggestion(found[0])
    } else {
      ElMessage.warning('未找到该地点，试试输入更完整的城市或路名')
    }
  } catch {
    ElMessage.warning('地点搜索暂时不可用，可直接点击地图选点')
  } finally {
    searching.value = false
  }
}

function selectSuggestion(item) {
  showSuggestions.value = false
  keyword.value = item.title
  setMarker(item.lat, item.lng, true, 16)
  pickedPreview.value = [item.region, item.address].filter(Boolean).join(' ')
  emit('pick', {
    region: item.region,
    address: item.address,
    location: String(item.location || '').slice(0, 100),
    postalCode: item.postalCode || '',
    latitude: pickedLat.value,
    longitude: pickedLng.value
  })
}

async function geocodeSingleQuery(q, { region = '', skipNominatim = false } = {}) {
  if (!q) return null
  if (geocoder && !tmapWebServiceBlocked) {
    try {
      const res = await withTimeout(geocoder.getLocation({ address: q }))
      const loc = res?.result?.location
      if (loc?.lat != null && loc?.lng != null) {
        return {
          lat: Number(loc.lat),
          lng: Number(loc.lng),
          title: res?.result?.title || q,
          region: buildRegion(
            res?.result?.address_components?.province,
            res?.result?.address_components?.city,
            res?.result?.address_components?.district
          ),
          exact: true
        }
      }
    } catch (err) {
      if (err?.status === 110) tmapWebServiceBlocked = true
    }
  }

  const backendList = await backendSearchPlaces(q, region)
  if (backendList.length) {
    const top = backendList[0]
    return {
      lat: Number(top.lat),
      lng: Number(top.lng),
      title: top.sub || top.title || q,
      region: top.region || '',
      exact: Boolean(top.exact)
    }
  }

  if (!skipNominatim) {
    const found = await nominatimSearch(q)
    if (found.length) {
      return {
        lat: found[0].lat,
        lng: found[0].lng,
        title: found[0].sub || found[0].title || q,
        region: found[0].region || '',
        exact: true
      }
    }
  }
  return null
}

/** 根据用户手填的所在地区与详细地址正向定位地图（不覆盖用户手写详细地址） */
async function locateByAddress(regionText, addressText, { silent = false } = {}) {
  const reg = String(regionText || '').trim()
  const addr = String(addressText || '').trim()
  const full = mergeRegionAndAddress(reg, addr)
  if (!full) {
    if (!silent) ElMessage.warning('请先填写所在地区或详细地址')
    return false
  }
  const candidates = buildGeocodeCandidates(reg, addr)

  const seq = ++geocodeSeq
  resolving.value = true
  try {
    let nominatimDown = false
    let areaFallback = null

    for (const cand of candidates) {
      let hit = null
      try {
        hit = await geocodeSingleQuery(cand.q, {
          region: reg,
          skipNominatim: nominatimDown
        })
      } catch {
        nominatimDown = true
        hit = null
      }
      if (seq !== geocodeSeq) return false
      if (hit) {
        const isExact = Boolean(cand.expectExact && hit.exact)
        if (!isExact && cand.expectExact) {
          // 仅命中城市/区县级时先暂存，继续尝试更干净的候选词以争取精准到街道/地标
          if (!areaFallback) areaFallback = hit
          continue
        }
        setMarker(hit.lat, hit.lng, true, isExact ? 16 : 14)
        pickedPreview.value = isExact
          ? `已按填写地址定位：${hit.title}`
          : `已定位到「${hit.region || reg}」附近，可点击地图微调精确位置`
        emit('locate', {
          latitude: pickedLat.value,
          longitude: pickedLng.value,
          region: !reg && hit.region ? hit.region : '',
          location: (addr || hit.title || reg).slice(0, 100),
          exact: isExact
        })
        if (!silent) {
          ElMessage.success(isExact ? '已在地图上定位到该地址，可点击地图微调' : '已定位到所在区域，请点击地图微调精确位置')
        }
        return true
      }
    }

    // 优先使用已命中的区域级结果（比本地模糊词更贴近用户填写的城市）
    if (areaFallback) {
      setMarker(areaFallback.lat, areaFallback.lng, true, 14)
      pickedPreview.value = `已定位到「${areaFallback.region || reg}」附近，可点击地图微调精确位置`
      emit('locate', {
        latitude: pickedLat.value,
        longitude: pickedLng.value,
        region: !reg && areaFallback.region ? areaFallback.region : '',
        location: (addr || areaFallback.title || reg).slice(0, 100),
        exact: false
      })
      if (!silent) {
        ElMessage.success('已定位到所在区域，请点击地图微调精确位置')
      }
      return true
    }

    // 外部地理编码超时或不可用时，尝试后端本地地标库匹配
    const localHit = await backendLandmarkFallback(full)
    if (seq !== geocodeSeq) return false
    if (localHit) {
      setMarker(localHit.lat, localHit.lng, true, 15)
      pickedPreview.value = `已匹配地标：${localHit.title}`
      emit('locate', {
        latitude: pickedLat.value,
        longitude: pickedLng.value,
        region: '',
        location: (addr || localHit.title || reg).slice(0, 100),
        exact: false
      })
      if (!silent) {
        ElMessage.success('已匹配到附近地标，可点击地图微调精确位置')
      }
      return true
    }

    if (!silent) {
      ElMessage.warning('未能解析该地址（网络超时或未命中），请尝试补充城市名称或在地图上直接点击选点')
    }
    return false
  } finally {
    if (seq === geocodeSeq) resolving.value = false
  }
}

defineExpose({ locateByAddress })

async function locateMe() {
  if (!mapReady.value) return
  locating.value = true
  try {
    const pos = await locateCurrentPosition({ browserTimeout: 5000, ipTimeout: 4500 })
    if (!pos || pos.lat == null || pos.lng == null) {
      const tip =
        pos?.browserErrorCode === 1
          ? '浏览器已禁止本站定位：点地址栏左侧图标 → 网站设置 → 位置改为「允许」后重试'
          : '当前网络下无法获取精确位置，可搜索小区名或直接点击地图选点'
      ElMessage.warning(tip)
      return
    }

    if (pos.source === 'browser') {
      await pickCoordinate(pos.lat, pos.lng, { pan: true, zoom: 16 })
      ElMessage.success('已定位到当前位置并填入地址，可点击地图微调')
      return
    }

    // IP 城市级定位兜底：同样走国内逆地理编码，自动回填所在地区与详细地址
    const areaLabel = pos.region || [pos.province, pos.city].filter(Boolean).join(' ') || '当前所在城市'
    await pickCoordinate(pos.lat, pos.lng, {
      pan: true,
      zoom: 14,
      fallbackRegion: pos.region || '',
      fallbackAddress: pos.city || pos.region || ''
    })

    if (pos.vpnMismatch) {
      ElMessage.info(`浏览器定位落在海外代理节点，已按国内网络定位到「${areaLabel}」并回填地址，请点击地图微调`)
    } else if (pos.browserErrorCode === 1) {
      ElMessage.info(`浏览器未允许定位，已按网络定位到「${areaLabel}」并回填地址；允许定位后可精确到你所在位置`)
    } else {
      ElMessage.info(`已按网络定位到「${areaLabel}」并回填地址，请搜索小区或点击地图微调`)
    }
  } finally {
    locating.value = false
  }
}

async function initMap() {
  if (!mapEl.value) return
  if (needsKey()) {
    status.value = '未配置腾讯位置服务密钥（VITE_TMAP_KEY），暂无法加载地图'
    return
  }
  status.value = '地图加载中…'
  try {
    const TMap = await loadTMap()
    geocoder = new TMap.service.Geocoder()
    if (TMap.service?.Suggestion) {
      suggestionSvc = new TMap.service.Suggestion({ pageSize: 8 })
    }

    const initLat = pickedLat.value ?? DEFAULT_CENTER.lat
    const initLng = pickedLng.value ?? DEFAULT_CENTER.lng
    const initZoom = pickedLat.value != null ? 16 : 13

    map = new TMap.Map(mapEl.value, {
      center: new TMap.LatLng(initLat, initLng),
      zoom: initZoom,
      pitch: 0,
      rotation: 0,
      viewMode: '2D'
    })
    marker = new TMap.MultiMarker({
      map,
      styles: {
        pin: new TMap.MarkerStyle({
          width: 32,
          height: 42,
          anchor: { x: 16, y: 42 },
          src: PIN
        })
      },
      geometries:
        pickedLat.value != null && pickedLng.value != null
          ? [{ id: 'addr-pick', styleId: 'pin', position: new TMap.LatLng(pickedLat.value, pickedLng.value) }]
          : []
    })
    map.on('click', (evt) => {
      if (evt?.latLng) {
        showSuggestions.value = false
        pickCoordinate(evt.latLng.lat, evt.latLng.lng)
      }
    })
    mapReady.value = true
    status.value = ''

    // 编辑/新建时若已有文字地址但没坐标，在地图渲染完成后异步定位，避免阻塞地图加载
    const seedText = [props.region, props.address].filter(Boolean).join(' ').trim()
    if (pickedLat.value == null && seedText) {
      locateByAddress(props.region, props.address, { silent: true })
    }
  } catch (e) {
    status.value = '地图加载失败：' + (e?.message || '请检查网络或密钥配置')
  }
}

watch(
  () => [props.latitude, props.longitude],
  ([la, ln]) => {
    const nLat = toNum(la)
    const nLng = toNum(ln)
    if (nLat === pickedLat.value && nLng === pickedLng.value) return
    pickedLat.value = nLat
    pickedLng.value = nLng
    if (nLat != null && nLng != null && mapReady.value) {
      setMarker(nLat, nLng, true)
    } else if (marker && nLat == null) {
      marker.setGeometries([])
    }
  }
)

onMounted(initMap)
onBeforeUnmount(() => {
  clearTimeout(searchTimer)
  geocodeSeq++
  searchSeq++
  map?.destroy?.()
  map = null
  marker = null
})
</script>

<template>
  <div class="amp">
    <div class="amp-bar">
      <div class="amp-search-wrap">
        <el-input
          v-model="keyword"
          placeholder="搜索小区、写字楼、路名或地标…"
          clearable
          :disabled="!mapReady"
          @input="onKeywordInput"
          @focus="suggestions.length && (showSuggestions = true)"
          @keydown.enter.prevent="searchDirectly"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>

        <div v-if="showSuggestions && (searching || suggestions.length)" class="amp-suggest">
          <div v-if="searching" class="amp-suggest-state">正在搜索地点…</div>
          <button
            v-for="item in suggestions"
            :key="item.id"
            type="button"
            class="amp-suggest-item"
            @mousedown.prevent="selectSuggestion(item)"
          >
            <el-icon class="amp-suggest-pin" :size="14"><Location /></el-icon>
            <span class="amp-suggest-copy">
              <strong>{{ item.title }}</strong>
              <small v-if="item.sub">{{ item.sub }}</small>
            </span>
          </button>
        </div>
      </div>

      <el-button class="amp-locate-btn" :loading="locating" :disabled="!mapReady" @click="locateMe">
        <el-icon :size="14"><Aim /></el-icon>
        <span>定位到我</span>
      </el-button>
    </div>

    <div class="amp-canvas-wrap" :style="{ height: typeof height === 'number' ? height + 'px' : height }">
      <div ref="mapEl" class="amp-canvas" />
      <div v-if="status" class="amp-status">{{ status }}</div>
    </div>

    <div class="amp-foot">
      <span v-if="resolving" class="amp-tip">正在定位并解析地址…</span>
      <span v-else-if="pickedLat != null && pickedLng != null" class="amp-tip is-picked">
        <el-icon :size="13"><LocationFilled /></el-icon>
        <span class="amp-tip-text">
          {{ pickedPreview || '已在地图选点' }}
        </span>
      </span>
      <span v-else class="amp-tip">点击地图落点可自动填充地址，或在左侧填写详细地址后点击「用此地址定位地图」</span>
    </div>
  </div>
</template>

<style scoped>
.amp {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.amp-bar {
  display: flex;
  align-items: center;
  gap: 8px;
}

.amp-search-wrap {
  position: relative;
  flex: 1;
  min-width: 0;
}

.amp-suggest {
  position: absolute;
  top: calc(100% + 6px);
  left: 0;
  right: 0;
  z-index: 1200;
  max-height: 220px;
  overflow-y: auto;
  padding: 6px;
  border: 1px solid var(--line-strong, #e2e2e2);
  border-radius: 12px;
  background: #fff;
  box-shadow: 0 12px 28px rgba(0, 0, 0, 0.12);
}

.amp-suggest-state {
  padding: 10px 12px;
  font-size: 12.5px;
  color: var(--subtle, #8f8f8f);
}

.amp-suggest-item {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  width: 100%;
  padding: 8px 10px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: background-color 0.14s ease;
}

.amp-suggest-item:hover {
  background: var(--brand-soft, #fff0f4);
}

.amp-suggest-pin {
  margin-top: 2px;
  color: var(--brand, #fe1251);
  flex: none;
}

.amp-suggest-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.amp-suggest-copy strong {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-strong, #1d1d1d);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.amp-suggest-copy small {
  font-size: 11.5px;
  color: var(--muted, #6b6b6b);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.amp-locate-btn {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.amp-canvas-wrap {
  position: relative;
  z-index: 1;
  isolation: isolate;
  height: 256px;
  border-radius: 12px;
  border: 1px solid var(--line, #f1f1f1);
  overflow: hidden;
  background: var(--surface, #f7f7f7);
}

.amp-canvas {
  width: 100%;
  height: 100%;
}

.amp-status {
  position: absolute;
  inset: 0;
  z-index: 5;
  display: grid;
  place-items: center;
  padding: 20px;
  text-align: center;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--muted, #6b6b6b);
  background: rgba(247, 247, 247, 0.92);
}

.amp-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.amp-tip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: var(--subtle, #8f8f8f);
  line-height: 1.45;
  min-width: 0;
}

.amp-tip.is-picked {
  color: var(--ink, #333);
}

.amp-tip.is-picked .el-icon {
  color: var(--brand, #fe1251);
  flex: none;
}

.amp-tip-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.amp-tip-text em {
  font-style: normal;
  color: var(--subtle, #8f8f8f);
}

@media (max-width: 600px) {
  .amp-bar {
    flex-wrap: wrap;
  }
  .amp-locate-btn {
    width: 100%;
    justify-content: center;
  }
  .amp-canvas-wrap {
    height: 220px;
  }
}
</style>
