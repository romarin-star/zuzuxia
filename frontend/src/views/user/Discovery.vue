<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import request from '@/api/request'
import ItemCard from '@/components/ItemCard.vue'
import ItemSkeleton from '@/components/ItemSkeleton.vue'
import SearchHistory from '@/components/SearchHistory.vue'
import SmartSearch from '@/components/SmartSearch.vue'
import { useSearchHistory } from '@/composables/useSearchHistory'
const {history,remember,clear}=useSearchHistory()
const router=useRouter(),keyword=ref(''),categories=ref([]),hot=ref([]),latest=ref([]),busy=ref(true),error=ref('')
function search(value=keyword.value){keyword.value=value;remember(value);router.push({path:'/items',query:value.trim()?{keyword:value.trim()}:{}})}
function category(categoryId){router.push({path:'/items',query:categoryId?{categoryId}:{}})}
async function load(){busy.value=true;error.value='';const results=await Promise.allSettled([request.get('/categories'),request.get('/items',{params:{sort:'hot',size:3}}),request.get('/items',{params:{sort:'latest',size:6}})]);const [c,h,l]=results;if(c.status==='fulfilled')categories.value=c.value;if(h.status==='fulfilled')hot.value=h.value.list;if(l.status==='fulfilled')latest.value=l.value.list;const failed=results.find(result=>result.status==='rejected');if(failed)error.value=failed.reason?.message||'部分内容加载失败';busy.value=false}
onMounted(load)
</script>
<template>
  <div class="discovery">
    <section class="discover-hero">
      <div class="hero-content">
        <p class="discover-kicker">让闲置流动，让生活轻一点</p><h1>好生活，<br/>不必每样都拥有。</h1><p class="hero-description">从一次露营到一场电影，<br/>为你的下一个生活计划，找到刚刚好的装备。</p>
        <SmartSearch v-model="keyword" :categories="categories" placeholder="想租点什么？相机、帐篷、投影仪…" button-label="去找找" aria-label="搜索物品" @search="search" @category="category"/>
        <SearchHistory :items="history" @clear="clear" @select="search"/>
        <router-link class="browse-all-link" to="/items">按分类浏览全部物品 →</router-link>
      </div>
      <div class="hero-note" aria-hidden="true"><span class="note-index">RENT · USE · RETURN</span><div class="note-symbol"><el-icon :size="76"><Goods/></el-icon></div><h2>用得上，就租一下。</h2><p>闲置有去处，生活有新意。</p><div class="note-tags"><span>按需租用</span><span>共享好物</span></div></div>
    </section>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon/><el-button v-if="error" class="section-gap" @click="load">重新加载</el-button>
    <div :aria-busy="busy">
      <section class="discover-section" aria-labelledby="hot-heading"><div class="section-heading"><div><span class="section-kicker">POPULAR PICKS</span><h2 id="hot-heading">大家都在看</h2><p>按浏览热度，发现值得一租的好物</p></div><router-link :to="{path:'/items',query:{sort:'hot'}}">更多热门 →</router-link></div><ItemSkeleton v-if="busy"/><div v-else class="item-grid"><ItemCard v-for="item in hot" :key="item.id" :item="item"/></div><el-empty v-if="!busy&&!error&&!hot.length" description="好物正在路上"/></section>
      <section class="discover-section" aria-labelledby="new-heading"><div class="section-heading"><div><span class="section-kicker">JUST ARRIVED</span><h2 id="new-heading">新上架，新灵感</h2><p>看看最近又有哪些闲置，等你来用</p></div><router-link :to="{path:'/items',query:{sort:'latest'}}">查看全部 →</router-link></div><ItemSkeleton v-if="busy"/><div v-else class="item-grid"><ItemCard v-for="item in latest" :key="item.id" :item="item"/></div><el-empty v-if="!busy&&!error&&!latest.length" description="暂时没有新物品"/></section>
    </div>
    <section class="share-banner"><div><h2>你的闲置，也许正是别人的需要。</h2><p>整理一下角落，让好物开启下一段旅程。</p></div><el-button type="primary" size="large" @click="router.push('/publish')">发布我的闲置</el-button></section>
  </div>
</template>
<style scoped>
.discovery{padding-top:12px}.discover-hero{display:grid;grid-template-columns:1.55fr .85fr;gap:32px;background:linear-gradient(120deg,#fff0e9,#f8d6c9);border:1px solid #f2d7cd;border-radius:24px;padding:48px;color:var(--rental-text)}.discover-kicker{font-size:13px;letter-spacing:2px;margin:0 0 20px}.hero-content{min-width:0}.hero-content h1{color:#a52c29;font-size:clamp(34px,4vw,52px);letter-spacing:-1px;line-height:1.25;margin:0 0 22px}.hero-description{color:var(--rental-muted);line-height:1.9;margin-bottom:26px}.browse-all-link{display:inline-block;margin-top:20px;color:var(--el-color-primary);font-size:14px;font-weight:600}.hero-note{background:#fff9f2;border:1px solid #f1d3c7;border-radius:100px 100px 16px 16px;align-self:center;text-align:center;padding:32px 20px;transform:rotate(3deg)}.note-index{font-size:10px;letter-spacing:3px;color:#9b6c61}.note-symbol{margin:30px auto 20px;color:var(--el-color-primary)}.hero-note h2{font-size:23px}.hero-note p{color:var(--rental-muted);font-size:13px}.note-tags{display:flex;justify-content:center;gap:12px;margin-top:28px}.note-tags span{border:1px solid var(--rental-border);border-radius:20px;padding:6px 12px;font-size:11px}.discover-section{margin-top:44px}.section-heading{display:flex;justify-content:space-between;align-items:end;gap:18px}.section-heading h2{font-size:25px;color:var(--rental-text);margin:8px 0}.section-heading p{color:var(--rental-muted);font-size:13px;margin:8px 0 0}.section-kicker{font-size:10px;font-weight:700;letter-spacing:2px;color:var(--el-color-primary)}.section-heading>a{font-size:13px;color:var(--el-color-primary);white-space:nowrap;padding:8px 0}.share-banner{display:flex;justify-content:space-between;align-items:center;gap:20px;background:var(--rental-soft);border-radius:16px;padding:30px;margin:44px 0 12px}.share-banner h2{font-size:21px;color:var(--rental-text)}.share-banner p{color:var(--rental-muted)}.item-grid{margin-top:22px}@media(max-width:900px){.discover-hero{grid-template-columns:1fr}.hero-note{display:none}}@media(max-width:700px){.discover-hero{padding:28px}.share-banner{align-items:start;flex-direction:column}.section-heading h2{font-size:22px}}@media(prefers-reduced-motion:reduce){.hero-note{transform:none}}
</style>
