<script setup>
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import request from '@/api/request'
import ItemCard from '@/components/ItemCard.vue'
import { useRail } from '@/composables/useRail'
import { useUserStore } from '@/stores/user'
import { categoryStyle, categoryArt, lowestDailyPrice } from '@/utils/storefront'

const router = useRouter()
const user = useUserStore()

const categories = ref([])
const allItems = ref([])
const allTotal = ref(0)
const latest = ref([])
const busy = ref(true)
const error = ref('')

const {
  el: catEl,
  canPrev: catCanPrev,
  canNext: catCanNext,
  prev: catPrev,
  next: catNext
} = useRail(1)

const {
  canPrev: latestCanPrev,
  canNext: latestCanNext,
  prev: latestPrev,
  next: latestNext,
  el: latestEl,
  onKeydown: latestKeydown
} = useRail(0.86)

const scenes = [
  { label: '旅行拍摄', category: '摄影器材', keyword: '相机', hint: '微单 · 稳定器 · 无人机' },
  { label: '户外露营', category: '户外露营', keyword: '露营', hint: '帐篷 · 蛋卷桌椅 · 储能电源' },
  { label: '居家健身', category: '运动健身', keyword: '健身', hint: '山地车 · 羽毛球拍 · 哑铃' },
  { label: '周末观影', category: '影音设备', keyword: '投影', hint: '4K 投影 · 蓝牙音箱 · 降噪耳机' }
]

const pickupSpots = computed(() => {
  const map = new Map()
  for (const item of allItems.value) {
    const name = (item.location || '').trim()
    if (!name) continue
    map.set(name, (map.get(name) || 0) + 1)
  }
  return [...map.entries()]
    .sort((a, b) => b[1] - a[1])
    .slice(0, 8)
    .map(([name, count]) => ({ name, count }))
})

const sceneCount = (scene) => {
  const cat = categories.value.find((c) => c.name === scene.category)
  return allItems.value.filter((i) => {
    if (cat && Number(i.categoryId) === Number(cat.id)) return true
    if (scene.category && String(i.categoryName || '') === scene.category) return true
    return (
      String(i.title || '').includes(scene.keyword) ||
      String(i.description || '').includes(scene.keyword)
    )
  }).length
}

function goScene(scene) {
  const cat = categories.value.find((c) => c.name === scene.category)
  if (cat) return goCategory(cat.id)
  return goKeyword(scene.keyword)
}

const lowestPrice = computed(() => {
  const prices = allItems.value.map((i) => Number(i.dailyPrice)).filter((n) => Number.isFinite(n))
  return prices.length ? Math.min(...prices) : null
})

const stats = computed(() => [
  { value: allTotal.value || allItems.value.length || 24, unit: '件', label: '在租好物' },
  { value: categories.value.length || 8, unit: '个', label: '品类可选' },
  {
    value: lowestPrice.value === null ? '10' : String(lowestPrice.value),
    unit: '起',
    label: '每天最低价',
    prefix: '¥'
  }
])

const categoriesWithMeta = computed(() =>
  categories.value.map((cat, index) => {
    const style = categoryStyle(cat, index)
    const min = lowestDailyPrice(allItems.value, cat.id)
    const count = allItems.value.filter((i) => Number(i.categoryId) === Number(cat.id)).length
    return {
      ...cat,
      art: categoryArt(cat, index),
      band: style.band,
      ink: style.ink,
      wide: !!style.wide,
      scale: style.scale || null,
      dark: style.ink === '#ffffff',
      min: min === null ? null : Math.round(min),
      count
    }
  })
)

/** ③ 编辑式活动卡（参考站同款：短句标题 + 一句说明 + 实拍大图，整卡可点进品类页） */
const PROMO_COPY = [
  { cat: '户外露营', photo: 'camping', title: '周末出走，去山野支起帐篷', body: '帐篷、蛋卷桌和露营灯按天租，约好地点当面交接，用完验完再还。' },
  { cat: '摄影器材', photo: 'camera', title: '重要时刻，好相机别将就', body: '相机、镜头和三脚架按天灵活租，当面验机取件，拍完轻松归还。' },
  { cat: '影音设备', photo: 'projector', strongShade: true, title: '周末宅家，把大片看个过瘾', body: '投影仪搭配音箱按天租，客厅秒变私人影院，看完当面验机归还。' },
  { cat: '电动工具', photo: 'tools', title: '居家小修，专业工具按天租', body: '电锤、曲线锯等工具按天租，装完书架和窗帘杆就还，不必闲置囤货。' },
  { cat: '家用电器', photo: 'appliance', title: '换季居家，小家电随用随租', body: '除湿机、挂烫机按天灵活租，短住或换季都适用，用完即还更省心。' },
  { cat: '乐器', photo: 'instruments', title: '想学乐器，先租几天试试手', body: '电子琴、吉他等乐器按天租，先上手体验再决定是否购买，归还当面验琴。' },
  { cat: '运动健身', photo: 'sport', title: '约了球局，装备随时配齐', body: '羽毛球拍、篮球与运动装备按天租，打完当面验还，轻松上场。' },
  { cat: '数码配件', photo: 'gear', title: '出门拍 Vlog，装备一步到位', body: '稳定器、补光灯与大容量电源按天租，便捷交接，归还当面清点。' }
]

const promoPhotos = import.meta.glob('../../assets/promo/*.webp', { eager: true, import: 'default' })
const photoOf = (name) => promoPhotos[`../../assets/promo/${name}.webp`] || null

const promoCards = computed(() =>
  PROMO_COPY.map((copy) => {
    const cat = categoriesWithMeta.value.find((c) => c.name === copy.cat)
    return {
      ...copy,
      img: photoOf(copy.photo),
      to: cat ? { path: '/items', query: { categoryId: cat.id } } : { path: '/items', query: { keyword: copy.cat } }
    }
  })
)

const steps = [
  { icon: 'Search', title: '挑到合适的那件', body: '按品类浏览或直接搜索，价格、押金、取件点一眼看清。' },
  { icon: 'Tickets', title: '选好日期即可下单', body: '选起止日期下单冻结押金，2 小时内完成支付，电子租赁合同即刻生效。' },
  { icon: 'Box', title: '当面取件当场验', body: '按约定地点取件，当面检查成色与配件，有问题当场说。' },
  { icon: 'RefreshLeft', title: '归还确认退押金', body: '发起归还，出租人验收通过后，押金原额退回钱包余额。' }
]

