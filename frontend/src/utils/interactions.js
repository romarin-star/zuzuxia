export const SEARCH_HISTORY_KEY = 'zuzuxia.search-history.v1'
function clean(values) {
  return [...new Set((Array.isArray(values) ? values : [])
    .filter(value => typeof value === 'string')
    .map(value => value.trim().slice(0, 80)).filter(Boolean))].slice(0, 6)
}
export function addSearch(history, keyword) {
  return clean([keyword, ...clean(history)])
}
export function readSearches(storage) {
  try { return clean(JSON.parse(storage.getItem(SEARCH_HISTORY_KEY) || '[]')) }
  catch { return [] }
}
export function saveSearches(storage, history) {
  try { storage.setItem(SEARCH_HISTORY_KEY, JSON.stringify(clean(history))) } catch {}
}
export function createFavoriteActions(state, write) {
  return {
    async toggle(id) {
      id = Number(id)
      if (state.pending.has(id)) return
      state.pending.add(id)
      state.revision = (state.revision || 0) + 1
      const add = !state.ids.has(id)
      try {
        await write(id, add)
        if (add) state.ids.add(id)
        else state.ids.delete(id)
        return add
      } finally {
        state.pending.delete(id)
        state.revision++
      }
    }
  }
}
