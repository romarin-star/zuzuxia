<script setup>
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import request from '@/api/request'
import { avatarUrl } from '@/utils/constants'
import { buildSearchSuggestions, suggestionAction } from '@/utils/searchSuggestions'

const props = defineProps({
  modelValue: { type: String, default: '' },
  categories: { type: Array, default: () => [] },
  placeholder: { type: String, default: '搜一搜 · 相机、帐篷、投影仪或用户昵称…' },
  buttonLabel: { type: String, default: '搜索' },
  ariaLabel: { type: String, default: '搜索物品或用户' }
})
const emit = defineEmits(['update:modelValue', 'search', 'category'])
const router = useRouter()
const root = ref(null), focused = ref(false), loading = ref(false), items = ref([]), users = ref([]), activeIndex = ref(-1)
let timer, requestId = 0
const panelId = 'smart-search-suggestions'
const keyword = computed({
  get: () => props.modelValue,
  set: value => emit('update:modelValue', value)
})
const suggestions = computed(() => buildSearchSuggestions(props.modelValue, props.categories, items.value, users.value))
const open = computed(() => focused.value && Boolean(props.modelValue.trim()))
const activeDescendant = computed(() => activeIndex.value >= 0 ? `${panelId}-${activeIndex.value}` : undefined)

async function loadSuggestions(term, id) {
  loading.value = true
  try {
    const [itemRes, userRes] = await Promise.all([
      request.get('/items', { params: { keyword: term, sort: 'hot', size: 5 }, silent: true }).catch(() => null),
      request.get('/users/search', { params: { keyword: term, limit: 3 }, silent: true }).catch(() => [])
    ])
    if (id === requestId) {
      items.value = itemRes?.list || []
      users.value = Array.isArray(userRes) ? userRes : []
    }
  } catch {
    if (id === requestId) {
      items.value = []
      users.value = []
    }
  } finally {
    if (id === requestId) loading.value = false
  }
}

watch(() => props.modelValue, value => {
  clearTimeout(timer)
  activeIndex.value = -1
  items.value = []
  users.value = []
  const term = String(value || '').trim()
  const id = ++requestId
  if (!term) { items.value = []; users.value = []; loading.value = false; return }
  timer = setTimeout(() => loadSuggestions(term, id), 180)
}, { immediate: true })

function choose(suggestion) {
  const action = suggestionAction(suggestion)
  close()
  if (action.type === 'category') emit('category', action.categoryId)
  else if (action.type === 'user') {
    router.push(`/credit/${action.userId}`)
  } else if (action.type === 'item') {
    const url = router.resolve(`/items/${action.itemId}`).href
    window.open(url, '_blank', 'noopener,noreferrer')
  } else emit('search', action.keyword)
}
function submit() {
  const term = props.modelValue.trim()
  if (term) { close(); emit('search', term) }
}
function close() {
  focused.value = false
  activeIndex.value = -1
  root.value?.querySelector('input')?.blur()
}
function onKeydown(event) {
  if (event.key === 'Escape') { close(); return }
  if (!open.value) return
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    activeIndex.value = (activeIndex.value + 1) % suggestions.value.length
  } else if (event.key === 'ArrowUp') {
    event.preventDefault()
    activeIndex.value = activeIndex.value <= 0 ? suggestions.value.length - 1 : activeIndex.value - 1
  } else if (event.key === 'Enter' && activeIndex.value >= 0) {
    event.preventDefault()
    choose(suggestions.value[activeIndex.value])
  }
}
function onFocusOut(event) {
  if (!root.value?.contains(event.relatedTarget)) focused.value = false
}
onUnmounted(() => { clearTimeout(timer); requestId++ })
</script>