const guarantees = [
  { title: '押金托管', body: '下单只冻结，验收通过后原额退回' },
  { title: '归还验退', body: '验收通过即退回，进度在订单里可查' },
  { title: '争议赔付', body: '平台可从冻结押金中划扣给受损一方' },
  { title: '信用留痕', body: '每单评价计入双方信用分' },
  { title: '账目可查', body: '租金、押金、扣款每一笔都有流水' }
]

async function load() {
  busy.value = true
  error.value = ''
  const results = await Promise.allSettled([
    request.get('/categories'),
    request.get('/items', { params: { size: 50 } }),
    request.get('/items', { params: { sort: 'latest', size: 8 } })
  ])
  const [cats, all, latestRes] = results
  if (cats.status === 'fulfilled') categories.value = cats.value
  if (all.status === 'fulfilled') { allItems.value = all.value.list; allTotal.value = all.value.total ?? all.value.list.length }
  if (latestRes.status === 'fulfilled') latest.value = latestRes.value.list
  const failed = results.find((r) => r.status === 'rejected')
  if (failed) {
    const reason = failed.reason?.message
    error.value = reason ? `内容加载失败：${reason}` : '内容没能加载出来，请确认服务正常后重试。'
  }
  busy.value = false
}

const {
  el: promoEl,
  canPrev: promoCanPrev,
  canNext: promoCanNext,
  prev: promoPrevRaw,
  next: promoNextRaw,
  onKeydown: promoKeydown
} = useRail(1)

const PROMO_INTERVAL_MS = 4500
const promoPageCount = ref(1)
const promoActivePage = ref(0)
let promoTimer = null
let promoPaused = false
let promoResizeObserver = null

function syncPromoPager() {
  const node = promoEl.value
  if (!node || !node.clientWidth) return
  const pages = Math.max(1, Math.ceil((node.scrollWidth - 8) / node.clientWidth))
  promoPageCount.value = pages
  const maxScroll = Math.max(1, node.scrollWidth - node.clientWidth)
  const ratio = node.scrollLeft / maxScroll
  promoActivePage.value = Math.min(pages - 1, Math.max(0, Math.round(ratio * (pages - 1))))
}

function goPromoPage(index) {
  const node = promoEl.value
  if (!node || !node.clientWidth) return
  const pages = Math.max(1, promoPageCount.value)
  const target = ((index % pages) + pages) % pages
  const maxScroll = Math.max(0, node.scrollWidth - node.clientWidth)
  const left = pages <= 1 ? 0 : Math.round((target / (pages - 1)) * maxScroll)
  promoActivePage.value = target
  node.scrollTo({ left, behavior: 'smooth' })
  restartPromoAuto()
}

function promoPrev() {
  if (promoCanPrev.value) {
    promoPrevRaw()
    restartPromoAuto()
  } else {
    goPromoPage(promoPageCount.value - 1)
  }
}

function promoNext() {
  if (promoCanNext.value) {
    promoNextRaw()
    restartPromoAuto()
  } else {
    goPromoPage(0)
  }
}

function stopPromoAuto() {
  if (promoTimer != null) {
    clearInterval(promoTimer)
    promoTimer = null
  }
}

function startPromoAuto() {
  stopPromoAuto()
  if (promoPaused || document.hidden) return
  if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return
  promoTimer = setInterval(() => {
    const node = promoEl.value
    if (!node || promoPaused || document.hidden) return
    syncPromoPager()
    if (promoPageCount.value <= 1) return
    if (promoCanNext.value) {
      promoNextRaw()
    } else {
      node.scrollTo({ left: 0, behavior: 'smooth' })
    }
  }, PROMO_INTERVAL_MS)
}

function restartPromoAuto() {
  if (!promoPaused) startPromoAuto()
}

function pausePromo() {
  promoPaused = true
  stopPromoAuto()
}

function resumePromo() {
  promoPaused = false
  startPromoAuto()
}

function onVisibilityChange() {
  if (document.hidden) stopPromoAuto()
  else if (!promoPaused) startPromoAuto()
}

const goCategory = (id) => router.push({ path: '/items', query: { categoryId: id } })
const goKeyword = (keyword) => router.push({ path: '/items', query: { keyword } })

onMounted(() => {
  load()
  window.addEventListener('zuzuxia:address-updated', load)
  document.addEventListener('visibilitychange', onVisibilityChange)
  const node = promoEl.value
  if (node) {
    node.addEventListener('scroll', syncPromoPager, { passive: true })
    if ('ResizeObserver' in window) {
      promoResizeObserver = new ResizeObserver(syncPromoPager)
      promoResizeObserver.observe(node)
    }
    syncPromoPager()
  }
  startPromoAuto()
})
onUnmounted(() => {
  window.removeEventListener('zuzuxia:address-updated', load)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  promoEl.value?.removeEventListener('scroll', syncPromoPager)
  promoResizeObserver?.disconnect()
  promoResizeObserver = null
  stopPromoAuto()
})
watch(() => user.token, load)

const reveal = reactive({ hero: false })
onMounted(() => {
  requestAnimationFrame(() => (reveal.hero = true))
  // 兜底：rAF 被节流时不至于让首屏一直隐藏
  setTimeout(() => (reveal.hero = true), 400)
})
</script>

