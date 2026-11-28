<script setup>
import { ref, reactive, computed, watch, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import request from '@/api/request'
import { listCategories } from '@/api/category'
import { toggleShelf, deleteItem } from '@/api/item'
import { ElMessageBox, ElMessage } from 'element-plus'
import { ITEM_STATUS_META } from '@/utils/constants'
import { catalogQuery } from '@/utils/catalog'
import ItemCard from '@/components/ItemCard.vue'
import ItemSkeleton from '@/components/ItemSkeleton.vue'
import SearchHistory from '@/components/SearchHistory.vue'
import SmartSearch from '@/components/SmartSearch.vue'
import { useSearchHistory } from '@/composables/useSearchHistory'
const {history,remember,clear}=useSearchHistory()
const route=useRoute(),router=useRouter(),rows=ref([]),categories=ref([]),total=ref(0),busy=ref(false),error=ref('')
const query=reactive(catalogQuery(route.query))
const mode=computed(()=>route.path==='/items/mine'?'mine':route.path==='/favorites'?'favorites':'all')
const title=computed(()=>({mine:'我发布的闲置',favorites:'我的收藏',all:'全部物品'})[mode.value])
let requestId=0
async function load(){const id=++requestId;busy.value=true;error.value='';try{const data=await request.get(mode.value==='mine'?'/items/mine':mode.value==='favorites'?'/favorites':'/items',{params:{...query}});if(id===requestId){rows.value=data.list;total.value=data.total}}catch(e){if(id===requestId){error.value=e.message;rows.value=[]}}finally{if(id===requestId)busy.value=false}}
function search(reset=true){remember(query.keyword);if(reset)query.page=1;const next={...query};delete next.size;router.push({path:route.path,query:next});if(JSON.stringify(catalogQuery(route.query))===JSON.stringify(catalogQuery(next)))load()}
const applied=computed(()=>catalogQuery(route.query))
const sortLabels={latest:'最新发布',hot:'热度优先',priceAsc:'价格从低到高',priceDesc:'价格从高到低',recommend:'推荐优先'}
function removeFilter(key){Object.assign(query,applied.value);query[key]=catalogQuery()[key];search()}
function selectCategory(categoryId){query.keyword='';query.categoryId=Number(categoryId);search()}
function refreshFavorites(){if(mode.value==='favorites')load()}
onMounted(() => window.addEventListener('focus', refreshFavorites))
onUnmounted(() => { requestId++; window.removeEventListener('focus', refreshFavorites) })
function reset(){Object.assign(query,catalogQuery());search()}
async function change(item,remove=false){try{await ElMessageBox.confirm(remove?'确认删除这个物品？有历史订单的物品请下架保留。':'确认修改物品上架状态？','物品管理');if(remove)await deleteItem(item.id);else await toggleShelf(item.id,item.status!=='ON_SHELF');ElMessage.success('操作成功');await load()}catch{}}
watch(()=>route.fullPath,()=>{Object.assign(query,catalogQuery(route.query));load()},{immediate:true})
listCategories().then(v=>categories.value=v).catch(()=>{})
</script>
<template>
<section class="catalog-heading"><div><p class="catalog-breadcrumb"><router-link to="/">物品大厅</router-link> / {{ title }}</p><h1>{{ title }}</h1><p class="muted">{{ mode==='all'?'带着需要来，找到合适的那一件。':mode==='mine'?'管理你分享的好物，让闲置拥有新去处。':'把心动好物留下，需要时再来看看。' }}</p></div><div><el-button @click="router.push('/items/mine')">我的发布</el-button><el-button @click="router.push('/publish')">发布闲置</el-button></div></section>
<section class="catalog-filters" aria-label="物品筛选"><SmartSearch v-if="mode==='all'" class="catalog-search" v-model="query.keyword" :categories="categories" placeholder="输入物品名称或关键词" button-label="搜索物品" aria-label="搜索物品名称" @search="word=>{query.keyword=word;search()}" @category="selectCategory"/><form v-else class="catalog-search personal-search" @submit.prevent="search()"><el-input v-model="query.keyword" aria-label="搜索当前列表" placeholder="搜索当前列表" clearable/><el-button type="primary" native-type="submit">搜索</el-button></form><SearchHistory :items="history" @clear="clear" @select="word=>{query.keyword=word;search()}"/><nav v-if="mode==='all'" class="category-browser" aria-label="按分类浏览">
  <div class="category-browser-head"><span>按分类浏览</span><small>选择分类，找到你需要的物品</small></div>
  <div class="category-browser-grid">
    <button type="button" :class="{selected:!query.categoryId}" :aria-pressed="!query.categoryId" @click="query.categoryId='';search()"><span>00</span><strong>全部物品</strong></button>
    <button v-for="(c,i) in categories" :key="c.id" type="button" :class="{selected:query.categoryId===c.id}" :aria-pressed="query.categoryId===c.id" @click="query.categoryId=c.id;search()"><span>{{ String(i+1).padStart(2,'0') }}</span><strong>{{ c.name }}</strong></button>
  </div>
</nav><div v-else class="category-options"><span class="filter-label">分类</span><button type="button" :class="{selected:!query.categoryId}" :aria-pressed="!query.categoryId" @click="query.categoryId='';search()">全部</button><button v-for="c in categories" :key="c.id" type="button" :class="{selected:query.categoryId===c.id}" :aria-pressed="query.categoryId===c.id" @click="query.categoryId=c.id;search()">{{ c.name }}</button></div></section>
<div v-if="applied.keyword||applied.categoryId||applied.sort!=='latest'" class="active-filters"><span>已选条件</span><el-tag v-if="applied.keyword" closable @close="removeFilter('keyword')">关键词：{{ applied.keyword }}</el-tag><el-tag v-if="applied.categoryId" closable @close="removeFilter('categoryId')">{{ categories.find(c=>c.id===applied.categoryId)?.name||'所选分类' }}</el-tag><el-tag v-if="applied.sort!=='latest'" closable @close="removeFilter('sort')">{{ sortLabels[applied.sort] }}</el-tag></div>
<div class="catalog-results"><p aria-live="polite">{{ busy?'正在查找物品…':error?'加载失败':'找到 '+total+' 件物品' }} <el-button v-if="query.keyword||query.categoryId||query.sort!=='latest'" link @click="reset">清除筛选</el-button></p><div class="catalog-sort"><span>排序</span><el-select popper-class="rental-popover" v-model="query.sort" aria-label="物品排序" @change="search()"><el-option label="最新发布" value="latest"/><el-option label="价格从低到高" value="priceAsc"/><el-option label="价格从高到低" value="priceDesc"/><el-option label="热度优先" value="hot"/><el-option label="推荐优先" value="recommend"/></el-select></div></div>
<el-alert v-if="error" :title="error" type="error" show-icon :closable="false"/><el-button v-if="error" @click="load">重新加载</el-button>
<ItemSkeleton v-if="busy" :count="6"/><div v-else class="item-grid catalog-grid" :aria-busy="busy"><ItemCard v-for="item in rows" :key="item.id" :item="item" @favorite-change="refreshFavorites"><template v-if="mode==='mine'" #default><el-tag>{{ ITEM_STATUS_META[item.status]?.label }}</el-tag><el-button link type="primary" @click="router.push('/publish?id='+item.id)">编辑</el-button><el-button link @click="change(item)">上下架</el-button><el-button link type="danger" @click="change(item,true)">删除</el-button></template></ItemCard></div>
<el-empty v-if="!busy&&!error&&!rows.length" description="没有找到匹配物品，试试其他分类或关键词"><el-button @click="reset">清除筛选</el-button></el-empty><el-pagination v-if="!error&&total>0" v-model:current-page="query.page" :page-size="query.size" :total="total" layout="prev,pager,next" @current-change="search(false)"/>
</template>
<style scoped>
.category-browser{margin-top:22px;padding:18px;background:#fff9f5aa;border:1px solid #efd1c6;border-radius:14px}.category-browser-head{display:flex;align-items:baseline;justify-content:space-between;gap:12px;margin-bottom:12px}.category-browser-head span{font-size:13px;font-weight:700;color:#8f2825}.category-browser-head small{color:var(--rental-muted);font-size:10px}.category-browser-grid{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:8px}.category-browser-grid button{display:flex;align-items:center;gap:8px;min-height:42px;padding:8px 10px;border:1px solid #efd7cf;border-radius:9px;background:#fff;color:var(--rental-text);font:inherit;text-align:left;cursor:pointer}.category-browser-grid button:hover,.category-browser-grid button:focus-visible{border-color:var(--el-color-primary);background:var(--rental-soft);transform:translateY(-1px)}.category-browser-grid button:active{border-color:#9f2724;background:#f7d8cf;transform:none}.category-browser-grid span{font-size:9px;color:#ad7369}.category-browser-grid strong{min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:12px}
.category-browser-grid button.selected{border-color:var(--el-color-primary);background:var(--rental-soft);color:var(--el-color-primary)}
@media(max-width:900px){.category-browser-grid{grid-template-columns:repeat(3,minmax(0,1fr))}}
@media(max-width:520px){.category-browser{padding:14px}.category-browser-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.category-browser-head{align-items:start;flex-direction:column;gap:4px}}
@media(prefers-reduced-motion:reduce){.category-browser-grid button:hover,.category-browser-grid button:focus-visible{transform:none}}
.catalog-heading{display:flex;justify-content:space-between;align-items:center;gap:18px;padding:8px 0 24px}.catalog-breadcrumb{color:var(--rental-muted);font-size:12px;margin:0 0 22px}.catalog-heading h1{font-size:32px;margin:0 0 10px;color:var(--rental-text)}.catalog-filters{border:1px solid var(--rental-border);border-radius:16px;background:#fff;padding:24px}.catalog-search{display:flex;gap:12px;max-width:650px}.personal-search .el-input{flex:1}.category-options{display:flex;flex-wrap:wrap;gap:8px;align-items:center;border-top:1px solid var(--rental-border);padding-top:20px;margin-top:22px}.filter-label{font-size:13px;color:var(--rental-muted);margin-right:14px}.category-options button{background:transparent;border:0;border-radius:7px;padding:9px 14px;color:var(--rental-muted);cursor:pointer;font:inherit;font-size:13px}.category-options button:hover{background:var(--rental-soft)}.category-options button.selected{background:var(--rental-soft);color:var(--el-color-primary);font-weight:600}.catalog-results{display:flex;align-items:center;justify-content:space-between;gap:16px;margin-top:24px;color:var(--rental-muted);font-size:13px}.catalog-sort{display:flex;align-items:center;gap:12px}.catalog-sort .el-select{width:160px}.catalog-grid{margin-top:16px;min-height:100px}@media(max-width:520px){.catalog-heading{align-items:start;flex-direction:column}.catalog-heading h1{font-size:27px}.catalog-filters{padding:16px}.catalog-results{align-items:start;flex-direction:column;gap:0}.category-options{gap:2px}.filter-label{width:100%;margin-bottom:6px}.catalog-sort{width:100%;justify-content:space-between}}
</style>
