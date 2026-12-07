/**
 * 坐标与定位工具：
 * 1. 浏览器原生定位（WGS-84 自动转 GCJ-02），带 JS 硬超时保护，避免权限弹窗或海外定位服务挂起导致界面卡死；
 * 2. 当桌面浏览器在无代理环境下无法连接定位服务、或定位到海外代理节点时，自动降级到后端国内 IP 定位兜底（/api/geo/locate）。
 */

export const outOfChina = (lat, lng) => lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271

/** WGS-84 → GCJ-02（国测局坐标），标准偏移算法 */
export function wgs84ToGcj02(latitude, longitude) {
  const PI = Math.PI
  const a = 6378245.0
  const ee = 0.00669342162296594323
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

/** GCJ-02（国测局坐标）→ WGS-84（用于与国际坐标地理编码服务对齐） */
export function gcj02ToWgs84(latitude, longitude) {
  const g = wgs84ToGcj02(latitude, longitude)
  return {
    latitude: latitude * 2 - g.latitude,
    longitude: longitude * 2 - g.longitude
  }
}

export const isMobileUA = () =>
  typeof navigator !== 'undefined' && /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent || '')

/** 仅调用浏览器原生定位（带 JS 硬超时保护，避免无限卡死） */
export function browserGcjPosition(timeout = 5000) {
  return new Promise((resolve) => {
    if (typeof navigator === 'undefined' || !navigator.geolocation) {
      return resolve({ ok: false, errorCode: 0 })
    }
    let settled = false
    const done = (val) => {
      if (settled) return
      settled = true
      clearTimeout(guard)
      resolve(val)
    }
    const guard = setTimeout(() => done({ ok: false, errorCode: 3 }), timeout + 500)

    const request = () => {
      try {
        navigator.geolocation.getCurrentPosition(
          (pos) => {
            const rawLat = Number(pos?.coords?.latitude)
            const rawLng = Number(pos?.coords?.longitude)
            if (!Number.isFinite(rawLat) || !Number.isFinite(rawLng)) {
              return done({ ok: false, errorCode: 2 })
            }
            const outside = outOfChina(rawLat, rawLng)
            const g = wgs84ToGcj02(rawLat, rawLng)
            done({
              ok: true,
              lat: Number(g.latitude.toFixed(6)),
              lng: Number(g.longitude.toFixed(6)),
              accuracy: Number.isFinite(pos?.coords?.accuracy) ? Math.round(pos.coords.accuracy) : null,
              outsideChina: outside
            })
          },
          (err) => done({ ok: false, errorCode: err?.code ?? 2 }),
          {
            // 必须开高精度：桌面浏览器关掉高精度时会走 Google 网络定位服务（国内直连不通，必然超时），
            // 开启后浏览器会改用系统位置平台（Windows 定位 / Wi-Fi 热点），才有可能拿到真实坐标。
            enableHighAccuracy: true,
            timeout,
            maximumAge: 60000
          }
        )
      } catch {
        done({ ok: false, errorCode: 2 })
      }
    }

    // 已被用户「阻止」时立刻返回，不用白等 5 秒超时（Chrome 不会再次弹窗，只能去站点设置里改）
    const perm = navigator.permissions?.query?.({ name: 'geolocation' })
    if (perm && typeof perm.then === 'function') {
      perm
        .then((status) => {
          if (status?.state === 'denied') done({ ok: false, errorCode: 1 })
          else request()
        })
        .catch(request)
    } else {
      request()
    }
  })
}

/** 调用后端国内直连 IP 定位接口作为兜底（无代理也可快速返回） */
export async function ipGcjPosition(timeout = 4500) {
  if (typeof fetch !== 'function') return null
  const ctrl = typeof AbortController !== 'undefined' ? new AbortController() : null
  const timer = ctrl ? setTimeout(() => ctrl.abort(), timeout) : null
  try {
    const resp = await fetch('/api/geo/locate', {
      method: 'GET',
      headers: { Accept: 'application/json' },
      signal: ctrl?.signal
    })
    if (!resp.ok) return null
    const body = await resp.json()
    const data = body?.code === 200 ? body.data : body
    const lat = Number(data?.latitude)
    const lng = Number(data?.longitude)
    if (!Number.isFinite(lat) || !Number.isFinite(lng)) return null
    return {
      lat: Number(lat.toFixed(6)),
      lng: Number(lng.toFixed(6)),
      province: String(data?.province || '').trim(),
      city: String(data?.city || '').trim(),
      region: String(data?.region || '').trim(),
      source: 'ip',
      accuracy: 'city'
    }
  } catch {
    return null
  } finally {
    if (timer) clearTimeout(timer)
  }
}

/**
 * 综合定位：优先浏览器精确定位（5 秒硬超时），失败/超时或落到海外代理节点时自动降级为国内 IP 定位。
 */