<template>
  <div class="store">
    <!-- ① 首屏 -->
    <section class="hero" :class="{ 'is-in': reveal.hero }">
      <div class="shell">
        <h1 class="hero-title">想用的好物，<br />按天租，不必买。</h1>
        <p class="hero-sub">相机、帐篷、投影仪、乐器 —— 按天灵活租，用完即还。</p>
      </div>

      <div class="shell hero-rail-wrap">
        <p v-if="busy" class="rail-note">正在加载…</p>
        <div
          v-else
          ref="catEl"
          class="cat-rail"
          :class="{ 'is-more': catCanNext }"
          role="list"
          aria-label="品类入口"
        >
          <button
            v-for="(cat, index) in categoriesWithMeta"
            :key="cat.id"
            type="button"
            role="listitem"
            class="cat-card"
            :style="{ background: cat.band, color: cat.ink, '--delay': index * 45 + 'ms' }"
            @click="goCategory(cat.id)"
          >
            <span class="cat-art" :class="{ 'is-wide': cat.wide }">
              <img
                v-if="cat.art"
                :src="cat.art"
                :style="cat.scale ? { '--art-scale': cat.scale } : null"
                alt=""
                loading="eager"
              />
            </span>
            <span class="cat-copy">
              <strong>{{ cat.name }}</strong>
              <span v-if="cat.min !== null">¥{{ cat.min }} 起 / 天</span>
              <span v-else>{{ cat.count }} 件在租</span>
            </span>
          </button>
        </div>

        <!-- 品类行翻页 -->
        <button
          v-if="!busy && catCanPrev"
          type="button"
          class="rail-page rail-page--prev"
          aria-label="上一组品类"
          @click="catPrev"
        >
          <el-icon :size="20"><ArrowLeft /></el-icon>
        </button>
        <button
          v-if="!busy && catCanNext"
          type="button"
          class="rail-page rail-page--next"
          aria-label="下一组品类"
          @click="catNext"
        >
          <el-icon :size="20"><ArrowRight /></el-icon>
        </button>
      </div>
    </section>

    <!-- ② 数据带 -->
    <section class="shell stats" aria-label="平台概况">
      <div v-for="s in stats" :key="s.label" class="stat">
        <p class="stat-value">
          <span v-if="s.prefix" class="stat-prefix">{{ s.prefix }}</span>{{ s.value
          }}<span class="stat-unit">{{ s.unit }}</span>
        </p>
        <p class="stat-label">{{ s.label }}</p>
      </div>
    </section>

    <el-alert
      v-if="error"
      class="shell store-alert"
      :title="error"
      type="error"
      :closable="false"
      show-icon
    >
      <template #default>
        <el-button link type="primary" size="small" @click="load()">重试</el-button>
      </template>
    </el-alert>

    <!-- ③ 品类入口（自动轮转推广卡） -->
    <section
      class="shell promo-section"
      aria-label="按品类选购"
      @mouseenter="pausePromo"
      @mouseleave="resumePromo"
      @focusin="pausePromo"
      @focusout="resumePromo"
    >
      <div class="promo-wrap">
        <div
          ref="promoEl"
          class="promo-rail"
          tabindex="0"
          role="group"
          aria-label="活动推荐，自动轮转且可左右切换"
          @keydown="promoKeydown"
        >
          <router-link
            v-for="promo in promoCards"
            :key="promo.cat"
            :to="promo.to"
            class="promo-card"
            :class="{ 'is-strong-shade': promo.strongShade }"
            :style="promo.img ? { backgroundImage: `url(${promo.img})` } : null"
          >
            <span class="promo-shade" aria-hidden="true" />
            <span class="promo-copy">
              <strong>{{ promo.title }}</strong>
              <span class="promo-body">{{ promo.body }}</span>
            </span>
          </router-link>
        </div>
        <button type="button" class="promo-nav promo-nav--prev" aria-label="上一组" @click="promoPrev">
          <el-icon :size="22"><ArrowLeft /></el-icon>
        </button>
        <button type="button" class="promo-nav promo-nav--next" aria-label="下一组" @click="promoNext">
          <el-icon :size="22"><ArrowRight /></el-icon>
        </button>
      </div>
      <div v-if="promoPageCount > 1" class="promo-dots" role="tablist" aria-label="推荐轮播页码">
        <button
          v-for="n in promoPageCount"
          :key="n"
          type="button"
          role="tab"
          class="promo-dot"
          :class="{ 'is-active': promoActivePage === n - 1 }"
          :aria-selected="promoActivePage === n - 1"
          :aria-label="`切换到第 ${n} 组推荐`"
          @click="goPromoPage(n - 1)"
        />
      </div>
    </section>

    <!-- ④ 最新上架 -->
    <section class="shell rail-section">
      <header class="rail-head">
        <router-link class="rail-title" :to="{ path: '/items', query: { sort: 'latest' } }">
          最新上架
          <el-icon :size="16"><ArrowRight /></el-icon>
        </router-link>
        <div class="rail-arrows">
          <button
            type="button"
            class="rail-arrow"
            :disabled="!latestCanPrev"
            aria-label="上一组"
            @click="latestPrev"
          >
            <el-icon :size="24"><ArrowLeft /></el-icon>
          </button>
          <button
            type="button"
            class="rail-arrow"
            :disabled="!latestCanNext"
            aria-label="下一组"
            @click="latestNext"
          >
            <el-icon :size="24"><ArrowRight /></el-icon>
          </button>
        </div>
      </header>

      <div v-if="busy" class="rail-skeleton">
        <span v-for="n in 5" :key="n" class="skeleton-card" />
      </div>
      <div
        v-else
        ref="latestEl"
        class="goods-rail"
        :class="{ 'is-more': latestCanNext }"
        tabindex="0"
        role="group"
        aria-label="最新上架，可左右滚动"
        @keydown="latestKeydown"
      >
        <ItemCard v-for="item in latest" :key="item.id" :item="item" class="goods-rail-item" />
      </div>
      <p v-if="!busy && !latest.length" class="rail-note">暂时没有最新上架，换个品类逛逛。</p>
    </section>

    <!-- ⑥ 按用途找 -->
    <section class="shell scene-section" aria-labelledby="scene-title">
      <h2 id="scene-title" class="section-title">按用途找</h2>
      <div class="scene-grid">
        <button
          v-for="scene in scenes"
          :key="scene.label"
          type="button"
          class="scene-tile"
          @click="goScene(scene)"
        >
          <span class="scene-label">{{ scene.label }}</span>
          <span class="scene-hint">{{ scene.hint }}</span>
          <span class="scene-count">{{ sceneCount(scene) }} 件在租</span>
        </button>
      </div>
    </section>

    <!-- ⑥-2 热门交接点 -->
    <section v-if="pickupSpots.length" class="shell spot-section" aria-labelledby="spot-title">
      <div class="section-head">
        <h2 id="spot-title" class="section-title">热门交接点</h2>
        <router-link class="section-more" to="/items">
          浏览全部物品
          <el-icon :size="14"><ArrowRight /></el-icon>
        </router-link>
      </div>
      <div class="spot-row">
        <router-link
          v-for="spot in pickupSpots"
          :key="spot.name"
          class="spot-tile"
          :to="{ path: '/items', query: { keyword: spot.name } }"
        >
          <span class="spot-pin"><el-icon :size="16"><Location /></el-icon></span>
          <span class="spot-name" :title="spot.name">{{ spot.name }}</span>
          <span class="spot-count">{{ spot.count }} 件可租</span>
        </router-link>
      </div>
    </section>

    <!-- ⑦ 怎么租 -->
    <section id="how-it-works" class="shell">
      <div class="panel">
      <div class="panel-head">
        <p class="eyebrow-lead">怎么租</p>
        <h2 class="panel-title">四步，就能用上。</h2>
        <p class="panel-sub">选好物、定日期、当面验交、归还退押。按天计费，无会员费与隐性消费。</p>
      </div>
      <div class="step-grid">
        <article v-for="(step, i) in steps" :key="step.title" class="step-card" :class="'step-' + i">
          <span class="step-icon">
            <span class="step-pulse" aria-hidden="true" />
            
            <el-icon :size="40" class="step-glyph"><component :is="step.icon" /></el-icon>
          </span>
          <p class="step-index">0{{ i + 1 }}</p>
          <h3 class="step-title">{{ step.title }}</h3>
          <p class="step-body">{{ step.body }}</p>
        </article>
      </div>
        <div class="panel-cta">
          <router-link class="pill pill--dark" to="/items">看看全部物品</router-link>
        </div>
      </div>
    </section>

    <!-- ⑧ 保障对比 -->
    <section id="guarantee" class="shell">
      <div class="panel panel--guarantee">
      <div class="panel-head">
        <p class="eyebrow-lead">保障</p>
        <h2 class="panel-title">押金有托管，纠纷有出口。</h2>
        <p class="panel-sub">同样是借东西，走平台和私下转账，差别在这五件事上。</p>
      </div>

      <div class="guarantee-table" role="table" aria-label="平台保障对比">
        <div class="guarantee-head" role="row">
          <span role="columnheader">保障项</span>
          <span class="guarantee-col guarantee-col--brand" role="columnheader" aria-label="走租租侠" />
          <span class="guarantee-col" role="columnheader">私下转账</span>
        </div>
        <div class="guarantee-rows">
          <span class="guarantee-band" aria-hidden="true">
            <span class="band-label">走租租侠</span>
          </span>
          <div v-for="row in guarantees" :key="row.title" class="guarantee-row" role="row">
            <div class="guarantee-copy" role="cell">
              <strong>{{ row.title }}</strong>
              <span>{{ row.body }}</span>
            </div>
            <div class="guarantee-cell guarantee-cell--brand" role="cell">
              <span class="mark mark--yes" aria-label="支持">
                <el-icon :size="13"><Check /></el-icon>
              </span>
            </div>
            <div class="guarantee-cell" role="cell">
              <span class="mark mark--no" aria-label="不支持">
                <el-icon :size="13"><Close /></el-icon>
              </span>
            </div>
          </div>
        </div>
      </div>
      </div>
    </section>

    <!-- ⑨ 底部转化 -->
    <section class="shell closing">
      <div class="closing-inner">
        <div class="closing-copy">
          <h2>准备好开启第一单租赁了吗？</h2>
          <p>从一天到一个月，按实际需要灵活租期，归还验收通过后押金原路退回钱包。</p>
        </div>
        <div class="closing-actions">
          <router-link class="pill pill--brand" to="/items">浏览全部好物</router-link>
          <router-link class="pill pill--white" to="/favorites">查看我的收藏</router-link>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.store {
  padding-bottom: 64px;
}

