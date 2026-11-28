<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import request from '@/api/request'
import ItemCard from '@/components/ItemCard.vue'
import { useRail } from '@/composables/useRail'
import { categoryStyle, categoryArt, lowestDailyPrice } from '@/utils/storefront'

const router = useRouter()

const categories = ref([])
const allItems = ref([])
const hot = ref([])
const latest = ref([])
const busy = ref(true)
const error = ref('')

const {
  el: catEl,
  canPrev: catCanPrev,
  canNext: catCanNext,
  prev: catPrev,
  next: catNext
} = useRail(0.9)

const {
  canPrev: hotCanPrev,
  canNext: hotCanNext,
  prev: hotPrev,
  next: hotNext,
  el: hotEl,
  onKeydown: hotKeydown
} = useRail(0.86)

const {
  canPrev: latestCanPrev,
  canNext: latestCanNext,
  prev: latestPrev,
  next: latestNext,
  el: latestEl,
  onKeydown: latestKeydown
} = useRail(0.86)

const scenes = [
  { label: '毕业季拍摄', keyword: '相机', hint: '机身 · 镜头 · 稳定器' },
  { label: '邛海露营', keyword: '帐篷', hint: '帐篷 · 睡袋 · 桌椅' },
  { label: '宿舍健身', keyword: '哑铃', hint: '哑铃 · 单车 · 球拍' },
  { label: '周末观影', keyword: '投影仪', hint: '投影 · 音箱 · 幕布' }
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

const sceneCount = (keyword) =>
  allItems.value.filter(
    (i) => i.title.includes(keyword) || (i.categoryName || '').includes(keyword) || (i.description || '').includes(keyword)
  ).length

const lowestPrice = computed(() => {
  const prices = allItems.value.map((i) => Number(i.dailyPrice)).filter((n) => Number.isFinite(n))
  return prices.length ? Math.min(...prices) : null
})

const stats = computed(() => [
  { value: allItems.value.length || 24, unit: '件', label: '在租好物' },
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
      wide: !!style.wide,
      scale: style.scale || null,
      dark: style.ink === '#ffffff',
      min: min === null ? null : Math.round(min),
      count
    }
  })
)

const promos = [
  {
    tone: 'dark',
    title: '把闲置挂出去，让它自己挣租金',
    body: '拍照、定价、等确认。租期与押金由你定，确认后才算开始。',
    cta: '去发布',
    to: '/publish',
    art: ['ski']
  },
  {
    tone: 'brand',
    title: '押金只冻结，验收后自动退回',
    body: '下单只冻结押金，出租人验收通过后原额退回钱包余额；有争议由平台从押金中划扣。',
    cta: '去挑好物',
    to: '/orders',
    art: ['piano']
  },
  {
    tone: 'light',
    title: '每完成一单，信用分跟着走',
    body: '4～5 星加 1 分，1～2 星减 1 分。信用档案对所有出租人可见。',
    cta: '看看我的信用',
    to: '/credit/1',
    art: ['pocket']
  }
]

const artwork = import.meta.glob('../../assets/goods/*.webp', { eager: true, import: 'default' })
const artUrl = (name) => artwork[`../../assets/goods/${name}.webp`] || null

const steps = [
  { icon: 'Search', title: '挑到合适的那件', body: '按品类浏览或直接搜索，价格、押金、取件点一眼看清。' },
  { icon: 'Tickets', title: '选好日期再提交', body: '选起止日期提交申请，租金进入托管，出租人确认后生效。' },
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
    request.get('/items', { params: { sort: 'hot', size: 8 } }),
    request.get('/items', { params: { sort: 'latest', size: 8 } })
  ])
  const [cats, all, hotRes, latestRes] = results
  if (cats.status === 'fulfilled') categories.value = cats.value
  if (all.status === 'fulfilled') allItems.value = all.value.list
  if (hotRes.status === 'fulfilled') hot.value = hotRes.value.list
  if (latestRes.status === 'fulfilled') latest.value = latestRes.value.list
  const failed = results.find((r) => r.status === 'rejected')
  if (failed) error.value = '内容没能加载出来，后端服务可能没启动。启动后点这里重试。'
  busy.value = false
}

