<script setup>
import { ref,computed,watch } from 'vue'
import { useRoute,useRouter } from 'vue-router'
import request from '@/api/request'
import { getItem } from '@/api/item'
import { useUserStore } from '@/stores/user'
import { useFavoritesStore } from '@/stores/favorites'
const favorites=useFavoritesStore()
import { ElMessage } from 'element-plus'
import { rentalTotal,availableDate } from '@/utils/rental'
import { itemArt } from '@/utils/storefront'
import MiniMap from '@/components/MiniMap.vue'
import { ITEM_STATUS_META } from '@/utils/constants'
const route=useRoute(),router=useRouter(),user=useUserStore(),item=ref(null),dates=ref([]),remark=ref(''),reviews=ref([]),busy=ref(false),error=ref('')
const total=computed(()=>item.value?rentalTotal(item.value.dailyPrice,item.value.deposit,dates.value):null)
const art=computed(()=>itemArt(item.value))
const isOwner=computed(()=>Number(item.value?.ownerId)===Number(user.userInfo?.id))
// 只展示还没结束的可租时段，避免把过去的日子摆给用户看
const today=()=>new Date().toISOString().slice(0,10)
const rentablePeriods=computed(()=>(item.value?.availablePeriods||[]).filter(p=>p.endDate>=today()))
const artFailed=ref(false)

// 取件点：坐标展示与地图跳转（腾讯地图，符合国内地图合规要求）
const hasCoord=computed(()=>item.value?.latitude!=null&&item.value?.longitude!=null)
const formatCoord=(v)=>(v==null?'—':Number(v).toFixed(6))
const mapUrl=computed(()=>hasCoord.value
  ? `https://map.qq.com/?type=marker&marker=${Number(item.value.latitude)},${Number(item.value.longitude)}`
  : '#')