/* ── 首屏 ── */
.hero {
  padding-top: 40px;
}

.hero-title {
  max-width: 900px;
  margin: 0 auto;
  font-family: var(--font-display);
  font-size: clamp(32px, 4.45vw, 64px);
  font-weight: 900;
  line-height: 1;
  letter-spacing: -0.03em;
  color: var(--ink);
  text-align: center;
  text-wrap: balance;
}

.hero-sub {
  max-width: 640px;
  margin: 22px auto 0;
  font-size: 20px;
  font-weight: 500;
  line-height: 1.5;
  color: var(--muted);
  text-align: center;
  text-wrap: balance;
  /* 中文按标点断行，避免「乐/器」这种词内断字 */
  word-break: keep-all;
}

.hero-rail-wrap {
  position: relative;
  margin-top: 90px;
}

/* 首屏入场：标题、副题、卡片依次出现。
   仅在允许动效时把初始态设为透明，避免减少动效时整屏不显示。*/
@media (prefers-reduced-motion: no-preference) {
  .hero-title,
  .hero-sub,
  .cat-card {
    opacity: 0;
    transform: translateY(14px);
  }
}

.hero.is-in .hero-title,
.hero.is-in .hero-sub {
  animation: rise 0.62s cubic-bezier(0.22, 0.61, 0.36, 1) forwards;
}

.hero.is-in .hero-sub {
  animation-delay: 0.08s;
}

.hero.is-in .cat-card {
  animation: rise 0.6s cubic-bezier(0.22, 0.61, 0.36, 1) forwards;
  animation-delay: calc(0.16s + var(--delay, 0ms));
}

@keyframes rise {
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

/* ── 品类卡 ── */
.cat-rail.is-more {
  mask-image: linear-gradient(90deg, #000 0, #000 calc(100% - 96px), transparent 100%);
  animation: edge-fade-in 0.24s linear;
}

.cat-rail {
  display: flex;
  gap: 18px;
  overflow-x: auto;
  /* 上方留出空间，让品类主图可以越过卡片上沿而不被滚动容器裁掉 */
  padding-top: 30px;
  margin-top: -30px;
  padding-bottom: 4px;
  scroll-snap-type: x proximity;
  scrollbar-width: none;
}

.cat-rail::-webkit-scrollbar {
  height: 0;
}

.rail-page {
  position: absolute;
  /* 对齐卡片中线：轨道顶部 30px 留给图片上溢，卡片高 250，按钮 40 → 30 + 125 − 20 */
  top: 135px;
  z-index: 3;
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  padding: 0;
  border: 0;
  border-radius: 999px;
  background: #fff;
  color: var(--ink);
  cursor: pointer;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.16);
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.2s ease-in-out, box-shadow 0.2s ease-in-out;
}

/* 原站：平时隐藏，鼠标进入轨道才淡入 */
.hero-rail-wrap:hover .rail-page,
.rail-page:focus-visible {
  opacity: 1;
  pointer-events: auto;
}

.rail-page:hover {
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.22);
}

