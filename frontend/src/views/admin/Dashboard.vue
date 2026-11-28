<script setup>
/**
 * 管理后台概览页（占位）。
 *
 * TODO：接入 GET /api/admin/stats，展示用户数、物品数、
 *              订单数、待处理违规等关键指标。
 */
</script>

<template>
  <div>
    <el-card shadow="never">
      <template #header>管理后台</template>
      <el-empty description="概览统计待接入 GET /api/admin/stats" />
    </el-card>
  </div>
</template>