export async function locateCurrentPosition({ browserTimeout = 5000, ipTimeout = 4500 } = {}) {
  const browser = await browserGcjPosition(browserTimeout)
  if (browser.ok && !browser.outsideChina) {
    return {
      lat: browser.lat,
      lng: browser.lng,
      source: 'browser',
      accuracy: browser.accuracy
    }
  }

  const ipPos = await ipGcjPosition(ipTimeout)
  if (ipPos && !outOfChina(ipPos.lat, ipPos.lng)) {
    return {
      ...ipPos,
      browserErrorCode: browser.ok ? null : browser.errorCode,
      vpnMismatch: Boolean(browser.ok && browser.outsideChina)
    }
  }

  if (browser.ok) {
    return {
      lat: browser.lat,
      lng: browser.lng,
      source: 'browser',
      accuracy: browser.accuracy
    }
  }

  if (ipPos) {
    return {
      ...ipPos,
      browserErrorCode: browser.errorCode,
      vpnMismatch: false
    }
  }

  return {
    lat: null,
    lng: null,
    source: null,
    browserErrorCode: browser.errorCode
  }
}

/** 取当前定位并转换成 GCJ-02；失败返回 null，不抛错（供小地图导航等轻量调用） */
export async function currentGcjPosition(timeout = 6000) {
  const res = await locateCurrentPosition({
    browserTimeout: Math.min(timeout, 5000),
    ipTimeout: Math.min(timeout, 4000)
  })
  if (res?.lat != null && res?.lng != null) {
    return { lat: res.lat, lng: res.lng }
  }
  return null
}

/** 剥离楼栋单元房号、括号备注及电商物流编码（如 #9GYM11），用于提高地图正向定位准确度 */
export function cleanAddressForGeocode(text) {
  return String(text || '')
    .replace(/[#＃][A-Za-z0-9_-]+/g, ' ')
    .replace(/[（(][^）)]*[）)]/g, ' ')
    .replace(/[\/\\]+/g, ' ')
    .replace(/[A-Za-z]?\d+\s*(号楼|栋|幢|座|单元|层|楼|室|房|户|号院|排|宿舍).*$/g, '')
    .replace(/\s+/g, ' ')
    .trim()
}

export function mergeRegionAndAddress(regionText, addressText) {
  const reg = String(regionText || '').trim()
  const addr = String(addressText || '').replace(/[\/\\]+/g, ' ').replace(/\s+/g, ' ').trim()
  if (!reg) return addr
  if (!addr) return reg
  const compactReg = reg.replace(/\s+/g, '')
  const compactAddr = addr.replace(/\s+/g, '')
  if (compactAddr.startsWith(compactReg)) return addr
  return `${reg} ${addr}`
}

/**
 * 为中文地址生成由精准到兜底的正向地理编码候选序列：
 * - 自动剥离 #9GYM11 / 楼栋室号等非地图尾缀；
 * - 提取道路门牌后的具体地标/校区/小区名（如「安宁镇学府路24号西昌学院北校区」→「西昌学院北校区」）；
 * - 剥离镇/乡/街道前缀，避免编码器停在镇中心；
 * - 保留「所在地区」约束，防止跨城同名道路误匹配。
 */
export function buildGeocodeCandidates(regionText, addressText) {
  const reg = String(regionText || '').trim()
  const addr = String(addressText || '').trim()
  const cleaned = cleanAddressForGeocode(addr)
  const candidates = []
  const pushUnique = (q, expectExact) => {
    const s = String(q || '').replace(/\s+/g, ' ').trim()
    if (s && !candidates.some((c) => c.q === s)) candidates.push({ q: s, expectExact })
  }

  if (cleaned) {
    pushUnique(mergeRegionAndAddress(reg, cleaned), true)
  } else if (addr) {
    pushUnique(mergeRegionAndAddress(reg, addr), true)
  }

  const poiAfterNo = cleaned.match(/(?:路|街|大道|巷|弄|胡同|段|道)\s*\d+\s*号\s*([\u4e00-\u9fa5A-Za-z0-9·-]{2,})$/)
  if (poiAfterNo?.[1]) {
    pushUnique(mergeRegionAndAddress(reg, poiAfterNo[1]), true)
  }

  const withoutTown = cleaned
    .replace(/^[\u4e00-\u9fa5]{2,8}?(?:街道办事处|街道|开发区|高新区|示范区|工业园|镇|乡)\s*/, '')
    .trim()
  if (withoutTown && withoutTown !== cleaned) {
    pushUnique(mergeRegionAndAddress(reg, withoutTown), true)
  }

  const addrParts = cleaned.split(/\s+/).filter((p) => p.length >= 2)
  if (addrParts.length >= 2) {
    pushUnique(mergeRegionAndAddress(reg, addrParts[addrParts.length - 1]), true)
  }

  const roadOnly = (withoutTown || cleaned).match(
    /^([\u4e00-\u9fa5A-Za-z0-9]+?(?:路|街|大道|巷|弄|胡同|段|道)(?:\s*\d+\s*号)?)/
  )
  if (roadOnly?.[1] && roadOnly[1] !== cleaned && roadOnly[1] !== withoutTown) {
    pushUnique(mergeRegionAndAddress(reg, roadOnly[1]), true)
  }

  if (addr && !/[#＃]/.test(addr)) {
    pushUnique(mergeRegionAndAddress(reg, addr), true)
  }

  if (!reg && cleaned) pushUnique(cleaned, true)
  if (reg) pushUnique(reg, false)

  return candidates
}
