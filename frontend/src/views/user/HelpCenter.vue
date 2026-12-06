<script setup>
import { computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { useAuthModalStore } from '@/stores/authModal'
import { HELP_GROUPS, HELP_TOPICS, DEFAULT_HELP_TOPIC } from '@/utils/helpContent'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const authModal = useAuthModalStore()

const topicKey = computed(() => {
  const raw = String(route.params.topic || DEFAULT_HELP_TOPIC)
  return HELP_TOPICS[raw] ? raw : DEFAULT_HELP_TOPIC
})

const current = computed(() => HELP_TOPICS[topicKey.value])

const navGroups = computed(() =>
  HELP_GROUPS.map((g) => ({
    ...g,
    items: g.topics.map((key) => HELP_TOPICS[key]).filter(Boolean)
  }))
)

const flatKeys = HELP_GROUPS.flatMap((g) => g.topics)
const prevTopic = computed(() => {
  const idx = flatKeys.indexOf(topicKey.value)
  return idx > 0 ? HELP_TOPICS[flatKeys[idx - 1]] : null
})
const nextTopic = computed(() => {
  const idx = flatKeys.indexOf(topicKey.value)
  return idx >= 0 && idx < flatKeys.length - 1 ? HELP_TOPICS[flatKeys[idx + 1]] : null
})

watch(
  current,
  (val) => {
    if (val?.title) {
      document.title = `${val.title} - 租租侠`
    }
  },
  { immediate: true }
)

function goTopic(key) {
  if (key === topicKey.value) return
  router.push(`/help/${key}`)
}

function handleAction(action) {
  if (action.to === '__MY_CREDIT__') {
    if (userStore.isLogin && userStore.userInfo?.id) {
      router.push(`/credit/${userStore.userInfo.id}`)
    } else {
      authModal.open({ reason: '请先登录后查看您的个人主页', redirect: '/profile' })
    }
    return
  }
  router.push(action.to)
}
</script>

<template>
  <div class="help-page">
    <nav class="help-breadcrumb" aria-label="面包屑导航">
      <router-link to="/">首页</router-link>
      <span>/</span>
      <span>{{ current.group }}</span>
      <span>/</span>
      <strong>{{ current.title }}</strong>
    </nav>

    <div class="help-layout">
      <!-- 左侧目录导航（移动端折叠为横向胶囊条） -->
      <aside class="help-sidebar" aria-label="帮助中心目录">
        <div v-for="group in navGroups" :key="group.key" class="help-nav-group">
          <p class="help-nav-title">{{ group.title }}</p>
          <ul class="help-nav-list">
            <li v-for="item in group.items" :key="item.key">
              <button
                type="button"
                class="help-nav-item"
                :class="{ 'is-active': item.key === topicKey }"
                :aria-current="item.key === topicKey ? 'page' : undefined"
                @click="goTopic(item.key)"
              >
                <span>{{ item.title }}</span>
                <el-icon :size="12" class="help-nav-arrow"><ArrowRight /></el-icon>
              </button>
            </li>
          </ul>
        </div>
      </aside>

      <!-- 右侧正文内容 -->
      <article class="help-article">
        <header class="help-hero">
          <span class="help-eyebrow">{{ current.group }}</span>
          <h1>{{ current.title }}</h1>
          <p class="help-subtitle">{{ current.subtitle }}</p>
        </header>

        <!-- 指标/等级卡片组 -->
        <div v-if="current.highlights?.length" class="help-highlights">
          <div
            v-for="card in current.highlights"
            :key="card.label"
            class="highlight-card"
            :class="card.tone ? `is-${card.tone}` : ''"
          >
            <p class="highlight-label">{{ card.label }}</p>
            <p class="highlight-value">{{ card.value }}</p>
            <p class="highlight-desc">{{ card.desc }}</p>
          </div>
        </div>

        <!-- 正文分节 -->
        <section
          v-for="sec in current.sections"
          :key="sec.heading"
          class="help-section"
        >
          <h2>{{ sec.heading }}</h2>

          <!-- 段落 -->
          <p v-for="(para, idx) in sec.paragraphs || []" :key="idx" class="help-para">
            {{ para }}
          </p>

          <!-- 步骤卡 -->
          <ol v-if="sec.steps?.length" class="help-steps">
            <li v-for="st in sec.steps" :key="st.step" class="help-step">
              <span class="step-num">{{ st.step }}</span>
              <div class="step-body">
                <h3>{{ st.title }}</h3>
                <p>{{ st.desc }}</p>
              </div>
            </li>
          </ol>

          <!-- 要点列表 -->
          <ul v-if="sec.list?.length" class="help-list">
            <li v-for="row in sec.list" :key="row.title" class="help-list-item">
              <strong>{{ row.title }}</strong>
              <p>{{ row.desc }}</p>
            </li>
          </ul>

          <!-- 规则表 -->
          <div v-if="sec.table" class="help-table-wrap">
            <table class="help-table">
              <thead>
                <tr>
                  <th v-for="h in sec.table.headers" :key="h">{{ h }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(row, rIdx) in sec.table.rows" :key="rIdx">
                  <td v-for="(cell, cIdx) in row" :key="cIdx" :class="{ 'is-emphasis': cIdx === 1 }">
                    {{ cell }}
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <!-- 提醒框 -->
          <div
            v-if="sec.notice"
            class="help-notice"
            :class="sec.notice.type === 'warning' ? 'is-warning' : 'is-info'"
          >
            <strong>{{ sec.notice.title }}</strong>
            <p>{{ sec.notice.body }}</p>
          </div>
        </section>

        <!-- 底部快捷操作 -->
        <div v-if="current.actions?.length" class="help-actions">
          <button
            v-for="act in current.actions"
            :key="act.label"
            type="button"
            class="pill pill--sm"
            :class="act.primary ? 'pill--brand' : 'pill--ghost'"
            @click="handleAction(act)"
          >
            {{ act.label }}
          </button>
        </div>

        <!-- 上一篇 / 下一篇 -->
        <nav class="help-pager" aria-label="主题切换">
          <button
            v-if="prevTopic"
            type="button"
            class="pager-btn"
            @click="goTopic(prevTopic.key)"
          >
            <span class="pager-dir">← 上一篇</span>
            <strong>{{ prevTopic.title }}</strong>
          </button>
          <span v-else />
          <button
            v-if="nextTopic"
            type="button"
            class="pager-btn pager-btn--next"
            @click="goTopic(nextTopic.key)"
          >
            <span class="pager-dir">下一篇 →</span>
            <strong>{{ nextTopic.title }}</strong>
          </button>
        </nav>
      </article>
    </div>
  </div>
</template>

<style scoped>
.help-page {
  padding-bottom: 48px;
}

.help-breadcrumb {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: var(--subtle, #8f8f8f);
  margin: 4px 0 22px;
}

.help-breadcrumb a {
  color: var(--muted, #6b6b6b);
}

.help-breadcrumb a:hover {
  color: var(--brand, #fe1251);
}

.help-breadcrumb strong {
  color: var(--ink, #333);
  font-weight: 600;
}

.help-layout {
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr);
  gap: 32px;
  align-items: start;
}

/* ── 左侧导航 ── */
.help-sidebar {
  position: sticky;
  top: 108px;
  background: #fff;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: var(--radius-card, 16px);
  padding: 18px 14px;
}

.help-nav-group + .help-nav-group {
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid var(--line, #f1f1f1);
}

.help-nav-title {
  margin: 0 0 8px;
  padding: 0 10px;
  font-size: 11.5px;
  font-weight: 700;
  letter-spacing: 0.06em;
  color: var(--subtle, #8f8f8f);
}

.help-nav-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.help-nav-item {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 9px 12px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: var(--ink, #333);
  font: inherit;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.help-nav-item:hover {
  background: var(--surface, #f7f7f7);
}

.help-nav-item.is-active {
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
  font-weight: 700;
}

.help-nav-arrow {
  opacity: 0;
  transition: opacity 0.15s ease;
}

.help-nav-item:hover .help-nav-arrow,
.help-nav-item.is-active .help-nav-arrow {
  opacity: 1;
}

/* ── 右侧正文 ── */
.help-article {
  background: #fff;
  border: 1.5px solid var(--line, #f1f1f1);
  border-radius: var(--radius-block, 24px);
  padding: 36px 40px;
}

.help-hero {
  padding-bottom: 24px;
  border-bottom: 1px solid var(--line, #f1f1f1);
}

.help-eyebrow {
  display: inline-block;
  padding: 3px 11px;
  border-radius: 999px;
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
  font-size: 12px;
  font-weight: 700;
  margin-bottom: 12px;
}

.help-hero h1 {
  margin: 0 0 10px;
  font-family: var(--font-display);
  font-size: 32px;
  font-weight: 800;
  letter-spacing: -0.02em;
  color: var(--ink-strong, #1d1d1d);
}

.help-subtitle {
  margin: 0;
  font-size: 15px;
  line-height: 1.7;
  color: var(--muted, #6b6b6b);
}

/* ── 指标/等级卡片 ── */
.help-highlights {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 14px;
  margin-top: 26px;
}

.highlight-card {
  padding: 16px 18px;
  border-radius: 14px;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line, #f1f1f1);
}

.highlight-card.is-success {
  background: #f0faf4;
  border-color: #cdebd9;
}

.highlight-card.is-primary {
  background: var(--brand-soft, #fff0f4);
  border-color: var(--brand-line, #ffd3de);
}

.highlight-card.is-warning {
  background: #fff9ec;
  border-color: #f6e0b5;
}

.highlight-card.is-danger {
  background: #fff2f2;
  border-color: #f8cece;
}

.highlight-label {
  margin: 0 0 6px;
  font-size: 12px;
  font-weight: 700;
  color: var(--muted, #6b6b6b);
}

.highlight-value {
  margin: 0 0 6px;
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: 800;
  color: var(--ink-strong, #1d1d1d);
  font-variant-numeric: tabular-nums;
}

.highlight-card.is-primary .highlight-value {
  color: var(--brand, #fe1251);
}

.highlight-card.is-success .highlight-value {
  color: #1f8b4c;
}

.highlight-card.is-warning .highlight-value {
  color: #b86b00;
}

.highlight-card.is-danger .highlight-value {
  color: #d03050;
}

.highlight-desc {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.55;
  color: var(--muted, #6b6b6b);
}

/* ── 正文分节 ── */
.help-section {
  margin-top: 30px;
}

.help-section h2 {
  margin: 0 0 14px;
  font-size: 18px;
  font-weight: 800;
  color: var(--ink-strong, #1d1d1d);
  letter-spacing: -0.01em;
}

.help-para {
  margin: 0 0 12px;
  font-size: 14.5px;
  line-height: 1.85;
  color: var(--muted, #545454);
}

/* ── 步骤流 ── */
.help-steps {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.help-step {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 16px 18px;
  border-radius: 14px;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line, #f1f1f1);
}

.step-num {
  flex: none;
  display: inline-grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
  font-family: var(--font-display);
  font-size: 13px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
}

.step-body h3 {
  margin: 0 0 4px;
  font-size: 15px;
  font-weight: 700;
  color: var(--ink, #333);
}

.step-body p {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--muted, #6b6b6b);
}

/* ── 要点列表 ── */
.help-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.help-list-item {
  padding: 15px 18px;
  border-radius: 14px;
  background: var(--surface-2, #fbfbfb);
  border: 1px solid var(--line, #f1f1f1);
}

.help-list-item strong {
  display: block;
  margin-bottom: 5px;
  font-size: 14.5px;
  font-weight: 700;
  color: var(--ink, #333);
}

.help-list-item p {
  margin: 0;
  font-size: 13px;
  line-height: 1.65;
  color: var(--muted, #6b6b6b);
}

/* ── 规则表 ── */
.help-table-wrap {
  overflow-x: auto;
  border: 1px solid var(--line, #f1f1f1);
  border-radius: 14px;
}

.help-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13.5px;
}

.help-table th,
.help-table td {
  padding: 12px 16px;
  text-align: left;
  border-bottom: 1px solid var(--line, #f1f1f1);
}

.help-table thead th {
  background: var(--surface, #f7f7f7);
  font-size: 12.5px;
  font-weight: 700;
  color: var(--ink, #333);
}

.help-table tbody tr:last-child td {
  border-bottom: 0;
}

.help-table td {
  color: var(--muted, #545454);
  line-height: 1.6;
}

.help-table td.is-emphasis {
  font-weight: 700;
  color: var(--brand, #fe1251);
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

/* ── 提醒框 ── */
.help-notice {
  padding: 16px 20px;
  border-radius: 14px;
  border: 1px solid transparent;
}

.help-notice.is-warning {
  background: #fff8ec;
  border-color: #f6dfb2;
  color: #8f5400;
}

.help-notice.is-info {
  background: #f2f7ff;
  border-color: #d2e4ff;
  color: #1f4f99;
}

.help-notice strong {
  display: block;
  margin-bottom: 4px;
  font-size: 14.5px;
}

.help-notice p {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.7;
  opacity: 0.92;
}

/* ── 快捷操作 ── */
.help-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 32px;
  padding-top: 24px;
  border-top: 1px solid var(--line, #f1f1f1);
}

/* ── 上/下一篇 ── */
.help-pager {
  display: flex;
  justify-content: space-between;
  gap: 14px;
  margin-top: 24px;
  padding-top: 20px;
  border-top: 1px solid var(--line, #f1f1f1);
}

.pager-btn {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 3px;
  padding: 10px 14px;
  border: 1px solid var(--line, #f1f1f1);
  border-radius: 12px;
  background: #fff;
  cursor: pointer;
  font: inherit;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.pager-btn--next {
  align-items: flex-end;
  margin-left: auto;
}

.pager-btn:hover {
  border-color: var(--brand-line, #ffd3de);
  background: var(--brand-soft, #fff0f4);
}

.pager-dir {
  font-size: 11.5px;
  color: var(--subtle, #8f8f8f);
}

.pager-btn strong {
  font-size: 14px;
  color: var(--ink, #333);
}

.pager-btn:hover strong {
  color: var(--brand, #fe1251);
}

@media (max-width: 900px) {
  .help-layout {
    grid-template-columns: minmax(0, 1fr);
    gap: 18px;
  }

  .help-sidebar {
    position: static;
    display: flex;
    gap: 16px;
    overflow-x: auto;
    padding: 12px 14px;
  }

  .help-nav-group + .help-nav-group {
    margin-top: 0;
    padding-top: 0;
    border-top: 0;
    padding-left: 14px;
    border-left: 1px solid var(--line, #f1f1f1);
  }

  .help-nav-list {
    flex-direction: row;
    gap: 6px;
  }

  .help-nav-item {
    width: auto;
    white-space: nowrap;
    padding: 6px 12px;
    font-size: 13px;
  }

  .help-nav-arrow {
    display: none;
  }

  .help-article {
    padding: 24px 20px;
  }

  .help-list {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