<template>
  <div ref="root" class="smart-search" @focusin="focused = true" @focusout="onFocusOut" @keydown="onKeydown">
    <form class="ss-form" @submit.prevent="submit">
      <div class="ss-field">
        <el-icon class="ss-icon" aria-hidden="true"><Search /></el-icon>
        <input v-model="keyword" role="combobox" :aria-label="ariaLabel" :aria-expanded="open" :aria-controls="panelId" :aria-activedescendant="activeDescendant" aria-autocomplete="list" :placeholder="placeholder" autocomplete="off" />
        <button v-if="keyword" type="button" class="ss-clear" aria-label="清空搜索内容" @click="keyword = ''"><el-icon><CircleClose /></el-icon></button>
      </div>
      <button type="submit" class="ss-btn">{{ buttonLabel }} <el-icon><ArrowRight /></el-icon></button>
    </form>
    <div v-if="open" :id="panelId" class="ss-panel" role="listbox" aria-label="搜索建议">
      <div class="ss-heading"><span>智能搜索建议</span><span v-if="loading">正在匹配…</span></div>
      <button
        v-for="(suggestion, index) in suggestions"
        :key="suggestion.key"
        :id="`${panelId}-${index}`"
        type="button"
        role="option"
        :aria-selected="activeIndex === index"
        :class="['ss-option', { active: activeIndex === index }]"
        @mouseenter="activeIndex = index"
        @focus="activeIndex = index"
        @mousedown.prevent
        @click="choose(suggestion)"
      >
        <span class="ss-opt-icon" aria-hidden="true">
          <img v-if="suggestion.kind === 'user'" class="ss-user-avatar" :src="avatarUrl(suggestion.user?.avatar)" alt="" />
          <el-icon v-else><Search v-if="suggestion.kind === 'keyword'" /><CollectionTag v-else-if="suggestion.kind === 'category'" /><Goods v-else /></el-icon>
        </span>
        <span class="ss-opt-copy">
          <strong>{{ suggestion.label }}</strong>
          <small v-if="suggestion.kind === 'keyword'">查看全部匹配物品与用户</small>
          <small v-else-if="suggestion.kind === 'category'">在该分类中浏览</small>
          <small v-else-if="suggestion.kind === 'user'">用户 · 信用分 {{ suggestion.user?.creditScore ?? 80 }} · {{ suggestion.user?.itemCount || 0 }} 件在租</small>
          <small v-else>{{ suggestion.item.categoryName }} · ¥{{ Number(suggestion.item.dailyPrice).toFixed(2) }}/天</small>
        </span>
        <span class="ss-opt-action">{{ suggestion.kind === 'item' ? '新标签打开' : suggestion.kind === 'user' ? '进入主页' : '选择' }}</span>
      </button>
      <p v-if="!loading && suggestions.length === 1" class="ss-empty">暂无匹配建议，按回车搜索全部物品</p>
      <p class="ss-help">↑ ↓ 选择 · Enter 确认 · Esc 关闭</p>
    </div>
  </div>
</template>

<style scoped>
.smart-search { position: relative; width: 100%; z-index: 20; }

.ss-form {
  display: flex;
  width: 100%;
  flex: 1;
  background: #fff;
  padding: 6px;
  border: 1px solid var(--grover-border, #e7e7e7);
  border-radius: 999px;
  gap: 6px;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.04);
}

.ss-form:focus-within {
  border-color: #fe1251;
  box-shadow: 0 0 0 3px rgba(254, 18, 81, 0.1), 0 8px 24px rgba(0, 0, 0, 0.06);
}

.ss-field {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 1;
  padding: 0 12px;
}

.ss-icon { color: #a0a0a0; font-size: 18px; flex-shrink: 0; }

.ss-field input {
  width: 100%;
  min-width: 0;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--grover-ink, #282828);
  font: inherit;
  font-size: 14px;
}

.ss-field input::placeholder { color: #b0b0b0; }

.ss-clear {
  display: grid;
  place-items: center;
  flex: 0 0 auto;
  border: 0;
  background: transparent;
  color: #b0b0b0;
  cursor: pointer;
  padding: 4px;
}

.ss-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-width: 90px;
  justify-content: center;
  height: 38px;
  padding: 0 20px;
  border: 0;
  border-radius: 999px;
  background: #fe1251;
  color: #fff;
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: background 0.15s;
}

.ss-btn:hover { background: #d90b43; }

.ss-panel {
  position: absolute;
  top: calc(100% + 10px);
  left: 0;
  right: 0;
  background: #fff;
  border: 1px solid var(--grover-border, #e7e7e7);
  border-radius: 18px;
  padding: 8px;
  box-shadow: 0 16px 40px rgba(0, 0, 0, 0.12);
  z-index: 30;
}

.ss-heading {
  display: flex;
  justify-content: space-between;
  padding: 8px 12px 10px;
  color: var(--grover-subtle, #8a8a8a);
  font-size: 11px;
  letter-spacing: 0.05em;
}

.ss-option {
  display: flex;
  width: 100%;
  align-items: center;
  gap: 12px;
  border: 0;
  border-radius: 12px;
  background: transparent;
  padding: 10px 12px;
  color: var(--grover-ink, #282828);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.ss-option:hover,
.ss-option.active {
  background: var(--grover-surface, #f5f5f5);
}

.ss-opt-icon {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  flex: 0 0 auto;
  border-radius: 10px;
  background: var(--grover-surface, #f5f5f5);
  color: var(--grover-muted, #545454);
  overflow: hidden;
}

.ss-user-avatar {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.ss-opt-copy {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 2px;
}

.ss-opt-copy strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
}

.ss-opt-copy small {
  color: var(--grover-subtle, #8a8a8a);
  font-size: 11px;
}

.ss-opt-action {
  flex: 0 0 auto;
  color: var(--grover-subtle, #8a8a8a);
  font-size: 10px;
}

.ss-empty,
.ss-help {
  margin: 6px 12px;
  color: var(--grover-subtle, #8a8a8a);
  font-size: 11px;
}

.ss-help {
  border-top: 1px solid var(--grover-border-light, #efefef);
  padding-top: 9px;
  text-align: right;
}

@media (max-width: 520px) {
  .ss-btn { min-width: 72px; padding: 0 14px; }
  .ss-opt-action { display: none; }
  .ss-panel { max-height: 60vh; overflow: auto; }
}
</style>
