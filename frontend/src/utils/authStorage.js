const TOKEN_KEY = 'token'
const USER_KEY = 'userInfo'
const SESSION_COOKIE = 'zzx_auth_session'

function hasSessionCookie() {
  if (typeof document === 'undefined') return true
  return document.cookie.split(';').some((part) => part.trim() === `${SESSION_COOKIE}=1`)
}

function setSessionCookie() {
  if (typeof document === 'undefined') return
  document.cookie = `${SESSION_COOKIE}=1; path=/; SameSite=Lax`
}

function clearSessionCookie() {
  if (typeof document === 'undefined') return
  document.cookie = `${SESSION_COOKIE}=; path=/; Max-Age=0; SameSite=Lax`
}

export function clearAuth() {
  try {
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
  } catch {}
  clearSessionCookie()
}

export function getAuthToken() {
  try {
    const token = localStorage.getItem(TOKEN_KEY) || ''
    if (!token) return ''
    if (!hasSessionCookie()) {
      clearAuth()
      return ''
    }
    return token
  } catch {
    return ''
  }
}

export function getAuthUserInfo() {
  if (!getAuthToken()) return null
  try {
    const raw = localStorage.getItem(USER_KEY)
    return raw ? JSON.parse(raw) : null
  } catch {
    return null
  }
}

export function saveAuth(token, userInfo) {
  try {
    localStorage.setItem(TOKEN_KEY, token)
    localStorage.setItem(USER_KEY, JSON.stringify(userInfo))
  } catch {}
  setSessionCookie()
}

export function saveAuthUserInfo(userInfo) {
  try {
    localStorage.setItem(USER_KEY, JSON.stringify(userInfo))
  } catch {}
}
