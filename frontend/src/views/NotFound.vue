<script setup>
import { useRouter } from 'vue-router'
import '@/styles/user-theme.css'

const router = useRouter()
</script>

<template>
  <div class="not-found login-page">
    <el-card class="not-found-card" shadow="never">
      <el-result icon="warning" title="404" sub-title="页面不存在或已被移除">
        <template #extra>
          <el-button type="primary" @click="router.push('/')">返回首页</el-button>
        </template>
      </el-result>
    </el-card>
  </div>
</template>

<style scoped>
.not-found {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--surface, #f7f7f7);
  padding: 20px;
}

.not-found-card {
  width: min(440px, 100%);
}
</style>