async function copyCoord(){
  const text=`${formatCoord(item.value.latitude)}, ${formatCoord(item.value.longitude)}`
  try{await navigator.clipboard.writeText(text);ElMessage.success('坐标已复制')}
  catch{ElMessage.warning('复制失败，请手动选中复制')}
}
async function load(){try{error.value='';item.value=await getItem(route.params.id);if(user.isLogin){const data=await request.get('/reviews/item/'+route.params.id);reviews.value=data.list}}catch(e){error.value=e.message}}
function disabledDate(d){const str=`${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}`;return !availableDate(str,item.value?.availablePeriods||[],item.value?.occupiedPeriods||[])}
async function rent(){if(!user.isLogin)return router.push('/login?redirect='+route.fullPath);if(total.value===null)return ElMessage.warning('请选择有效租期');busy.value=true;try{await request.post('/orders',{itemId:item.value.id,startDate:dates.value[0],endDate:dates.value[1],applyRemark:remark.value});ElMessage.success('申请已提交，等待出租人确认');router.push('/orders')}catch{}finally{busy.value=false}}
async function favorite(){if(!user.isLogin)return router.push({path:'/login',query:{redirect:route.fullPath}});try{const added=await favorites.toggle(item.value.id);if(typeof added==='boolean')ElMessage.success(added?'已加入收藏':'已取消收藏')}catch{}}
watch(()=>route.params.id,load,{immediate:true})
</script>
<template>
<el-alert v-if="error" :title="error" type="error" style="margin-bottom:16px"/>
<div v-if="item" class="detail-grid">
  <!-- Left: Item info -->
  <el-card class="detail-main">
    <div class="detail-image-wrap">
      <el-image v-if="item.coverImage" :src="item.coverImage" :preview-src-list="item.images?.length?item.images:[item.coverImage]" fit="contain" class="detail-image"/>
      <img v-else-if="art&&!artFailed" :src="art" :alt="item.title" class="detail-image detail-image--art" @error="artFailed=true"/>
      <div v-else class="item-placeholder large"><el-icon :size="80"><Goods/></el-icon><span>{{ item.categoryName }}</span></div>
      <span class="detail-badge">{{ item.categoryName }}</span>
    </div>

    <div class="detail-info">
      <h1>{{ item.title }}</h1>
      <p class="muted detail-location">{{ item.categoryName }} · {{ item.location }}</p>
      <p class="description">{{ item.description||'暂无详细描述' }}</p>

      <el-button
        v-if="!isOwner"
        class="fav-btn"
        :loading="favorites.state.pending.has(Number(item.id))"
        :disabled="favorites.state.loading"
        :aria-pressed="favorites.state.ids.has(Number(item.id))"
        @click="favorite"
      >{{ favorites.state.ids.has(Number(item.id))?'♥ 取消收藏':'♡ 收藏物品' }}</el-button>
    </div>

    <div class="detail-section">
      <h3>取件点</h3>
      <p class="pickup-place">{{ item.location || '地点协商' }}</p>
      <p v-if="item.address" class="muted pickup-address">{{ item.address }}</p>
      <MiniMap
        v-if="hasCoord"
        :latitude="item.latitude"
        :longitude="item.longitude"
        :name="item.location || item.title"
      />
      <p v-if="hasCoord" class="pickup-coord">
        坐标 {{ formatCoord(item.latitude) }}, {{ formatCoord(item.longitude) }}
        <span class="muted">（GCJ-02 火星坐标系）</span>
        <el-button link type="primary" @click="copyCoord">复制</el-button>
      </p>
      <p v-else class="muted">该物品未设置地图坐标，交接地点以文字为准。</p>
    </div>

    <div class="detail-section">
      <h3>出租人</h3>
      <div class="owner-row">
        <div class="owner-avatar">{{ item.ownerNickname?.charAt(0) }}</div>
        <div>
          <p class="owner-name">{{ item.ownerNickname }}</p>
          <el-button v-if="user.isLogin" link type="primary" @click="router.push('/credit/'+item.ownerId)">查看信用档案</el-button>
        </div>
      </div>
    </div>

    <div class="detail-section">
      <h3>用户评价</h3>
      <el-empty v-if="!reviews.length" description="暂无评价"/>
      <div v-for="r in reviews" :key="r.id" class="review-item">
        <p class="review-meta">{{ r.reviewerNickname }} · {{ r.score }} 分</p>
        <p class="review-content">{{ r.content }}</p>
        <el-divider/>
      </div>
    </div>
  </el-card>

  <!-- Right: 主人看是管理卡，其他人看是下单面板 -->
  <el-card class="rent-panel">
    <p class="eyebrow">{{ isOwner ? '我的物品' : '按天租赁' }}</p>
    <h2 class="price rent-price">¥{{ item.dailyPrice }} <small>/ 天</small></h2>
    <p class="rent-deposit">押金 ¥{{ item.deposit }}，完成归还后退还</p>

    <div class="rent-section">
      <h3>可租时段</h3>
      <div v-for="p in rentablePeriods" :key="p.id" class="period-pill">{{ p.startDate }} 至 {{ p.endDate }}</div>
      <el-empty v-if="!rentablePeriods.length" description="近期暂无可租时段" :image-size="60"/>
    </div>

    <div v-if="isOwner" class="owner-mgmt">
      <p class="owner-mgmt-row">
        <span class="muted">当前状态</span>
        <el-tag size="small" :type="ITEM_STATUS_META[item.status]?.type || 'info'">{{ ITEM_STATUS_META[item.status]?.label || item.status }}</el-tag>
      </p>
      <p class="muted owner-mgmt-tip">
        点「编辑信息」修改价格、押金、图片与可租时段；想暂停出租，可在「我的发布」里下架。
      </p>
      <el-button type="primary" size="large" class="owner-mgmt-btn" @click="router.push('/publish?id='+item.id)">编辑信息</el-button>
      <el-button size="large" class="owner-mgmt-btn" @click="router.push('/items/mine')">去我的发布</el-button>
    </div>

    <el-form v-else label-position="top" class="rent-form">
      <el-form-item label="租借起止日期（含首尾两天）">
        <el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD" :disabled-date="disabledDate" style="width:100%"/>
      </el-form-item>
      <el-form-item label="给出租人留言">
        <el-input v-model="remark" type="textarea" maxlength="255" show-word-limit/>
      </el-form-item>
    </el-form>

    <template v-if="!isOwner">
      <div class="rent-total">
        <span>预计合计</span>
        <strong v-if="total!==null" class="price">¥{{ total.toFixed(2) }}</strong>
        <span v-else class="rent-empty muted">选定租期后显示</span>
      </div>
      <p v-if="total===null" class="muted rent-placeholder">选定租期后计算 · 押金 ¥{{ item.deposit }} 可退</p>
      <p class="muted rent-hint">含租金与可退押金。提交后等出租人审批，通过后再支付（2 小时内未付会自动取消）。</p>
      <el-button type="primary" size="large" class="rent-submit" :loading="busy" :disabled="item.status!=='ON_SHELF'||!rentablePeriods.length" @click="rent">申请租借</el-button>
    </template>
  </el-card>