const goCategory = (id) => router.push({ path: '/items', query: { categoryId: id } })
const goKeyword = (keyword) => router.push({ path: '/items', query: { keyword } })

onMounted(load)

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
        <p class="hero-sub">相机、帐篷、投影仪、乐器 —— 同城自提，用完即还。</p>
      </div>

      <div class="shell hero-rail-wrap">
        <p v-if="busy" class="rail-note">正在取货…</p>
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
                :style="cat.scale ? { transform: `scale(${cat.scale})` } : null"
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
      @click="load()"
    />

    <!-- ③ 三块推广 -->
    <section class="shell promo-section" aria-label="平台服务">
      <div class="promo-rail">
        <router-link
          v-for="promo in promos"
          :key="promo.title"
          :to="promo.to"
          class="promo-card"
          :class="'is-' + promo.tone"
        >
          <span class="promo-copy">
            <strong>{{ promo.title }}</strong>
            <span class="promo-body">{{ promo.body }}</span>
          </span>
          <span class="promo-arrow" aria-hidden="true">
            <el-icon :size="16"><ArrowRight /></el-icon>
          </span>
          <span class="promo-art" aria-hidden="true">
            <img :src="artUrl(promo.art[0])" alt="" loading="lazy" />
          </span>
        </router-link>
      </div>
    </section>

    <!-- ④ 热租榜 -->
    <section class="shell rail-section">
      <header class="rail-head">
        <router-link class="rail-title" :to="{ path: '/items', query: { sort: 'hot' } }">
          热租榜
          <el-icon :size="16"><ArrowRight /></el-icon>
        </router-link>
        <div class="rail-arrows">
          <button
            type="button"
            class="rail-arrow"
            :disabled="!hotCanPrev"
            aria-label="上一组"
            @click="hotPrev"
          >
            <el-icon :size="24"><ArrowLeft /></el-icon>
          </button>
          <button
            type="button"
            class="rail-arrow"
            :disabled="!hotCanNext"
            aria-label="下一组"
            @click="hotNext"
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
        ref="hotEl"
        class="goods-rail"
        :class="{ 'is-more': hotCanNext }"
        tabindex="0"
        role="group"
        aria-label="热租榜，可左右滚动"
        @keydown="hotKeydown"
      >
        <ItemCard v-for="item in hot" :key="item.id" :item="item" class="goods-rail-item" />
      </div>
      <p v-if="!busy && !hot.length" class="rail-note">热租榜还在攒，先去看看刚上架的闲置。</p>
    </section>

    <!-- ⑤ 刚上架 -->
    <section class="shell rail-section">
      <header class="rail-head">
        <router-link class="rail-title" :to="{ path: '/items', query: { sort: 'latest' } }">
          刚上架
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
        aria-label="刚上架，可左右滚动"
        @keydown="latestKeydown"
      >
        <ItemCard v-for="item in latest" :key="item.id" :item="item" class="goods-rail-item" />
      </div>
      <p v-if="!busy && !latest.length" class="rail-note">暂时没有新上架，换个品类逛逛。</p>
    </section>

    <!-- ⑥ 按用途找 -->
    <section class="shell scene-section" aria-labelledby="scene-title">
      <h2 id="scene-title" class="section-title">按用途找</h2>
      <div class="scene-grid">
        <button
          v-for="scene in scenes"
          :key="scene.keyword"
          type="button"
          class="scene-tile"
          @click="goKeyword(scene.keyword)"
        >
          <span class="scene-label">{{ scene.label }}</span>
          <span class="scene-hint">{{ scene.hint }}</span>
          <span class="scene-count">{{ sceneCount(scene.keyword) }} 件在租</span>
        </button>
      </div>
    </section>

    <!-- ⑥-2 取件点 -->
    <section v-if="pickupSpots.length" class="shell spot-section" aria-labelledby="spot-title">
      <div class="section-head">
        <h2 id="spot-title" class="section-title">取件点</h2>
        <router-link class="section-more" to="/items">
          全部取件点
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
          <span class="spot-name">{{ spot.name }}</span>
          <span class="spot-count">{{ spot.count }} 件可租</span>
        </router-link>
      </div>
    </section>

    <!-- ⑦ 怎么租 -->
    <section class="shell">
      <div class="panel">
      <div class="panel-head">
        <p class="eyebrow-lead">怎么租</p>
        <h2 class="panel-title">四步，就能用上。</h2>
        <p class="panel-sub">选好物、选日期、当面取件、归还退押。没有会员费，没有分期。</p>
      </div>
      <div class="step-grid">
        <article v-for="(step, i) in steps" :key="step.title" class="step-card">
          <span class="step-icon">
            <span class="step-pulse" aria-hidden="true" />
            <svg class="step-orbit" viewBox="0 0 96 96" aria-hidden="true">
              <circle class="orbit-track" cx="48" cy="48" r="43" />
              <circle class="orbit-dot" cx="48" cy="5" r="3.4" />
            </svg>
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
    <section class="shell">
      <div class="panel panel--guarantee">
      <div class="panel-head">
        <p class="eyebrow-lead">保障</p>
        <h2 class="panel-title">押金有托管，纠纷有出口。</h2>
        <p class="panel-sub">同样是借东西，走平台和私下转账，差别在这五件事上。</p>
      </div>

      <div class="guarantee-table" role="table" aria-label="平台保障对比">
        <div class="guarantee-head" role="row">
          <span role="columnheader" />
          <span class="guarantee-col guarantee-col--brand" role="columnheader" />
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
          <h2>准备好租下第一件了吗？</h2>
          <p>从一天到一个月，按你需要的时长租。归还确认后押金退回钱包余额。</p>
        </div>
        <div class="closing-actions">
          <router-link class="pill pill--brand" to="/items">挑好物下单</router-link>
          <router-link class="pill pill--white" to="/favorites">看看我的收藏</router-link>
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
  padding-top: 65px;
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
  transition: transform 0.45s cubic-bezier(0.22, 0.61, 0.36, 1);
}

