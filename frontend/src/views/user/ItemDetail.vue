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
const route=useRoute(),router=useRouter(),user=useUserStore(),item=ref(null),dates=ref([]),remark=ref(''),reviews=ref([]),busy=ref(false),error=ref('')
const total=computed(()=>item.value?rentalTotal(item.value.dailyPrice,item.value.deposit,dates.value):null)
const art=computed(()=>itemArt(item.value))
const artFailed=ref(false)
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
        class="fav-btn"
        :loading="favorites.state.pending.has(Number(item.id))"
        :disabled="favorites.state.loading"
        :aria-pressed="favorites.state.ids.has(Number(item.id))"
        @click="favorite"
      >{{ favorites.state.ids.has(Number(item.id))?'♥ 取消收藏':'♡ 收藏物品' }}</el-button>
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

  <!-- Right: Rent panel -->
  <el-card class="rent-panel">
    <p class="eyebrow">按天租赁</p>
    <h2 class="price rent-price">¥{{ item.dailyPrice }} <small>/ 天</small></h2>
    <p class="rent-deposit">押金 ¥{{ item.deposit }}，完成归还后退还</p>

    <div class="rent-section">
      <h3>可租时段</h3>
      <div v-for="p in item.availablePeriods" :key="p.id" class="period-pill">{{ p.startDate }} 至 {{ p.endDate }}</div>
      <el-empty v-if="!item.availablePeriods.length" description="出租人尚未设置可租时段" :image-size="60"/>
    </div>

    <el-form label-position="top" class="rent-form">
      <el-form-item label="租借起止日期（含首尾两天）">
        <el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD" :disabled-date="disabledDate" style="width:100%"/>
      </el-form-item>
      <el-form-item label="给出租人留言">
        <el-input v-model="remark" type="textarea" maxlength="255" show-word-limit/>
      </el-form-item>
    </el-form>

    <div class="rent-total">
      <span>预计合计</span>
      <strong class="price">{{ total===null?'—':'¥'+total.toFixed(2) }}</strong>
    </div>
    <p class="muted rent-hint">包含租金和押金。申请时校验余额，出租人同意后扣款。</p>

    <el-button v-if="user.userInfo?.id!==item.ownerId" type="primary" size="large" class="rent-submit" :loading="busy" :disabled="item.status!=='ON_SHELF'||!item.availablePeriods.length" @click="rent">申请租借</el-button>
    <el-button v-else size="large" class="rent-submit" @click="router.push('/publish?id='+item.id)">管理我的物品</el-button>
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
.description{line-height:1.9;white-space:pre-wrap;overflow-wrap:anywhere;color:var(--grover-muted,#545454)}
.fav-btn{margin-top:18px}

/* ── Owner ── */
.detail-section{margin-top:28px;padding-top:24px;border-top:1px solid var(--grover-border-light,#efefef)}
.detail-section h3{font-size:15px;font-weight:700;color:var(--grover-ink,#282828);margin:0 0 14px}
.owner-row{display:flex;align-items:center;gap:14px}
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
