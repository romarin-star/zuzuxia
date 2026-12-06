import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { clearAuth, getAuthToken, getAuthUserInfo, saveAuth } from '../src/utils/authStorage.js'

function createMockBrowser() {
  const store = new Map()
  let cookieJar = ''
  globalThis.localStorage = {
    getItem: (k) => (store.has(k) ? store.get(k) : null),
    setItem: (k, v) => store.set(k, String(v)),
    removeItem: (k) => store.delete(k)
  }
  globalThis.document = {
    get cookie() {
      return cookieJar
    },
    set cookie(val) {
      const [pair, ...attrs] = String(val).split(';').map((s) => s.trim())
      const [name, value = ''] = pair.split('=')
      const entries = new Map(
        cookieJar
          .split(';')
          .map((s) => s.trim())
          .filter(Boolean)
          .map((s) => {
            const idx = s.indexOf('=')
            return [s.slice(0, idx), s.slice(idx + 1)]
          })
      )
      if (attrs.some((a) => a.toLowerCase() === 'max-age=0')) {
        entries.delete(name)
      } else {
        entries.set(name, value)
      }
      cookieJar = [...entries.entries()].map(([k, v]) => `${k}=${v}`).join('; ')
    }
  }
  return {
    resetSessionCookies() {
      cookieJar = ''
    }
  }
}

test('authStorage clears stale token on a fresh browser session and keeps login within the session', () => {
  const env = createMockBrowser()

  // Simulate leftover localStorage token from a previous browser session (no session cookie)
  globalThis.localStorage.setItem('token', 'stale-token')
  globalThis.localStorage.setItem('userInfo', JSON.stringify({ id: 1, username: 'demo01' }))
  assert.equal(getAuthToken(), '')
  assert.equal(getAuthUserInfo(), null)
  assert.equal(globalThis.localStorage.getItem('token'), null)

  // After login, token and userInfo persist within the browser session
  saveAuth('fresh-token', { id: 2, username: 'demo01', role: 'USER' })
  assert.equal(getAuthToken(), 'fresh-token')
  assert.deepEqual(getAuthUserInfo(), { id: 2, username: 'demo01', role: 'USER' })

  // Closing the browser clears session cookies; next open returns to guest state
  env.resetSessionCookies()
  assert.equal(getAuthToken(), '')
  assert.equal(getAuthUserInfo(), null)

  // Explicit clearAuth clears both storage and cookie
  saveAuth('another-token', { id: 3, username: 'admin', role: 'ADMIN' })
  clearAuth()
  assert.equal(getAuthToken(), '')
})

test('router keeps homepage public and redirects follows, favorites and messages to dedicated login page', () => {
  const routerSource = readFileSync(new URL('../src/router/index.js', import.meta.url), 'utf8')
  assert.match(routerSource, /name:\s*'home'[\s\S]*?requiresAuth:\s*false/)
  assert.match(routerSource, /path:\s*'follows'[\s\S]*?请先登录后查看关注列表/)
  assert.match(routerSource, /path:\s*'favorites'[\s\S]*?请先登录后查看收藏列表/)
  assert.match(routerSource, /path:\s*'messages'[\s\S]*?请先登录后查看消息/)
  assert.match(routerSource, /path:\s*'\/login'[\s\S]*?redirect:\s*to\.fullPath/)
})

test('UserLayout shows a login button when logged out and opens login modal on click', () => {
  const layoutSource = readFileSync(new URL('../src/layouts/UserLayout.vue', import.meta.url), 'utf8')
  assert.match(layoutSource, /<button[\s\S]*?v-else[\s\S]*?@click="openLogin"[\s\S]*?>登录<\/button>/)
  assert.match(layoutSource, /authModal\.open\(\)/)
})

test('ItemDetail opens login modal when unauthenticated user clicks rent', () => {
  const detailSource = readFileSync(new URL('../src/views/user/ItemDetail.vue', import.meta.url), 'utf8')
  assert.match(detailSource, /async function rent\(\)[\s\S]*?authModal\.open\(\{\s*reason:\s*'请先登录后再租用物品'\s*\}\)/)
})