.rail-page--prev {
  /* 轨道左右各 72 的 gutter 再内缩 16，与原站 88 / 1312 一致 */
  left: 88px;
}

.rail-page--next {
  right: 88px;
}

.cat-card {
  position: relative;
  flex: 0 0 260px;
  height: 250px;
  padding: 0 20px 22px;
  border: 0;
  border-radius: var(--radius-block);
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
  align-items: flex-start;
  overflow: visible;
  cursor: pointer;
  text-align: left;
  scroll-snap-align: start;
  font-family: var(--font-ui);
}

.cat-art {
  position: absolute;
  transition: transform 0.2s ease-out;
  left: 20px;
  right: 20px;
  top: -18px;
  bottom: 84px;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  overflow: hidden;
}

/* 先让产品整体放得下，再统一放大 14%，高出一截就形成出框层次 */
.cat-card:hover .cat-art,
.cat-card:focus-visible .cat-art {
  transform: translateY(-8px);
}

.cat-art img {
  max-width: 100%;
  max-height: 100%;
  width: auto;
  height: auto;
  object-fit: contain;
  transform-origin: bottom center;
  transform: scale(var(--art-scale, 1.05)) translateY(-2px);
  transition: transform 0.45s cubic-bezier(0.22, 0.61, 0.36, 1);
}

.cat-card:hover .cat-art img,
.cat-card:focus-visible .cat-art img {
  transform: scale(calc(var(--art-scale, 1.05) * 1.04)) translateY(-8px);
}

.cat-copy {
  position: relative;
  z-index: 1;
  min-height: 68px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.cat-copy strong {
  font-size: 18px;
  font-weight: 800;
  letter-spacing: -0.01em;
}

.cat-copy span {
  font-size: 13px;
  opacity: 0.78;
}

/* ── 数据带 ── */
.stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  margin-top: 56px;
  padding-block: 26px;
  border-top: 1px solid var(--line);
  border-bottom: 1px solid var(--line);
}

.stat {
  padding-inline: 8px;
  text-align: center;
}

.stat + .stat {
  border-left: 1px solid var(--line);
}

.stat-value {
  margin: 0;
  font-family: var(--font-display);
  font-size: 30px;
  font-weight: 900;
  letter-spacing: -0.03em;
  color: var(--brand);
  font-variant-numeric: tabular-nums;
}

.stat-prefix {
  font-size: 20px;
  margin-right: 1px;
}

.stat-unit {
  margin-left: 3px;
  font-size: 15px;
  letter-spacing: 0;
}

.stat-label {
  margin: 3px 0 0;
  font-size: 13px;
  color: var(--muted);
}

.store-alert {
  margin-top: 24px;
}

/* ── 推广卡 ── */
.promo-section {
  position: relative;
  margin-top: 58px;
}
.promo-wrap {
  position: relative;
}

.promo-dots {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  margin-top: 14px;
}

.promo-dot {
  width: 7px;
  height: 7px;
  padding: 0;
  border: 0;
  border-radius: 999px;
  background: #d8d8d8;
  cursor: pointer;
  transition: width 0.22s ease, background-color 0.22s ease;
}

.promo-dot:hover {
  background: #a8a8a8;
}

.promo-dot.is-active {
  width: 24px;
  background: var(--ink-strong, #1d1d1d);
}

/* 悬浮才出现的翻页圆钮（参考站的做法） */
.promo-nav {
  position: absolute;
  top: 50%;
  z-index: 3;
  width: 44px;
  height: 44px;
  display: grid;
  place-items: center;
  border: 0;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.94);
  color: var(--ink, #282828);
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.16);
  cursor: pointer;
  opacity: 0;
  transform: translateY(-50%) scale(0.92);
  transition: opacity 0.18s ease, transform 0.18s ease, background-color 0.15s ease;
}
.promo-nav--prev { left: -8px; }
.promo-nav--next { right: -8px; }
.promo-section:hover .promo-nav,
.promo-section:focus-within .promo-nav {
  opacity: 1;
  transform: translateY(-50%) scale(1);
}
.promo-nav:hover:not(:disabled) {
  background: #fff;
}
.promo-nav:disabled {
  opacity: 0;
  pointer-events: none;
}
.promo-section:hover .promo-nav:disabled {
  opacity: 0.3;
  pointer-events: none;
}

.promo-rail {
  display: flex;
  gap: 18px;
  overflow-x: auto;
  scrollbar-width: none;
  scroll-snap-type: x proximity;
  padding-bottom: 4px;
}
.promo-rail::-webkit-scrollbar {
  height: 0;
}

.promo-card {
  position: relative;
  flex: 0 0 calc((100% - 36px) / 3);
  min-height: 400px;
  padding: 30px 28px;
  background-color: #2b2b2f;
  background-size: cover;
  scroll-snap-align: start;
  background-position: center center;
  color: #fff;
  border-radius: var(--radius-block);
  overflow: hidden;
  display: flex;
  isolation: isolate;
}

