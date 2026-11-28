<script setup>
defineProps({ count: { type: Number, default: 3 } })
</script>
<template>
  <div class="item-grid" role="status" aria-label="正在加载物品">
    <el-skeleton v-for="n in count" :key="n" animated class="g-skeleton">
      <template #template>
        <el-skeleton-item variant="image" style="width:100%;height:190px;border-radius:0" />
        <div class="skeleton-copy">
          <el-skeleton-item variant="h3" style="width:70%" />
          <el-skeleton-item variant="text" style="width:40%" />
          <el-skeleton-item variant="text" style="width:55%" />
        </div>
      </template>
    </el-skeleton>
  </div>
</template>
<style scoped>
.g-skeleton {
  overflow: hidden;
  background: #fff;
  border: 1px solid var(--grover-border, #e7e7e7);
  border-radius: 18px;
}
.skeleton-copy {
  display: grid;
  gap: 16px;
  padding: 20px 18px 24px;
}
</style>
