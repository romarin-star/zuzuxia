<script setup>
import {ref,reactive,onMounted} from 'vue'
import request from '@/api/request'
import MiniMap from '@/components/MiniMap.vue'
import {useUserStore} from '@/stores/user'
import {ORDER_STATUS_META,ORDER_ACTION_LABEL,orderTone} from '@/utils/constants'
import {orderActions} from '@/utils/rental'
import {ElMessage,ElMessageBox} from 'element-plus'
const user=useUserStore(),rows=ref([]),total=ref(0),busy=ref(false),acting=ref(false),detail=ref(null),dialog=ref(false),review=reactive({score:5,content:''})
const query=reactive({type:'rented',status:'',page:1,size:10})
async function load(){busy.value=true;try{const v=await request.get('/orders',{params:query});rows.value=v.list;total.value=v.total}catch{}finally{busy.value=false}}
async function act(row,action){if(acting.value)return;acting.value=true;try{let reason='';if(action==='reject'||action==='dispute'){const t=action==='reject'?'请输入拒绝原因':'请说明损坏或争议情况';reason=(await ElMessageBox.prompt(t,action==='reject'?'拒绝申请':'登记损坏',{inputValidator:v=>!!v&&v.trim().length>0&&v.length<=255})).value}else await ElMessageBox.confirm(`确认执行“${ORDER_ACTION_LABEL[action]}”？`,'订单操作');await request.put(`/orders/${row.id}/${action}`,null,{params:{reason}});ElMessage.success('操作成功');await load();await user.fetchMe();if(detail.value?.id===row.id)await show(row)}catch{}finally{acting.value=false}}
async function show(row){try{detail.value=await request.get('/orders/'+row.id);review.score=5;review.content='';dialog.value=true}catch{}}
async function submitReview(){acting.value=true;try{await request.post('/reviews',{orderId:detail.value.id,...review});ElMessage.success('评价已提交');await show(detail.value)}catch{}finally{acting.value=false}}
onMounted(load)
</script>
<template><h1>订单中心</h1><p class="muted">从申请到归还，每一步都有记录。</p><el-card><div class="toolbar"><el-radio-group v-model="query.type" @change="query.page=1;load()"><el-radio-button value="rented">我租入的</el-radio-button><el-radio-button value="lent">我租出的</el-radio-button></el-radio-group><el-select v-model="query.status" placeholder="全部状态" clearable class="status-select" @change="query.page=1;load()"><el-option v-for="(m,k) in ORDER_STATUS_META" :key="k" :label="m.label" :value="k"/></el-select><el-button @click="load">刷新</el-button></div><el-table v-loading="busy" :data="rows" empty-text="暂无订单"><el-table-column label="物品" min-width="180"><template #default="{row}"><router-link :to="'/items/'+row.itemId" target="_blank" rel="noopener noreferrer" title="在新标签页打开物品详情">{{ row.itemTitle }}</router-link><div class="muted">{{ query.type==='rented'?row.ownerNickname:row.renterNickname }}</div>
                <div class="muted order-no">#{{ row.orderNo.slice(-6) }} · {{ (row.createdAt||'').slice(5,16).replace('T',' ') }}</div></template></el-table-column><el-table-column label="租期" min-width="180"><template #default="{row}">{{ row.startDate }} 至 {{ row.endDate }}<div class="muted">{{ row.days }} 天</div></template></el-table-column><el-table-column label="合计" width="130"><template #default="{row}">
                  <div>¥{{ row.totalAmount }}</div>
                  <div class="muted amount-deposit">含押金 ¥{{ row.depositAmount }}</div>
                </template></el-table-column><el-table-column label="状态" width="120"><template #default="{row}"><el-tag :class="'tone-'+orderTone(row.status)">{{ ORDER_STATUS_META[row.status]?.label }}</el-tag></template></el-table-column><el-table-column label="操作" min-width="220"><template #default="{row}"><el-button link type="primary" @click="show(row)">详情</el-button>
                  <el-button v-if="row.status==='FINISHED' && !row.reviewed" link type="primary" @click="show(row)">去评价</el-button><el-button v-for="a in orderActions(row,user.userInfo?.id)" :key="a" link type="primary" :disabled="acting" @click="act(row,a)">{{ ORDER_ACTION_LABEL[a] }}</el-button></template></el-table-column></el-table><el-pagination v-model:current-page="query.page" :page-size="query.size" :total="total" layout="prev,pager,next,total" @current-change="load"/></el-card><el-dialog v-model="dialog" title="订单详情" width="min(680px,95vw)"><template v-if="detail"><el-descriptions :column="1" border><el-descriptions-item label="订单编号">{{ detail.orderNo }}</el-descriptions-item><el-descriptions-item label="物品">{{ detail.itemTitle }}</el-descriptions-item>
              <el-descriptions-item label="取件点">
                <div class="pickup">
                  <p class="pickup-name">{{ detail.itemLocation || '地点协商' }}</p>
                  <p v-if="detail.itemAddress" class="muted pickup-addr">{{ detail.itemAddress }}</p>
                  <MiniMap
                    v-if="detail.itemLatitude != null && detail.itemLongitude != null"
                    :latitude="detail.itemLatitude"
                    :longitude="detail.itemLongitude"
                    :name="detail.itemLocation || detail.itemTitle"
                    :height="170"
                  />
                  <p v-else class="muted">该物品未设置地图坐标，交接地点以文字为准。</p>
                </div>
              </el-descriptions-item><el-descriptions-item label="状态"><el-tag :class="'tone-'+orderTone(detail.status)">{{ ORDER_STATUS_META[detail.status]?.label }}</el-tag></el-descriptions-item><el-descriptions-item label="费用">租金 ¥{{ detail.rentAmount }} / 押金 ¥{{ detail.depositAmount }}</el-descriptions-item><el-descriptions-item label="申请留言">{{ detail.applyRemark||'无' }}</el-descriptions-item><el-descriptions-item v-if="detail.rejectReason" label="拒绝原因">{{ detail.rejectReason }}</el-descriptions-item>
              <el-descriptions-item v-if="detail.cancelReason" label="取消原因">{{ detail.cancelReason }}</el-descriptions-item>
              <el-descriptions-item v-if="detail.disputeReason" label="争议说明">{{ detail.disputeReason }}</el-descriptions-item>
              <el-descriptions-item v-if="detail.finishRemark" label="完成说明">{{ detail.finishRemark }}</el-descriptions-item><el-descriptions-item v-for="(label,key) in {createdAt:'申请时间',confirmedAt:'同意时间',paidAt:'支付时间',pickedAt:'交付时间',returnedAt:'归还申请',overdueAt:'逾期时间',disputeAt:'争议时间',finishedAt:'完成时间'}" :key="key" :label="label">{{ detail[key]||'—' }}</el-descriptions-item></el-descriptions><div v-for="r in detail.reviews" :key="r.id"><p>{{ r.reviewerNickname }}：{{ r.score }} 分 · {{ r.content }}</p></div><el-form v-if="detail.status==='FINISHED'&&!detail.reviewed" label-position="top"><el-form-item label="为对方评分"><el-rate v-model="review.score"/></el-form-item><el-form-item label="评价内容"><el-input v-model="review.content" type="textarea" maxlength="500"/></el-form-item><el-button type="primary" :loading="acting" @click="submitReview">提交评价</el-button></el-form></template></el-dialog></template>

<style scoped>
/* 状态下拉固定宽度，避免被 Element Plus 的 100% 拉满整行 */
.status-select {
  width: 180px;
  flex: none;
}
.amount-deposit,
.order-no {
  font-size: 12px;
}
</style>
