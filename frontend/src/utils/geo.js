/**
 * 坐标工具：浏览器定位拿到的是 WGS-84，地图用的是 GCJ-02，直接混用会偏 300–500 米。
 */

/** WGS-84 → GCJ-02（国测局坐标），标准偏移算法 */
export function wgs84ToGcj02(latitude, longitude) {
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

/** GCJ-02（国测局坐标）→ WGS-84（用于与国际坐标地理编码服务对齐） */
export function gcj02ToWgs84(latitude, longitude) {
  const g = wgs84ToGcj02(latitude, longitude)
  return {
    latitude: latitude * 2 - g.latitude,
    longitude: longitude * 2 - g.longitude
  }
}

/** 取当前定位并转换成 GCJ-02；失败返回 null，不抛错 */
export function currentGcjPosition(timeout = 8000) {
  return new Promise((resolve) => {
    if (!navigator.geolocation) return resolve(null)
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const g = wgs84ToGcj02(pos.coords.latitude, pos.coords.longitude)
        resolve({ lat: Number(g.latitude.toFixed(6)), lng: Number(g.longitude.toFixed(6)) })
      },
      () => resolve(null),
      { timeout, maximumAge: 60000 }
    )
  })
}

export const isMobileUA = () => /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent)
