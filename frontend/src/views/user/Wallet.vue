<script setup>
import { ref, onMounted } from 'vue'
import request from '@/api/request'
import { useUserStore } from '@/stores/user'
import { WALLET_TYPE_META } from '@/utils/constants'
import { ElMessage, ElMessageBox } from 'element-plus'

const wallet = ref({})
const rows = ref([])
const total = ref(0)
const page = ref(1)
const amount = ref(100)
const loading = ref(false)
const loadError = ref('')
const busy = ref(false)
const user = useUserStore()

const fmtTime = (v) => (v ? String(v).replace('T', ' ').slice(0, 16) : '—')
const fmtMoney = (v) => {
  const n = Number(v)
  return Number.isFinite(n) ? `¥${n.toFixed(2)}` : '—'
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const [w, v] = await Promise.all([
      request.get('/wallet'),
      request.get('/wallet/transactions', { params: { page: page.value, size: 10 } })
    ])
    wallet.value = w || {}
    rows.value = v?.list || []
    total.value = v?.total || 0
    user.fetchMe().catch(() => {})
  } catch (e) {
    loadError.value = e?.message || '钱包信息加载失败'
  } finally {
    loading.value = false
  }
}

async function charge() {
  if (busy.value) return
  const value = Number(amount.value)
  if (!Number.isFinite(value) || value < 0.01 || value > 100000) {
    ElMessage.warning('请输入 0.01 至 100000 之间的有效充值金额')
    return
  }
  try {
    await ElMessageBox.confirm(`确认模拟充值 ¥${value.toFixed(2)}？仅用于流程体验，不涉及真实扣款。`, '模拟充值')
  } catch {
    return
  }
  busy.value = true
  try {
    await request.post('/wallet/recharge', null, { params: { amount: value } })
    ElMessage.success('模拟充值成功')
    await load()
  } catch {} finally {
    busy.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page-wrap wallet-page">
    <header class="page-head">
      <div>
        <h1>我的钱包</h1>
        <p class="page-sub">当前余额为平台体验资金，用于租赁支付租金、冻结与退还押金，每笔收支均有完整流水记录。</p>
      </div>
      <el-button :loading="loading" @click="load">刷新账单</el-button>
    </header>

    <el-alert v-if="loadError" :title="loadError" type="error" :closable="false" style="margin-bottom: 16px">
      <template #default>
        <el-button link type="primary" size="small" @click="load">重试</el-button>
      </template>
    </el-alert>

    <div v-loading="loading" class="stats-grid wallet-stats">
      <el-card class="wallet-kpi wallet-kpi--hero">
        <p class="wallet-kpi-label">可用余额</p>
        <h2 class="tabular-nums">¥{{ Number(wallet.balance || 0).toFixed(2) }}</h2>
        <span class="wallet-kpi-sub">可用于支付租金与冻结押金</span>
      </el-card>
      <el-card class="wallet-kpi">
        <p class="wallet-kpi-label">冻结押金</p>
        <h2 class="tabular-nums">¥{{ Number(wallet.frozenBalance || 0).toFixed(2) }}</h2>
        <span class="wallet-kpi-sub">验收完好后原额自动解冻</span>
      </el-card>
      <el-card class="wallet-kpi">
        <p class="wallet-kpi-label">总资产</p>
        <h2 class="tabular-nums">¥{{ Number(wallet.totalAssets || 0).toFixed(2) }}</h2>
        <span class="wallet-kpi-sub">可用余额与冻结押金合计</span>
      </el-card>
    </div>

    <el-card v-loading="loading" class="section-gap">
      <div class="wallet-card-head">
        <h2 class="card-section-title" style="margin: 0">交易流水</h2>
        <div class="wallet-recharge">
          <el-input-number v-model="amount" :min="0.01" :max="100000" :precision="2" controls-position="right" />
          <el-button type="primary" :loading="busy" @click="charge">模拟充值</el-button>
        </div>
      </div>

      <el-table :data="rows" empty-text="暂无交易流水">
        <el-table-column label="时间" min-width="170">
          <template #default="{ row }"><span class="tabular-nums muted">{{ fmtTime(row.createdAt) }}</span></template>
        </el-table-column>
        <el-table-column label="类型" width="130">
          <template #default="{ row }">
            <el-tag size="small" effect="light" :type="Number(row.amount) >= 0 ? 'success' : 'info'">
              {{ WALLET_TYPE_META[row.type] || row.type }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="变动金额" width="140">
          <template #default="{ row }">
            <strong class="tabular-nums" :class="Number(row.amount) >= 0 ? 'amt-in' : 'amt-out'">
              {{ Number(row.amount) > 0 ? '+' : '' }}{{ fmtMoney(row.amount) }}
            </strong>
          </template>
        </el-table-column>
        <el-table-column label="可用余额" width="140">
          <template #default="{ row }"><span class="tabular-nums">{{ fmtMoney(row.balanceAfter) }}</span></template>
        </el-table-column>
        <el-table-column prop="remark" label="说明" min-width="180" />
      </el-table>

      <el-pagination
        v-if="total > 10"
        v-model:current-page="page"
        :page-size="10"
        :total="total"
        layout="prev,pager,next,total"
        @current-change="load"
      />
    </el-card>
  </div>
</template>

<style scoped>
.wallet-stats {
  gap: 16px;
}

.wallet-kpi-label {
  margin: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--muted, #595959);
}

.wallet-kpi h2 {
  margin: 10px 0 6px;
  font-family: var(--font-display);
  font-size: 30px;
  font-weight: 800;
  letter-spacing: -0.025em;
  color: var(--ink-strong, #1d1d1d);
}

.wallet-kpi--hero h2 {
  color: var(--brand, #fe1251);
}

.wallet-kpi-sub {
  font-size: 12px;
  color: var(--subtle, #6f6f6f);
}

.wallet-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}

.wallet-recharge {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.amt-in {
  color: #1f8b4c;
}

.amt-out {
  color: var(--ink-strong, #1d1d1d);
}
</style>