.cat-card:hover .cat-art img,
.cat-card:focus-visible .cat-card:hover .cat-art,
.cat-card:focus-visible .cat-art {
  transform: translateY(-8px);
}

.cat-art img {
  transform: scale(1.05) translateY(-2px);
}

.cat-copy {
  position: relative;
  z-index: 1;
  min-height: 68px;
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
  margin-top: 58px;
}

.promo-rail {
  display: flex;
  gap: 18px;
  overflow-x: auto;
  scrollbar-width: none;
  padding-bottom: 4px;
}

.promo-rail::-webkit-scrollbar {
  height: 0;
}

.promo-card {
  position: relative;
  flex: 0 0 calc((100% - 18px) / 2);
  min-height: 296px;
  padding: 34px 36px;
  border-radius: var(--radius-block);
  overflow: hidden;
  display: flex;
  color: #fff;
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

.promo-copy {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-width: 62%;
}

.promo-copy strong {
  font-family: var(--font-display);
  font-size: 25px;
  font-weight: 900;
  line-height: 1.28;
  letter-spacing: -0.035em;
}

.promo-body {
  font-size: 14px;
  line-height: 1.6;
  opacity: 0.86;
  max-width: 300px;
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
  right: 5%;
  bottom: -4%;
  width: 40%;
  height: 86%;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  pointer-events: none;
}

.promo-art img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
  transform: rotate(-5deg);
  filter: drop-shadow(0 22px 30px rgba(0, 0, 0, 0.28));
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

  .guarantee-copy span {
    display: none;
  }

  .guarantee-copy strong {
    font-size: 14px;
  }
}
</style>
