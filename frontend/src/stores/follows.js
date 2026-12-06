import { computed, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { chatApi } from '@/api/chat'
import { useUserStore } from '@/stores/user'

export const useFollowsStore = defineStore('follows', () => {
  const user = useUserStore()
  const state = ref({
    ids: new Set(),
    list: [],
    pending: new Set(),
    revision: 0,
    ready: false,
    loading: false,
  })

  let flight = null

  watch(
    () => user.token,
    () => {
      state.value = {
        ids: new Set(),
        list: [],
        pending: new Set(),
        revision: 0,
        ready: false,
        loading: false,
      }
      flight = null
    },
    { flush: 'sync' }
  )

  const count = computed(() => state.value.ids.size)

  async function ensure(force = false, config = { silent: true }) {
    if (!user.isLogin) return []
    if (flight) return flight
    if (state.value.pending.size || (state.value.ready && !force)) {
      return state.value.list
    }
    const current = state.value
    const revision = current.revision
    current.loading = true
    const task = (async () => {
      const rows = await chatApi.listFollows(config)
      const list = Array.isArray(rows) ? rows : []
      const ids = new Set(list.map((u) => Number(u.userId)).filter((id) => Number.isFinite(id) && id > 0))
      if (state.value === current && current.revision === revision) {
        current.ids = ids
        current.list = list
        current.ready = true
      }
      return current.list
    })()
    flight = task
    try {
      return await task
    } finally {
      current.loading = false
      if (flight === task) flight = null
    }
  }

  function isFollowing(userId, fallback = false) {
    if (!user.isLogin || userId == null) return false
    const uid = Number(userId)
    if (!Number.isFinite(uid) || uid <= 0) return false
    if (Number(user.userInfo?.id) === uid) return false
    if (state.value.ready) return state.value.ids.has(uid)
    return state.value.ids.has(uid) || Boolean(fallback)
  }

  async function setFollowing(userId, targetFollowing) {
    if (!user.isLogin) return null
    const uid = Number(userId)
    if (!Number.isFinite(uid) || uid <= 0) return null
    if (state.value.pending.has(uid)) return null

    const wasReady = state.value.ready
    state.value.pending.add(uid)
    state.value.revision++
    let shouldRefreshList = !wasReady
    try {
      const res = targetFollowing ? await chatApi.follow(uid) : await chatApi.unfollow(uid)
      const nowFollowing = Boolean(res?.following)
      if (nowFollowing) {
        state.value.ids.add(uid)
        shouldRefreshList = true
      } else {
        state.value.ids.delete(uid)
        state.value.list = state.value.list.filter((u) => Number(u.userId) !== uid)
      }
      if (wasReady) state.value.ready = true
      return res
    } finally {
      state.value.pending.delete(uid)
      state.value.revision++
      if (shouldRefreshList) {
        ensure(true, { silent: true }).catch(() => {})
      }
    }
  }

  async function toggle(userId, fallback = false) {
    if (!state.value.ready && user.isLogin) {
      await ensure(false, { silent: true }).catch(() => {})
    }
    return setFollowing(userId, !isFollowing(userId, fallback))
  }

  function syncFromEvent(userId, following, followers) {
    const uid = Number(userId)
    if (!Number.isFinite(uid) || uid <= 0) return
    state.value.revision++
    if (following) {
      state.value.ids.add(uid)
      const existing = state.value.list.find((u) => Number(u.userId) === uid)
      if (existing && followers != null) {
        existing.followers = followers
      } else if (!existing) {
        ensure(true, { silent: true }).catch(() => {})
      }
    } else {
      state.value.ids.delete(uid)
      state.value.list = state.value.list.filter((u) => Number(u.userId) !== uid)
    }
    state.value.ready = true
  }

  return {
    state,
    count,
    ensure,
    isFollowing,
    setFollowing,
    toggle,
    syncFromEvent,
  }
})