.promo-card.is-dark {
  background: linear-gradient(126deg, #26262b 0%, #131317 58%, #0b0b0e 100%);
}

.promo-card.is-brand {
  background: linear-gradient(126deg, #ff3f6e 0%, #fe1251 46%, #d20a3f 100%);
}

.promo-card.is-light {
  background: linear-gradient(126deg, #ececf1 0%, #dcdce5 100%);
  color: var(--ink);
}

.promo-card.is-strong-shade .promo-shade {
  background: linear-gradient(180deg, rgba(0, 0, 0, 0.8) 0%, rgba(0, 0, 0, 0.5) 42%, rgba(0, 0, 0, 0.08) 78%);
}

.promo-shade {
  position: absolute;
  inset: 0;
  z-index: 1;
  background: linear-gradient(180deg, rgba(0, 0, 0, 0.62) 0%, rgba(0, 0, 0, 0.26) 46%, rgba(0, 0, 0, 0) 72%);
  pointer-events: none;
}

.promo-copy {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-width: 78%;
}

.promo-copy strong {
  font-family: var(--font-display);
  font-size: 21px;
  font-weight: 900;
  line-height: 1.32;
  letter-spacing: -0.02em;
  color: #fff;
  text-shadow: 0 2px 12px rgba(0, 0, 0, 0.28);
}

.promo-place {
  display: block;
  margin-top: 6px;
  font-size: 12.5px;
  opacity: 0.72;
}

.promo-body {
  font-size: 13px;
  line-height: 1.62;
  color: rgba(255, 255, 255, 0.9);
  max-width: 300px;
  text-shadow: 0 1px 10px rgba(0, 0, 0, 0.35);
}

.promo-arrow {
  position: absolute;
  top: 22px;
  right: 22px;
  z-index: 3;
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: #fff;
  color: #1d1d1d;
  transition: transform 0.2s ease;
}

.promo-card:hover .promo-arrow {
  transform: translateX(2px);
}

.promo-art {
  position: absolute;
  right: 7%;
  bottom: 7%;
  width: 38%;
  height: 50%;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  pointer-events: none;
}

.promo-art img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
  object-position: bottom right;
  transform: rotate(-3deg);
  filter: drop-shadow(0 18px 26px rgba(0, 0, 0, 0.22));
}

.is-brand .promo-art img {
  filter: drop-shadow(0 22px 30px rgba(90, 0, 20, 0.3));
}

/* ── 商品轨道 ── */
.rail-section {
  margin-top: 64px;
}

.rail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 20px;
}

.rail-title {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 32px;
  font-weight: 800;
  line-height: 1.2;
  letter-spacing: -0.02em;
  color: var(--ink);
}

.rail-title:hover {
  color: var(--ink-strong);
}

.rail-arrows {
  display: flex;
  gap: 8px;
}

.rail-arrow {
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  padding: 0;
  border: 0;
  border-radius: 999px;
  background: var(--surface);
  color: var(--ink);
  cursor: pointer;
  transition: background-color 0.16s ease, color 0.16s ease, transform 0.1s cubic-bezier(0.2, 0, 0, 1);
}

.rail-arrow:hover:not(:disabled) {
  background: #f1f1f1;
}

.rail-arrow:active:not(:disabled) {
  transform: scale(0.96);
}

.rail-arrow:disabled {
  color: #999999;
  cursor: default;
}

.goods-rail.is-more {
}

.goods-rail {
  display: flex;
  gap: 16px;
  overflow-x: auto;
  scroll-snap-type: x proximity;
  scrollbar-width: none;
  padding-bottom: 6px;
  outline: none;
}

.goods-rail::-webkit-scrollbar {
  height: 0;
}

.goods-rail:focus-visible {
  outline: 2px solid var(--ink);
  outline-offset: 6px;
  border-radius: 18px;
}

.goods-rail-item {
  flex: 0 0 256px;
  scroll-snap-align: start;
}

.rail-skeleton {
  display: flex;
  gap: 16px;
  overflow: hidden;
}

.skeleton-card {
  flex: 0 0 256px;
  height: 409px;
  border-radius: var(--radius-card);
  background: linear-gradient(100deg, #f4f4f4 20%, #ebebeb 40%, #f4f4f4 60%);
  background-size: 220% 100%;
  animation: shimmer 1.4s linear infinite;
}

@keyframes shimmer {
  to {
    background-position: -120% 0;
  }
}

.rail-note {
  margin: 0;
  padding: 24px 0;
  font-size: 14px;
  color: var(--subtle);
}

/* ── 按用途找 ── */
.scene-section {
  margin-top: 64px;
}

.section-title {
  margin: 0 0 20px;
  font-size: 32px;
  font-weight: 800;
  line-height: 1.2;
  letter-spacing: -0.02em;
  color: var(--ink);
}

.scene-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.scene-tile {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 22px 22px 18px;
  border: 0;
  border-radius: var(--radius-card);
  background: var(--surface);
  text-align: left;
  cursor: pointer;
  font-family: var(--font-ui);
  transition: background-color 0.18s ease;
}

.scene-tile:hover {
  background: #efefef;
}

.scene-label {
  font-size: 16px;
  font-weight: 800;
  letter-spacing: -0.01em;
  color: var(--ink);
}

.scene-hint {
  font-size: 12.5px;
  color: var(--muted);
}

.scene-count {
  margin-top: 12px;
  font-size: 12px;
  font-weight: 600;
  color: var(--brand);
}

/* ── 灰底板块 ── */
.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}

.section-head .section-title {
  margin: 0;
}

.section-more {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  font-weight: 700;
  color: var(--ink);
  text-decoration: none;
  white-space: nowrap;
  transition: color 0.16s ease;
}

.section-more:hover {
  color: var(--brand);
}

.spot-section {
  margin-top: 56px;
}

.spot-row {
  display: grid;
  grid-template-columns: repeat(8, minmax(0, 1fr));
  gap: 12px;
}

.spot-tile {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 96px;
  padding: 10px;
  border-radius: 12px;
  background: var(--surface);
  text-align: center;
  transition: background-color 0.16s ease;
}

.spot-tile:hover {
  background: var(--brand-soft);
}

.spot-pin {
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: #fff;
  color: var(--brand);
}

.spot-name {
  font-size: 12.5px;
  font-weight: 700;
  line-height: 1.25;
  color: var(--ink);
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.spot-count {
  font-size: 11px;
  color: var(--muted);
}

.panel {
  margin-top: 72px;
  padding: 72px clamp(22px, 5.2vw, 72px);
  border-radius: var(--radius-block);
  background: var(--surface);
}

.panel-head {
  max-width: 620px;
  margin: 0 auto 40px;
  text-align: center;
}

.eyebrow-lead {
  margin: 0 0 12px;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.22em;
  text-transform: uppercase;
  color: var(--muted);
}

.panel-title {
  margin: 0;
  font-family: var(--font-display);
  font-size: clamp(28px, 3.3vw, 48px);
  font-weight: 800;
  line-height: 1.2;
  letter-spacing: -0.025em;
  color: var(--ink);
  text-wrap: balance;
}

.panel-sub {
  margin: 14px 0 0;
  font-size: 15px;
  line-height: 1.6;
  color: var(--muted);
}

.step-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.step-card {
  padding: 24px 22px 26px;
  border-radius: var(--radius-card);
  background: #fff;
}

.step-icon {
  position: relative;
  display: grid;
  place-items: center;
  width: 96px;
  height: 96px;
  margin-bottom: 26px;
  color: var(--brand);
}

/* 图标本体：2s 上下浮 −2%（原站 iYralV/mWbUJ 实测） */
.step-glyph {
  position: relative;
  z-index: 2;
  animation: step-float 2s ease-in-out infinite;
}

/* 轨道环：4s 匀速旋转（原站 juDkin） */
.step-orbit {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  animation: step-spin 4s linear infinite;
}

.orbit-track {
  fill: none;
  stroke: currentColor;
  stroke-width: 1.4;
  stroke-dasharray: 5 9;
  opacity: 0.34;
  animation: step-stroke 2.3s linear infinite;
}

.orbit-dot {
  fill: currentColor;
  opacity: 0.75;
}

/* 呼吸环：5s 脉冲（原站 cwrMFV 实测 0→1.12→1→0） */
.step-pulse {
  position: absolute;
  inset: -6px;
  z-index: 1;
  border-radius: 50%;
  background: var(--brand);
  opacity: 0.06;
  transform: scale(0);
  animation: step-pulse 5s ease-in-out infinite;
}

@keyframes edge-fade-in {
  from { mask-position: 96px 0, 0 0; }
  to { mask-position: 0 0, 0 0; }
}

@keyframes step-float {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-2%); }
}

