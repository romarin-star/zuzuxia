import test from 'node:test'
import assert from 'node:assert/strict'
import {
  browserGcjPosition,
  buildGeocodeCandidates,
  cleanAddressForGeocode,
  gcj02ToWgs84,
  locateCurrentPosition,
  outOfChina,
  wgs84ToGcj02
} from '../src/utils/geo.js'

test('outOfChina detects China vs overseas coordinates', () => {
  assert.equal(outOfChina(27.8862, 102.2641), false)
  assert.equal(outOfChina(34.0544, -118.244), true)
})

test('wgs84ToGcj02 and gcj02ToWgs84 round-trip closely inside China', () => {
  const gcj = wgs84ToGcj02(30.6586, 104.0648)
  const back = gcj02ToWgs84(gcj.latitude, gcj.longitude)
  assert.ok(Math.abs(back.latitude - 30.6586) < 0.0002)
  assert.ok(Math.abs(back.longitude - 104.0648) < 0.0002)
})

test('locateCurrentPosition falls back to domestic IP when browser geolocation fails', async () => {
  const origNav = globalThis.navigator
  const origFetch = globalThis.fetch
  try {
    Object.defineProperty(globalThis, 'navigator', {
      configurable: true,
      value: {
        userAgent: 'Mozilla/5.0 (Windows NT 10.0)',
        geolocation: {
          getCurrentPosition(_ok, fail) {
            fail({ code: 3 })
          }
        }
      }
    })
    globalThis.fetch = async () => ({
      ok: true,
      json: async () => ({
        code: 200,
        data: {
          latitude: 30.6586,
          longitude: 104.0648,
          province: '四川省',
          city: '成都市',
          region: '四川省 成都市'
        }
      })
    })

    const res = await locateCurrentPosition({ browserTimeout: 200, ipTimeout: 200 })
    assert.equal(res.source, 'ip')
    assert.equal(res.region, '四川省 成都市')
    assert.equal(res.browserErrorCode, 3)
    assert.equal(res.vpnMismatch, false)
  } finally {
    Object.defineProperty(globalThis, 'navigator', { configurable: true, value: origNav })
    globalThis.fetch = origFetch
  }
})

test('locateCurrentPosition prefers domestic IP when browser returns overseas VPN coords', async () => {
  const origNav = globalThis.navigator
  const origFetch = globalThis.fetch
  try {
    Object.defineProperty(globalThis, 'navigator', {
      configurable: true,
      value: {
        userAgent: 'Mozilla/5.0 (Windows NT 10.0)',
        geolocation: {
          getCurrentPosition(ok) {
            ok({ coords: { latitude: 34.0544, longitude: -118.244, accuracy: 5000 } })
          }
        }
      }
    })
    globalThis.fetch = async () => ({
      ok: true,
      json: async () => ({
        code: 200,
        data: {
          latitude: 27.88157,
          longitude: 102.267712,
          province: '四川省',
          city: '凉山彝族自治州',
          region: '四川省 凉山彝族自治州'
        }
      })
    })

    const res = await locateCurrentPosition({ browserTimeout: 200, ipTimeout: 200 })
    assert.equal(res.source, 'ip')
    assert.equal(res.vpnMismatch, true)
    assert.equal(res.region, '四川省 凉山彝族自治州')
  } finally {
    Object.defineProperty(globalThis, 'navigator', { configurable: true, value: origNav })
    globalThis.fetch = origFetch
  }
})

test('locateCurrentPosition triggers hard timeout when browser geolocation never responds', async () => {
  const origNav = globalThis.navigator
  const origFetch = globalThis.fetch
  try {
    Object.defineProperty(globalThis, 'navigator', {
      configurable: true,
      value: {
        userAgent: 'Mozilla/5.0 (Windows NT 10.0)',
        geolocation: {
          getCurrentPosition() {
            // simulate hung permission prompt / blocked Google Location Service
          }
        }
      }
    })
    globalThis.fetch = async () => ({
      ok: true,
      json: async () => ({
        code: 200,
        data: {
          latitude: 30.6586,
          longitude: 104.0648,
          province: '四川省',
          city: '成都市',
          region: '四川省 成都市'
        }
      })
    })

    const t0 = Date.now()
    const res = await locateCurrentPosition({ browserTimeout: 100, ipTimeout: 200 })
    assert.ok(Date.now() - t0 < 1500)
    assert.equal(res.source, 'ip')
    assert.equal(res.browserErrorCode, 3)
  } finally {
    Object.defineProperty(globalThis, 'navigator', { configurable: true, value: origNav })
    globalThis.fetch = origFetch
  }
})

test('browserGcjPosition requests high accuracy and skips the wait when permission is denied', async () => {
  const origNav = globalThis.navigator
  try {
    let capturedOptions = null
    Object.defineProperty(globalThis, 'navigator', {
      configurable: true,
      value: {
        userAgent: 'Mozilla/5.0 (Windows NT 10.0)',
        permissions: { query: async () => ({ state: 'prompt' }) },
        geolocation: {
          getCurrentPosition(_ok, _fail, options) {
            capturedOptions = options
          }
        }
      }
    })
    browserGcjPosition(100)
    await new Promise((r) => setTimeout(r, 20))
    assert.equal(capturedOptions?.enableHighAccuracy, true)

    Object.defineProperty(globalThis, 'navigator', {
      configurable: true,
      value: {
        userAgent: 'Mozilla/5.0 (Windows NT 10.0)',
        permissions: { query: async () => ({ state: 'denied' }) },
        geolocation: {
          getCurrentPosition() {
            throw new Error('denied permission must not call getCurrentPosition')
          }
        }
      }
    })
    const t0 = Date.now()
    const res = await browserGcjPosition(3000)
    assert.equal(res.ok, false)
    assert.equal(res.errorCode, 1)
    assert.ok(Date.now() - t0 < 200)
  } finally {
    Object.defineProperty(globalThis, 'navigator', { configurable: true, value: origNav })
  }
})

test('buildGeocodeCandidates strips express tags and extracts trailing campus/POI after road number', () => {
  assert.equal(
    cleanAddressForGeocode('安宁镇学府路24号西昌学院北校区#9GYM11'),
    '安宁镇学府路24号西昌学院北校区'
  )

  const candidates = buildGeocodeCandidates(
    '四川省 凉山彝族自治州 西昌市',
    '安宁镇学府路24号西昌学院北校区#9GYM11'
  )
  const queries = candidates.map((c) => c.q)
  assert.equal(queries[0], '四川省 凉山彝族自治州 西昌市 安宁镇学府路24号西昌学院北校区')
  assert.equal(queries[1], '四川省 凉山彝族自治州 西昌市 西昌学院北校区')
  assert.ok(queries.includes('四川省 凉山彝族自治州 西昌市 学府路24号西昌学院北校区'))
  assert.ok(queries.every((q) => q.startsWith('四川省 凉山彝族自治州 西昌市')))
})
