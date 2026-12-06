import { ref, watch } from 'vue'
import { defineStore } from 'pinia'
import request from '@/api/request'
import { useUserStore } from '@/stores/user'
import { createFavoriteActions } from '@/utils/interactions'

export const useFavoritesStore = defineStore('favorites', () => {
  const user = useUserStore()
  const state = ref({ ids: new Set(), pending: new Set(), revision: 0, ready: false, loading: false })
  let flight
  watch(() => user.token, () => {
    state.value = { ids: new Set(), pending: new Set(), revision: 0, ready: false, loading: false }
    flight = null
  }, { flush: 'sync' })
  async function ensure(force = false) {
    if (!user.isLogin) return
    if (flight) return flight
    if (state.value.pending.size || (state.value.ready && !force)) return
    const current = state.value, revision = current.revision
    current.loading = true
    const task = (async () => {
      const ids = new Set()
      let page = 1, total = Infinity, count = 0
      while (count < total) {
        const result = await request.get('/favorites', { params: { page, size: 100 }, silent: true })
        result.list.forEach(item => ids.add(Number(item.id)))
        count += result.list.length; total = result.total; page++
        if (!result.list.length) break
      }
      if (state.value === current && current.revision === revision) {
        current.ids = ids; current.ready = true
      }
    })()
    flight = task
    try { await task } finally {
      current.loading = false
      if (flight === task) flight = null
    }
  }
  async function toggle(id) {
    await ensure()
    if (!user.isLogin) return
    return createFavoriteActions(state.value, (itemId, add) =>
      request[add ? 'post' : 'delete']('/favorites/' + itemId)).toggle(id)
  }
  return { state, ensure, toggle }
})
