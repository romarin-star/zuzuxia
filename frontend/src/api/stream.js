/**
 * SSE 订阅（基于 fetch ReadableStream，页内共享单条长连接）。
 *
 * 设计要点：
 *  1) 同一个浏览器标签页内（UserLayout / Messages / AdminLayout）共享同一条 /api/chat/stream 连接，
 *     避免多开 SSE 挤占浏览器 HTTP/1.1 同源 6 连接上限导致请求挂起；
 *  2) 通过 Authorization: Bearer 请求头鉴权，准确识别 401 / 账号封禁（1009）；
 *  3) 配合服务端 15s 心跳注释（:ping）实现 40s 超时看门狗：代理/网络静默断链时自动重连并触发 onReconnect 补拉；
 *  4) 监听网络恢复（online）与标签页切回前台（visibilitychange），掉线后第一时间重连。
 */

import { getAuthToken } from '@/utils/authStorage'
import { handleUnauthorized } from '@/api/request'

const EVENTS = new Set([
  'connected',
  'message',
  'read',
  'follow',
  'recall',
  'recall_dismiss',
  'message_deleted',
  'conversation_hidden',
  'conversation',
  'order',
  'item_audit',
  'notification',
])

const STALE_TIMEOUT_MS = 40000
const WATCHDOG_INTERVAL_MS = 10000
const HIDDEN_PAUSE_DELAY_MS = 5000

const subscribers = new Set()
let controller = null
let reconnectTimer = null
let watchdogTimer = null
let hiddenPauseTimer = null
let activeToken = ''
let currentStatus = 'offline'
let hasConnectedOnce = false
let attempt = 0
let lastActivityAt = 0
let connectionGen = 0
let lifecycleBound = false

function notifyStatus(next) {
  currentStatus = next
  for (const sub of subscribers) {
    try {
      sub.onStatus?.(next)
    } catch {}
  }
}

function notifyEvent(name, data) {
  for (const sub of subscribers) {
    try {
      sub.onEvent?.(name, data)
    } catch (err) {
      console.warn('[stream] 订阅者处理事件异常', name, err)
    }
  }
}

function notifyReconnect() {
  for (const sub of subscribers) {
    try {
      sub.onReconnect?.()
    } catch {}
  }
}

function stopWatchdog() {
  if (watchdogTimer) {
    clearInterval(watchdogTimer)
    watchdogTimer = null
  }
}

function startWatchdog() {
  stopWatchdog()
  watchdogTimer = setInterval(() => {
    if (!subscribers.size) {
      stopWatchdog()
      return
    }
    if (currentStatus === 'online' && lastActivityAt && Date.now() - lastActivityAt > STALE_TIMEOUT_MS) {
      // 超过 40s 未收到任何字节（含服务端 15s 心跳），判定为半开死连接，立即重连
      forceReconnect()
    }
  }, WATCHDOG_INTERVAL_MS)
}

function abortCurrent() {
  connectionGen++
  clearTimeout(reconnectTimer)
  reconnectTimer = null
  clearTimeout(hiddenPauseTimer)
  hiddenPauseTimer = null
  if (controller) {
    controller.abort()
    controller = null
  }
}

function forceReconnect() {
  if (!subscribers.size) return
  abortCurrent()
  attempt = 0
  connect()
}

function scheduleReconnect() {
  if (!subscribers.size) return
  const delay = Math.min(1000 * Math.pow(2, attempt), 12000)
  attempt = Math.min(attempt + 1, 4)
  clearTimeout(reconnectTimer)
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null
    if (subscribers.size) connect()
  }, delay)
}

function dispatchBlock(block) {
  let eventName = 'message'
  const dataLines = []
  for (const rawLine of block.split('\n')) {
    const line = rawLine.replace(/\r$/, '')
    if (!line || line.startsWith(':')) continue
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trimStart())
    }
  }
  if (!dataLines.length && eventName !== 'connected') return
  if (eventName === 'connected') {
    attempt = 0
    if (currentStatus !== 'online') {
      const wasReconnect = hasConnectedOnce
      hasConnectedOnce = true
      notifyStatus('online')
      if (wasReconnect) notifyReconnect()
    }
    return
  }
  if (!EVENTS.has(eventName)) return
  const payload = dataLines.join('\n')
  try {
    const data = payload ? JSON.parse(payload) : null
    notifyEvent(eventName, data)
  } catch (err) {
    console.warn('[stream] 事件解析失败', eventName, err)
  }
}

