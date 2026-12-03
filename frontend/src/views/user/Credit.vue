<script setup>
import { ref, watch, computed } from 'vue'
import { useRoute } from 'vue-router'
import request from '@/api/request'
import { useUserStore } from '@/stores/user'
import { creditLevel } from '@/utils/constants'

const route = useRoute()
const userStore = useUserStore()
const credit = ref({})
const rows = ref([])
const page = ref(1)
const total = ref(0)
const logs = ref([])
const logPage = ref(1)
const logTotal = ref(0)

const level = computed(() => creditLevel(credit.value.creditScore))
const isSelf = computed(() => Number(route.params.id) === Number(userStore.userInfo?.id))

async function load() {
  try {
    credit.value = await request.get('/user/' + route.params.id + '/credit')
    const v = await request.get('/reviews/user/' + route.params.id, { params: { page: page.value, size: 10 } })
    rows.value = v.list
    total.value = v.total
  } catch {}
}

// 明细只对本人可见（规格：信用分明细本人可查）
async function loadLogs() {
  if (!isSelf.value) { logs.value = []; return }
  try {
    const v = await request.get('/credit/me/logs', { params: { page: logPage.value, size: 10 } })
    logs.value = v.list || []
    logTotal.value = v.total || 0
  } catch { logs.value = [] }
}

watch(() => route.params.id, () => { page.value = 1; logPage.value = 1; load(); loadLogs() }, { immediate: true })
</script>

<template>
  <h1>{{ credit.nickname }}的信用档案</h1>
  <p class="muted">信用分 0–100，初始 80。低于 60 分将限制发布与申请。</p>

  <div class="stats-grid">
    <el-card>
      <p>信用分</p>
      <h2>{{ credit.creditScore }}</h2>
      <el-tag :type="level.type" size="small">{{ level.label }}</el-tag>
    </el-card>
    <el-card>
      <p>完成订单</p>
      <h2>{{ credit.completedOrders }}</h2>
    </el-card>
    <el-card>
      <p>平均评分</p>
      <h2>{{ Number(credit.averageScore || 0).toFixed(1) }} / 5</h2>
    </el-card>
  </div>

  <el-card v-if="isSelf" class="section-gap">
    <h2>信用分明细</h2>
    <el-empty v-if="!logs.length" description="暂无扣分记录，保持下去" />
    <template v-else>
      <el-table :data="logs" size="small">
        <el-table-column prop="createdAt" label="时间" width="170" />
        <el-table-column prop="reason" label="原因" min-width="220" />
        <el-table-column label="变化" width="90">
          <template #default="{ row }">
            <span :class="row.delta > 0 ? 'up' : 'down'">{{ row.delta > 0 ? '+' : '' }}{{ row.delta }}</span>
          </template>
        </el-table-column>
        <el-table-column label="分值" width="120">
          <template #default="{ row }">{{ row.beforeScore }} → {{ row.afterScore }}</template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-if="logTotal > 10"
        v-model:current-page="logPage"
        :page-size="10"
        :total="logTotal"
        layout="prev,pager,next"
        @current-change="loadLogs"
      />
    </template>
  </el-card>

  <el-card class="section-gap">
    <h2>收到的评价</h2>
    <el-empty v-if="!rows.length" description="暂无评价" />
    <div v-for="r in rows" :key="r.id">
      <p>{{ r.reviewerNickname }} · {{ r.score }} 分 · {{ r.createdAt }}</p>
      <p>{{ r.content || '未填写内容' }}</p>
      <el-divider />
    </div>
    <el-pagination v-model:current-page="page" :total="total" :page-size="10" layout="prev,pager,next" @current-change="load" />
  </el-card>
</template>

<style scoped>
.up {
  color: #2f9e44;
  font-weight: 600;
}
.down {
  color: var(--brand, #fe1251);
  font-weight: 600;
}
</style>
