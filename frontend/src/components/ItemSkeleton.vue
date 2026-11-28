<script setup>
defineProps({ count: { type: Number, default: 3 } })
</script>
<template>
  <div class="item-grid" role="status" aria-label="正在加载物品">
    <el-skeleton v-for="n in count" :key="n" animated class="item-skeleton">
      <template #template><el-skeleton-item variant="image" style="width:100%;height:190px"/><div class="skeleton-copy"><el-skeleton-item variant="h3" style="width:75%"/><el-skeleton-item variant="text"/><el-skeleton-item variant="text" style="width:55%"/></div></template>
    </el-skeleton>
  </div>
</template>
<style scoped>
.item-skeleton{overflow:hidden;background:#fff;border:1px solid var(--rental-border);border-radius:16px}.skeleton-copy{display:grid;gap:18px;padding:24px}
</style>
