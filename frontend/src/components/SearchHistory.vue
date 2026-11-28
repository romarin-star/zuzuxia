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
.search-history {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin: 14px 0 4px;
  font-size: 12px;
  color: var(--grover-subtle, #8a8a8a);
}

.search-history button {
  font: inherit;
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  border: 1px solid var(--grover-border, #e7e7e7);
  border-radius: 999px;
  padding: 4px 12px;
  background: #fff;
  color: var(--grover-ink, #282828);
  cursor: pointer;
  transition: border-color 0.12s, color 0.12s;
}

.search-history button:hover {
  color: #fe1251;
  border-color: #fe1251;
}

.search-history .history-clear {
  border: 0;
  background: transparent;
  color: var(--grover-subtle, #8a8a8a);
}
</style>
