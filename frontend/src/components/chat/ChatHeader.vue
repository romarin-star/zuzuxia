<script setup>
import { computed } from 'vue'
import { avatarUrl } from '@/utils/constants'

const props = defineProps({
  conversation: { type: Object, default: null },
  connection: { type: String, default: 'online' },
})

const emit = defineEmits(['follow', 'back', 'open-profile'])

const peer = computed(() => props.conversation?.peer || null)
const following = computed(() => !!peer.value?.following)

const scenario = computed(() => {
  const s = props.conversation?.scenario
  if (s === 'preSale') return { cls: 'pre', label: '租前咨询' }
  if (s === 'afterSale') return { cls: 'after', label: '租后服务' }
  return null
})

const subtitle = computed(() => {
  if (props.connection === 'offline') return '连接已断开，重连中…'
  if (props.connection === 'connecting') return '连接中…'
  if (!peer.value) return ''
  return peer.value.shopName || peer.value.signature || '在线'
})
</script>

<template>
  <header class="chat-header">
    <button type="button" class="chat-back" aria-label="返回会话列表" @click="emit('back')">
      <el-icon :size="18"><ArrowLeft /></el-icon>
    </button>
    <template v-if="peer">
      <button
        type="button"
        class="avatar a-md avatar--link"
        :title="`查看 ${peer.name || '对方'} 的主页`"
        :aria-label="`查看 ${peer.name || '对方'} 的主页`"
        @click="peer.id && emit('open-profile', peer.id)"
      >
        <img :src="avatarUrl(peer.avatar)" :alt="peer.name" />
      </button>

      <div class="header-info">
        <div class="header-name">
          <button
            type="button"
            class="header-name-btn"
            :title="`查看 ${peer.name || '对方'} 的主页`"
            @click="peer.id && emit('open-profile', peer.id)"
          >{{ peer.name }}</button>
          <span v-if="scenario" class="scenario-chip" :class="scenario.cls">{{ scenario.label }}</span>
        </div>
        <div class="header-sub">
          <span
            v-if="connection !== 'offline'"
            class="live-dot"
            :style="connection === 'connecting' ? 'background:#f5a524' : ''"
          ></span>
          <span>{{ subtitle }}</span>
        </div>
      </div>

      <div class="header-actions">
        <button
          type="button"
          class="follow-btn"
          :class="{ 'is-following': following }"
          :aria-label="following ? '取消关注' : '关注'"
          @click="emit('follow', peer.id)"
        >
          <template v-if="following">
            <span class="dot-check">
              <el-icon :size="12"><Check /></el-icon>
            </span>
            <span class="label-following">已关注</span>
            <span class="label-unfollow">取消关注</span>
          </template>
          <template v-else>
            <el-icon :size="13"><Plus /></el-icon>
            <span>关注</span>
          </template>
        </button>
      </div>
    </template>
  </header>
</template>
