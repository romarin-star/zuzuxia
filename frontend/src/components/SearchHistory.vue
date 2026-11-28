<script setup>
defineProps({ items: { type: Array, default: () => [] } })
defineEmits(['select', 'clear'])
</script>
<template>
  <div v-if="items.length" class="search-history">
    <span>最近搜索</span>
    <button v-for="word in items" :key="word" type="button" @click="$emit('select', word)">{{ word }}</button>
    <button type="button" class="history-clear" aria-label="清空本机搜索历史" @click="$emit('clear')">清空</button>
  </div>
</template>
<style scoped>
.search-history{display:flex;align-items:center;flex-wrap:wrap;gap:8px;margin:14px 0 4px;font-size:12px;color:var(--rental-muted)}.search-history button{font:inherit;max-width:160px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;border:1px solid var(--rental-border);border-radius:16px;padding:5px 12px;background:var(--rental-surface);color:var(--rental-text);cursor:pointer}.search-history button:hover{color:var(--el-color-primary);border-color:var(--el-color-primary)}.search-history .history-clear{border:0;background:transparent;color:var(--rental-muted)}
</style>
