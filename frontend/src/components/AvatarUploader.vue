<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { removeAvatar, uploadAvatar } from '@/api/user'
import { useUserStore } from '@/stores/user'
import { toSquareImage } from '@/utils/image'
import { avatarUrl } from '@/utils/constants'

/** 头像上传组件：点击头像或按钮选图，成功后直接刷新 store，页面各处头像同步更新 */
defineProps({
  /** 头像直径，单位 px */
  size: { type: Number, default: 96 },
  /** 说明文案，放在弹窗里时可以收窄 */
  hint: { type: String, default: '支持 JPG / PNG / WebP' },
  /** 竖排居中：窄容器（弹窗）里比左右分栏更好看 */
  vertical: { type: Boolean, default: false }
})

const MAX_BYTES = 5 * 1024 * 1024
const TYPES = ['image/png', 'image/jpeg', 'image/webp']

const user = useUserStore()
const inputRef = ref(null)
const busy = ref(false)

const src = computed(() => user.userInfo?.avatar || '')
const displaySrc = computed(() => avatarUrl(src.value))

function pick() {
  if (!busy.value) inputRef.value?.click()
}

async function onChange(event) {
  const picked = event.target.files?.[0]
  // 清空 value，否则连续选同一张图不会再触发 change
  event.target.value = ''
  if (!picked) return

  if (!TYPES.includes(picked.type)) {
    ElMessage.error('只支持 JPG / PNG / WebP 格式的图片')
    return
  }
  if (picked.size > MAX_BYTES) {
    ElMessage.error('图片不能超过 5MB')
    return
  }

  busy.value = true
  try {
    const data = await uploadAvatar(await toSquareImage(picked, 512))
    user.patchUserInfo(data)
    ElMessage.success('头像已更新')
  } catch {
    // 失败提示由请求拦截器统一弹出
  } finally {
    busy.value = false
  }
}

async function onRemove() {
  busy.value = true
  try {
    const data = await removeAvatar()
    // 后端把 null 字段整个省略了，这里显式补空串，否则 store 会留着旧头像
    user.patchUserInfo({ ...data, avatar: '' })
    ElMessage.success('已恢复默认头像')
  } catch {
    // 同上
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="avatar-uploader" :class="{ 'is-vertical': vertical }">
    <button
      type="button"
      class="avatar-stage"
      :style="{ width: size + 'px', height: size + 'px' }"
      :disabled="busy"
      :aria-label="src ? '更换头像' : '上传头像'"
      @click="pick"
    >
      <el-avatar
        :size="size"
        :src="displaySrc"
      />
      <span class="avatar-mask" :class="{ 'is-busy': busy }">
        <el-icon :size="18"><Camera /></el-icon>
        <span>{{ busy ? '上传中' : '更换' }}</span>
      </span>
    </button>

    <input
      ref="inputRef"
      class="avatar-input"
      type="file"
      accept="image/png,image/jpeg,image/webp"
      @change="onChange"
    />

    <div class="avatar-side">
      <div class="avatar-buttons">
        <el-button size="small" :loading="busy" @click="pick">
          {{ src ? '更换头像' : '上传头像' }}
        </el-button>
        <el-button v-if="src" size="small" text type="danger" :disabled="busy" @click="onRemove">
          移除
        </el-button>
      </div>
      <p class="avatar-hint">{{ hint }}</p>
    </div>
  </div>
</template>

<style scoped>
.avatar-uploader {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
}

.avatar-stage {
  position: relative;
  flex: none;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: var(--surface, #f7f7f7);
  cursor: pointer;
  overflow: hidden;
}

.avatar-stage:disabled {
  cursor: progress;
}

/* 未上传时用品牌浅色兜底，避免白字压在灰底上看不清 */
.avatar-stage :deep(.el-avatar) {
  background: var(--brand-soft, #fff0f4);
  color: var(--brand, #fe1251);
  font-weight: 700;
}

.avatar-mask {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  border-radius: 50%;
  background: rgba(0, 0, 0, 0.45);
  color: #fff;
  font-size: 12px;
  font-weight: 600;
  opacity: 0;
  transition: opacity 0.18s ease;
}

.avatar-stage:hover .avatar-mask,
.avatar-stage:focus-visible .avatar-mask,
.avatar-mask.is-busy {
  opacity: 1;
}

.avatar-input {
  display: none;
}

.avatar-buttons {
  display: flex;
  align-items: center;
  gap: 6px;
}

.avatar-hint {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: #8a8a8a;
}

.avatar-uploader.is-vertical {
  flex-direction: column;
  align-items: center;
  gap: 14px;
  text-align: center;
}

.avatar-uploader.is-vertical .avatar-hint {
  max-width: 280px;
  margin-top: 10px;
}

.avatar-uploader.is-vertical .avatar-buttons {
  justify-content: center;
}
</style>