@keyframes step-spin {
  to { transform: rotate(360deg); }
}

@keyframes step-stroke {
  0% { stroke-dashoffset: 0; opacity: 0.34; }
  50% { stroke-dashoffset: 50; opacity: 0.18; }
  100% { stroke-dashoffset: 100; opacity: 0.34; }
}

@keyframes step-pulse {
  0% { transform: scale(0); opacity: 0; }
  9% { transform: scale(1.12); opacity: 0.08; }
  15% { transform: scale(1); opacity: 0.055; }
  58% { transform: scale(1); opacity: 0.055; }
  66% { transform: scale(0); opacity: 0; }
  100% { transform: scale(0); opacity: 0; }
}


/* ── 四步动画差异化：每步一个隐喻，不再共用同一套旋转 ── */
/* 01 搜索：放大镜对焦 + 横向扫描光带 */
.step-0 .step-glyph { animation: step-focus 3.6s ease-in-out infinite; }
.step-0 .step-orbit { animation: none; }
.step-0 .orbit-track { stroke-dasharray: none; stroke-width: 1.2; animation: step-lens 3.6s ease-in-out infinite; }
.step-0 .orbit-dot { display: none; }
.step-0 .step-pulse { animation: none; opacity: 0; }
.step-0 .step-icon::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: 50%;
  background: linear-gradient(100deg, transparent 32%, rgba(254, 18, 81, 0.2) 50%, transparent 68%);
  background-size: 260% 100%;
  background-position: 150% 0;
  animation: step-sweep 3.6s ease-in-out infinite;
  pointer-events: none;
}

/* 02 提交：图标向下轻顿（像点提交），虚线单向流动 */
.step-1 .step-glyph { animation: step-press 3s ease-in-out infinite; }
.step-1 .step-orbit { animation: step-flow 3s linear infinite; }
.step-1 .orbit-dot { animation: step-blink 3s ease-in-out infinite; }
.step-1 .step-pulse { animation: none; opacity: 0; }

/* 03 取件：包裹弹跳 + 落地阴影 */
.step-2 .step-icon::before {
  content: '';
  position: absolute;
  left: 50%;
  bottom: 4px;
  width: 52%;
  height: 10px;
  border-radius: 50%;
  background: radial-gradient(ellipse at center, rgba(254, 18, 81, 0.28), transparent 70%);
  transform: translateX(-50%);
  animation: step-shadow 2.6s cubic-bezier(0.3, 0.7, 0.4, 1) infinite;
  pointer-events: none;
}
.step-2 .step-glyph { animation: step-bounce 2.6s cubic-bezier(0.3, 0.7, 0.4, 1) infinite; }
.step-2 .step-orbit { display: none; }
.step-2 .orbit-dot { animation: none; opacity: 0.5; }
.step-2 .step-pulse { animation: step-ripple 2.6s ease-out infinite; }

/* 04 归还：循环箭头自转（保留旋转隐喻，但只有这一步转） */
.step-3 .step-glyph { animation: step-turn 6s linear infinite; }
.step-3 .step-orbit { animation: step-spin-rev 4s linear infinite; }

@keyframes step-focus {
  0%, 100% { transform: scale(1); }
  45% { transform: scale(1.08); }
  55% { transform: scale(1.08); }
}
@keyframes step-sweep {
  0%, 12% { background-position: 150% 0; }
  62%, 100% { background-position: -50% 0; }
}
@keyframes step-press {
  0%, 100% { transform: translateY(0); }
  38% { transform: translateY(3px); }
  46% { transform: translateY(-1px); }
  60% { transform: translateY(0); }
}
@keyframes step-flow {
  to { transform: rotate(-360deg); }
}
@keyframes step-blink {
  0%, 100% { opacity: 0.75; }
  50% { opacity: 0.15; }
}
@keyframes step-bounce {
  0%, 100% { transform: translateY(0) scaleY(1); }
  18% { transform: translateY(0) scaleY(0.92); }
  42% { transform: translateY(-7px) scaleY(1.04); }
  62% { transform: translateY(0) scaleY(0.96); }
  76% { transform: translateY(-2px) scaleY(1); }
}
@keyframes step-ripple {
  0% { transform: scale(0.6); opacity: 0.14; }
  55% { transform: scale(1.18); opacity: 0; }
  100% { transform: scale(1.18); opacity: 0; }
}
@keyframes step-lens {
  0%, 100% { opacity: 0.22; }
  45% { opacity: 0.42; }
  55% { opacity: 0.42; }
}
@keyframes step-shadow {
  0%, 100% { transform: translateX(-50%) scaleX(1); opacity: 0.55; }
  18% { transform: translateX(-50%) scaleX(1.12); opacity: 0.4; }
  42% { transform: translateX(-50%) scaleX(0.72); opacity: 0.8; }
  62% { transform: translateX(-50%) scaleX(1.05); opacity: 0.45; }
  76% { transform: translateX(-50%) scaleX(0.9); opacity: 0.6; }
}
@keyframes step-turn {
  0%, 70% { transform: rotate(0deg); }
  100% { transform: rotate(-360deg); }
}
@keyframes step-spin-rev {
  to { transform: rotate(-360deg); }
}

@media (prefers-reduced-motion: reduce) {
  .step-glyph, .step-orbit, .step-pulse, .orbit-track, .orbit-dot, .step-icon::before, .step-icon::after { animation: none !important; }
}

.step-index {
  margin: 18px 0 6px;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.14em;
  color: var(--subtle);
}