</div>
</template>
<style scoped>
/* ── Main card ── */
.detail-main{overflow:hidden}
.detail-image-wrap{position:relative;border-radius:14px;overflow:hidden;background:var(--grover-surface,#f5f5f5);margin:-20px -20px 0}
.detail-image--art{object-fit:contain;padding:28px;background:#fff}
.detail-image{width:100%;height:360px}
.detail-badge{position:absolute;top:14px;left:14px;background:rgba(255,255,255,.92);backdrop-filter:blur(6px);border-radius:999px;padding:5px 16px;font-size:12px;font-weight:600;color:var(--grover-ink,#282828)}
.detail-info{padding-top:20px}
.detail-info h1{font-size:26px;font-weight:700;color:var(--grover-ink,#282828);margin:0 0 8px;letter-spacing:-0.01em}
.detail-location{margin:0 0 14px}
.pickup-place{margin:0 0 6px;font-size:15px;font-weight:600}
.pickup-address{margin:0 0 10px;font-size:13px}
.pickup-coord{margin:0;font-size:13px;font-variant-numeric:tabular-nums;display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.map-link{color:var(--brand,#fe1251);font-weight:600;text-decoration:none}
.map-link:hover{text-decoration:underline}
.description{line-height:1.9;white-space:pre-wrap;overflow-wrap:anywhere;color:var(--grover-muted,#545454)}
.fav-btn{margin-top:18px}

/* ── Owner ── */
.detail-section{margin-top:28px;padding-top:24px;border-top:1px solid var(--grover-border-light,#efefef)}
.detail-section h3{font-size:15px;font-weight:700;color:var(--grover-ink,#282828);margin:0 0 14px}
.owner-row{display:flex;align-items:center;gap:14px}
.owner-mgmt{display:flex;flex-direction:column;gap:10px;margin:16px 0 4px}
.owner-mgmt-row{display:flex;align-items:center;gap:10px;margin:0;font-size:13px}
.owner-mgmt-tip{margin:0;font-size:13px;line-height:1.6}
.owner-mgmt-btn{width:100%;margin:0 !important;display:flex;justify-content:center}
.owner-mgmt-btn + .owner-mgmt-btn{margin-top:8px !important}
.owner-avatar{width:40px;height:40px;border-radius:999px;background:var(--grover-pink,#fe1251);color:#fff;display:flex;align-items:center;justify-content:center;font-size:16px;font-weight:700}
.owner-name{font-weight:600;margin:0 0 2px;color:var(--grover-ink,#282828)}

/* ── Reviews ── */
.review-item{margin-bottom:4px}
.review-meta{font-size:13px;color:var(--grover-muted,#545454);margin:0 0 4px}
.review-content{color:var(--grover-ink,#282828);margin:0}

/* ── Rent panel ── */
.rent-panel{position:sticky;top:80px;align-self:start}
.rent-price{font-size:34px;margin:8px 0 4px}
.rent-price small{font-size:16px;color:var(--grover-muted,#545454);font-weight:400}
.rent-deposit{color:var(--grover-muted,#545454);font-size:13px;margin:0 0 4px}
.rent-section{margin-top:24px;padding-top:20px;border-top:1px solid var(--grover-border-light,#efefef)}
.rent-section h3{font-size:14px;font-weight:700;margin:0 0 10px;color:var(--grover-ink,#282828)}
.period-pill{display:inline-block;background:var(--grover-surface,#f5f5f5);border-radius:999px;padding:5px 16px;font-size:13px;margin:0 8px 8px 0;color:var(--grover-muted,#545454)}
.rent-form{margin-top:20px}
.rent-total{display:flex;justify-content:space-between;align-items:center;padding:16px 0;border-top:1px solid var(--grover-border-light,#efefef);margin-top:4px}
.rent-total span{color:var(--grover-muted,#545454);font-size:14px}
.rent-total strong{font-size:24px}
.rent-hint{font-size:12px;margin:4px 0 18px}
.rent-submit{width:100%;font-size:16px}
.large{height:280px;border-radius:14px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:12px;font-size:16px}
</style>