async function connect() {
  if (!subscribers.size) return
  const token = getAuthToken()
  if (!token) {
    activeToken = ''
    hasConnectedOnce = false
    stopWatchdog()
    notifyStatus('offline')
    return
  }

  if (token !== activeToken) {
    activeToken = token
    hasConnectedOnce = false
    attempt = 0
  }

  const gen = ++connectionGen
  clearTimeout(reconnectTimer)
  reconnectTimer = null
  if (controller) {
    controller.abort()
    controller = null
  }

  notifyStatus('connecting')
  const localController = new AbortController()
  controller = localController

  try {
    const res = await fetch('/api/chat/stream', {
      method: 'GET',
      headers: {
        Authorization: `Bearer ${token}`,
        Accept: 'text/event-stream',
        'Cache-Control': 'no-cache',
      },
      cache: 'no-store',
      signal: localController.signal,
    })

    if (gen !== connectionGen || !subscribers.size) return

    const ct = (res.headers.get('content-type') || '').toLowerCase()
    if (res.status === 401 || ct.includes('application/json')) {
      let json = null
      try {
        json = await res.json()
      } catch {}
      notifyStatus('offline')
      if (res.status === 401 || json?.code === 401 || json?.code === 1009) {
        abortCurrent()
        activeToken = ''
        hasConnectedOnce = false
        stopWatchdog()
        handleUnauthorized(json?.message || '登录已过期，请重新登录')
        return
      }
      scheduleReconnect()
      return
    }

    if (!res.ok || !res.body) {
      notifyStatus('offline')
      scheduleReconnect()
      return
    }

    const wasReconnect = hasConnectedOnce
    hasConnectedOnce = true
    attempt = 0
    lastActivityAt = Date.now()
    startWatchdog()
    notifyStatus('online')
    if (wasReconnect) notifyReconnect()

    const reader = res.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''

    while (gen === connectionGen && subscribers.size) {
      const { value, done } = await reader.read()
      if (done) break
      lastActivityAt = Date.now()
      buffer += decoder.decode(value, { stream: true })
      const normalized = buffer.replace(/\r\n/g, '\n')
      const parts = normalized.split('\n\n')
      buffer = parts.pop() || ''
      for (const part of parts) {
        if (part.trim()) dispatchBlock(part)
      }
    }

    if (gen === connectionGen && subscribers.size) {
      if (controller === localController) controller = null
      notifyStatus('offline')
      scheduleReconnect()
    }
  } catch (err) {
    if (controller === localController) controller = null
    if (gen !== connectionGen || !subscribers.size || err?.name === 'AbortError') return
    notifyStatus('offline')
    scheduleReconnect()
  } finally {
    if (controller === localController) controller = null
  }
}

function onNetworkOnline() {
  if (!subscribers.size) return
  if (typeof document !== 'undefined' && document.hidden) return
  if (currentStatus !== 'online') {
    forceReconnect()
  }
}

function onVisibilityChange() {
  if (typeof document === 'undefined' || !subscribers.size) return
  if (document.hidden) {
    // 后台标签页延迟释放 SSE，避免多个新标签页同时占满浏览器 HTTP/1.1 同源 6 连接上限
    clearTimeout(hiddenPauseTimer)
    hiddenPauseTimer = setTimeout(() => {
      hiddenPauseTimer = null
      if (document.hidden && subscribers.size) {
        abortCurrent()
        stopWatchdog()
        notifyStatus('offline')
      }
    }, HIDDEN_PAUSE_DELAY_MS)
    return
  }
  clearTimeout(hiddenPauseTimer)
  hiddenPauseTimer = null
  const stale = lastActivityAt && Date.now() - lastActivityAt > STALE_TIMEOUT_MS
  if (currentStatus !== 'online' || stale) {
    forceReconnect()
  }
}

function onPageUnload() {
  abortCurrent()
  stopWatchdog()
  currentStatus = 'offline'
}

function onPageShow(event) {
  if (event?.persisted && subscribers.size && !document.hidden) {
    forceReconnect()
  }
}

function bindLifecycle() {
  if (lifecycleBound || typeof window === 'undefined') return
  lifecycleBound = true
  window.addEventListener('online', onNetworkOnline)
  window.addEventListener('focus', onVisibilityChange)
  window.addEventListener('pagehide', onPageUnload)
  window.addEventListener('beforeunload', onPageUnload)
  window.addEventListener('pageshow', onPageShow)
  document.addEventListener('visibilitychange', onVisibilityChange)
}

function unbindLifecycle() {
  if (!lifecycleBound || typeof window === 'undefined') return
  lifecycleBound = false
  clearTimeout(hiddenPauseTimer)
  hiddenPauseTimer = null
  window.removeEventListener('online', onNetworkOnline)
  window.removeEventListener('focus', onVisibilityChange)
  window.removeEventListener('pagehide', onPageUnload)
  window.removeEventListener('beforeunload', onPageUnload)
  window.removeEventListener('pageshow', onPageShow)
  document.removeEventListener('visibilitychange', onVisibilityChange)
}

export function createStream({ onEvent, onStatus, onReconnect } = {}) {
  const sub = { onEvent, onStatus, onReconnect }
  subscribers.add(sub)
  bindLifecycle()

  const latestToken = getAuthToken()
  if (!latestToken) {
    abortCurrent()
    activeToken = ''
    hasConnectedOnce = false
    stopWatchdog()
    notifyStatus('offline')
  } else if (latestToken !== activeToken || (!controller && currentStatus !== 'online')) {
    connect()
  } else if (reconnectTimer && currentStatus === 'offline') {
    forceReconnect()
  } else {
    sub.onStatus?.(currentStatus)
  }

  let closed = false
  return {
    close() {
      if (closed) return
      closed = true
      subscribers.delete(sub)
      if (!subscribers.size) {
        abortCurrent()
        stopWatchdog()
        unbindLifecycle()
        activeToken = ''
        hasConnectedOnce = false
        currentStatus = 'offline'
      }
    },
  }
}