.step-title {
  margin: 0 0 8px;
  font-size: 17px;
  font-weight: 800;
  letter-spacing: -0.01em;
  color: var(--ink);
}

.step-body {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.6;
  color: var(--muted);
}

.panel-cta {
  display: flex;
  justify-content: center;
  margin-top: 32px;
}

/* ── 保障表 ── */
.panel--guarantee {
  padding-bottom: 64px;
}

.guarantee-table {
  max-width: 900px;
  margin: 0 auto;
}

.guarantee-rows {
  position: relative;
}

/* 品牌列用一整条浅粉带贯穿，和参考站对比表的高亮列一致 */
.guarantee-band {
  position: absolute;
  top: -28px;
  bottom: 0;
  right: 144px;
  width: 132px;
  border-radius: 18px;
  background: var(--brand);
  z-index: 1;
}

.band-label {
  position: absolute;
  top: 12px;
  left: 0;
  right: 0;
  text-align: center;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.12em;
  color: #fff;
}

.guarantee-head,
.guarantee-row {
  display: grid;
  grid-template-columns: 1fr 132px 132px;
  align-items: center;
  gap: 12px;
}

.guarantee-head {
  padding-bottom: 6px;
}

.guarantee-col {
  text-align: center;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.1em;
  text-transform: uppercase;
  color: var(--subtle);
}

.guarantee-col--brand {
  color: var(--brand);
}

.guarantee-row {
  position: relative;
  padding-block: 15px;
  border-top: 1px solid var(--line);
}

.guarantee-copy {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.guarantee-copy strong {
  font-size: 15px;
  font-weight: 800;
  color: var(--ink);
}

.guarantee-copy span {
  font-size: 13px;
  color: var(--muted);
}

.guarantee-cell {
  display: flex;
  justify-content: center;
}

.guarantee-cell--brand {
  position: relative;
  z-index: 2;
  padding-block: 6px;
}

.mark {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
}

.mark--yes {
  background: #fff;
  color: var(--brand);
}

.mark--no {
  background: transparent;
  color: #333333;
}

/* ── 底部转化 ── */
.closing {
  margin-top: 72px;
}

.closing-inner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 32px;
  padding: 44px 48px;
  border-radius: var(--radius-block);
  background: linear-gradient(120deg, #2a2a2f 0%, #17171a 60%, #0d0d10 100%);
  color: #fff;
}

.closing-copy h2 {
  margin: 0 0 8px;
  font-family: var(--font-display);
  font-size: clamp(24px, 2.4vw, 32px);
  font-weight: 900;
  letter-spacing: -0.03em;
}

.closing-copy p {
  margin: 0;
  font-size: 14px;
  line-height: 1.6;
  color: rgba(255, 255, 255, 0.72);
  max-width: 520px;
}

.closing-actions {
  display: flex;
  flex-direction: column;
  gap: 10px;
  flex: none;
  min-width: 220px;
}

.pill--white {
  background: #fff;
  color: var(--ink-strong);
}

.pill--white:hover {
  background: #ededed;
}

/* ── 响应式 ── */
@media (max-width: 1180px) {
  .hero {
    padding-top: 56px;
  }

  .promo-section {
    margin-top: 44px;
  }

  .hero-rail-wrap {
    margin-top: 56px;
  }

  .rail-arrow {
    width: 36px;
    height: 36px;
  }

  .cat-card {
    flex-basis: 228px;
    height: 226px;
  }

  .promo-card {
    flex-basis: calc((100% - 18px) / 2);
    min-height: 268px;
    padding: 28px;
  }

  .promo-copy strong {
    font-size: 23px;
  }

  .step-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .scene-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .spot-row {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}

@media (max-width: 860px) {
  .hero-title {
    font-size: clamp(30px, 7.4vw, 44px);
    letter-spacing: -0.04em;
  }

  .hero-sub {
    max-width: 330px;
    font-size: 16px;
    line-height: 1.6;
    padding-inline: 4px;
  }

  .cat-card {
    flex-basis: 208px;
    height: 208px;
    padding: 0 16px 18px;
  }

  .cat-art {
    top: -8px;
    bottom: 50px;
    left: 0;
    right: 0;
  }

  .cat-card:hover .cat-art,
.cat-card:focus-visible .cat-art {
  transform: translateY(-8px);
}

.cat-art img {
    transform: scale(1.04);
  }

  .rail-page {
    display: none;
  }

  .cat-rail.is-more,
  .goods-rail.is-more {
    mask-image: none;
  }

  .cat-copy strong {
    font-size: 16px;
  }

  .stat-value {
    font-size: 24px;
  }

  .stat-unit {
    font-size: 13px;
  }

  .stat-label {
    font-size: 12px;
  }

  .rail-title,
  .section-title {
    font-size: 24px;
  }

  .goods-rail-item {
    flex-basis: 218px;
  }

  .panel {
    padding: 40px 22px;
    margin-top: 56px;
  }

  .closing-inner {
    flex-direction: column;
    align-items: flex-start;
    padding: 30px 24px;
  }

  .closing-actions {
    flex-direction: row;
    width: 100%;
  }

  .closing-actions .pill {
    flex: 1;
  }

  .guarantee-head,
  .guarantee-row {
    grid-template-columns: 1fr 84px 84px;
  }

  .guarantee-band {
    right: 96px;
    width: 84px;
  }
}

@media (max-width: 560px) {
  .stats {
    padding-block: 18px;
  }

  .cat-card {
    flex-basis: 176px;
    height: 196px;
  }

  .promo-copy {
    max-width: 100%;
  }

  .promo-card {
    flex-basis: min(520px, 88%);
    min-height: 236px;
    padding-right: 56px;
  }

  .promo-art {
    opacity: 0.3;
    width: 52%;
    right: -2%;
  }

  .promo-copy strong {
    font-size: 20px;
  }

  .promo-body {
    font-size: 13px;
  }

  .step-grid {
    grid-template-columns: 1fr;
  }

  .step-card {
    padding: 18px 18px 20px;
  }

  .step-icon {
    width: 72px;
    height: 72px;
  }

  .step-index {
    margin: 12px 0 4px;
  }

  .scene-tile {
    padding: 16px 16px 14px;
  }

  .scene-count {
    margin-top: 8px;
  }

  .spot-row {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .guarantee-copy span {
    display: none;
  }

  .guarantee-copy strong {
    font-size: 14px;
  }
}
</style>
