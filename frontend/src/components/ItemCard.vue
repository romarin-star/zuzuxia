<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { useFavoritesStore } from '@/stores/favorites'
import ItemPreview from './ItemPreview.vue'
const props=defineProps({item:{type:Object,required:true}})
const emit=defineEmits(['favorite-change'])
const failed=ref(false), preview=ref(false)
const user=useUserStore(), favorites=useFavoritesStore(), router=useRouter(), route=useRoute()
async function favorite() {
  if(!user.isLogin){ElMessage.info('登录后即可收藏心仪物品');return router.push({path:'/login',query:{redirect:route.fullPath}})}
  try {
    const added=await favorites.toggle(props.item.id)
    if(typeof added==='boolean'){ElMessage.success(added?'已加入收藏':'已取消收藏');emit('favorite-change',added)}
  } catch {}
}
watch(()=>props.item.coverImage,()=>failed.value=false)
</script>
<template>
  <article class="rental-card">
    <router-link :to="'/items/'+item.id" target="_blank" rel="noopener noreferrer" class="rental-card-link" :aria-label="item.title+'（在新标签页打开）'">
      <div class="rental-visual">
        <img v-if="item.coverImage&&!failed" :src="item.coverImage" :alt="item.title" loading="lazy" @error="failed=true"/>
        <div v-else class="rental-fallback"><el-icon :size="44"><Goods/></el-icon><span>{{ item.categoryName || '闲置好物' }}</span></div>
        <span class="category-badge">{{ item.categoryName }}</span>
      </div>
      <div class="rental-copy"><p class="rental-location">{{ item.location||'地点待协商' }}</p><h3>{{ item.title }}</h3><div class="rental-price"><span><strong>¥{{ Number(item.dailyPrice).toFixed(2) }}</strong> / 天</span><span>押金 ¥{{ Number(item.deposit) }}</span></div><div class="rental-owner"><span>{{ item.ownerNickname }}</span><span>{{ item.viewCount || 0 }} 次浏览</span></div></div>
    </router-link>
    <div class="card-tools">
      <button type="button" class="card-preview" @click="preview=true"><el-icon><View/></el-icon> 快速预览</button>
      <button type="button" class="card-favorite" :class="{saved:favorites.state.ids.has(Number(item.id))}" :aria-pressed="favorites.state.ids.has(Number(item.id))" :aria-label="(favorites.state.ids.has(Number(item.id))?'取消收藏：':'收藏：')+item.title" :disabled="favorites.state.loading||favorites.state.pending.has(Number(item.id))" @click="favorite"><el-icon><StarFilled v-if="favorites.state.ids.has(Number(item.id))"/><Star v-else/></el-icon>{{ favorites.state.pending.has(Number(item.id))?'处理中':favorites.state.ids.has(Number(item.id))?'已收藏':'收藏' }}</button>
    </div>
    <div v-if="$slots.default" class="rental-actions"><slot/></div>
    <ItemPreview v-if="preview" v-model="preview" :item-id="Number(item.id)"/>
  </article>
</template>
<style scoped>
.card-tools{display:flex;gap:10px;margin:0 18px 18px}.card-tools button{display:flex;gap:6px;align-items:center;justify-content:center;min-height:36px;border:1px solid var(--rental-border);border-radius:8px;background:var(--rental-surface);font:inherit;font-size:12px;color:var(--rental-muted);cursor:pointer;transition:background .18s,border-color .18s}.card-preview{flex:1}.card-favorite{padding:0 14px}.card-tools button:hover,.card-tools .saved{color:var(--el-color-primary);border-color:var(--el-color-primary);background:var(--rental-soft)}.card-tools button:disabled{opacity:.65;cursor:wait}
.rental-card{border:1px solid var(--rental-border);background:white;border-radius:16px;overflow:hidden;transition:transform .2s,box-shadow .2s}.rental-card:hover{transform:translateY(-3px);box-shadow:0 12px 28px #c5342f12}.rental-card-link{display:block}.rental-visual{height:190px;position:relative;background:var(--rental-soft)}.rental-visual img{width:100%;height:100%;object-fit:cover}.rental-fallback{height:100%;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:12px;color:#bd6c61;background:linear-gradient(140deg,#fff4ed,#f7ddd4)}.category-badge{position:absolute;top:14px;left:14px;background:#ffffffeb;border-radius:6px;padding:5px 9px;color:var(--el-color-primary);font-size:12px}.rental-copy{padding:18px}.rental-location{margin:0;color:var(--rental-muted);font-size:12px}.rental-copy h3{font-size:17px;margin:9px 0 18px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;color:var(--rental-text)}.rental-price{display:flex;align-items:baseline;justify-content:space-between;gap:8px;font-size:12px;color:var(--rental-muted)}.rental-price strong{font-size:22px;color:var(--el-color-primary)}.rental-owner{display:flex;justify-content:space-between;border-top:1px solid var(--rental-border);padding-top:14px;margin-top:16px;font-size:12px;color:var(--rental-muted)}.rental-actions{padding:0 18px 18px}@media(prefers-reduced-motion:reduce){.rental-card{transition:none}.rental-card:hover{transform:none}}
</style>
