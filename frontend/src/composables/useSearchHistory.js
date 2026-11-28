import { ref } from 'vue'
import { addSearch, readSearches, saveSearches } from '@/utils/interactions'
const history = ref([])
function storage() { try { return window.localStorage } catch { return null } }
export function useSearchHistory() {
  history.value = readSearches(storage())
  function remember(keyword) {
    history.value = addSearch(history.value, keyword)
    saveSearches(storage(), history.value)
  }
  function clear() { history.value = []; saveSearches(storage(), []) }
  return { history, remember, clear }
}
