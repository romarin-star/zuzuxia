<script setup>
import { reactive, ref, onMounted, computed, nextTick, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { ElMessage } from 'element-plus'
import { REALNAME_STATUS_META } from '@/utils/constants'
import { updateProfile, updatePassword, getRealname, submitRealname } from '@/api/user'
import AvatarUploader from '@/components/AvatarUploader.vue'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const highlightRealname = ref(false)
const form = reactive({ nickname: '', phone: '' })
const password = reactive({ oldPassword: '', newPassword: '' })
const profileBusy = ref(false)
const pwdBusy = ref(false)

// 实名认证
const realname = ref({})
const rnLoaded = ref(false)
const rnFormRef = ref()
const rnForm = reactive({ realName: '', idCard: '' })
const rnBusy = ref(false)
const rnMeta = computed(() => REALNAME_STATUS_META[realname.value.realnameStatus] || REALNAME_STATUS_META.NONE)
const rnRules = {
  realName: [
    { required: true, message: '请填写真实姓名', trigger: 'blur' },
    {
      validator: (_rule, value, callback) => {
        const len = (value || '').trim().length
        if (len < 2 || len > 30) return callback(new Error('真实姓名长度需为 2–30 位'))
        callback()
      },
      trigger: 'blur'
    }
  ],
  idCard: [
    { required: true, message: '请输入 18 位身份证号', trigger: 'blur' },
    {
      validator: (_rule, value, callback) => {
        const v = (value || '').trim()
        if (!/^\d{17}[\dXx]$/.test(v)) return callback(new Error('身份证号必须为 18 位（前 17 位数字，末位数字或 X）'))
        callback()
      },
      trigger: ['blur', 'change']
    }
  ]
}

async function loadRealname() {
  try {
    realname.value = (await getRealname()) || {}
  } catch {} finally {
    rnLoaded.value = true
  }
}

async function submitRealnameForm() {
  if (rnBusy.value) return
  try {
    await rnFormRef.value.validate()
  } catch {
    return
  }
  rnBusy.value = true
  try {
    await submitRealname({ realName: rnForm.realName.trim(), idCard: rnForm.idCard.trim().toUpperCase() })
    ElMessage.success('已提交，等待管理员审核')
    rnForm.realName = ''
    rnForm.idCard = ''
    rnFormRef.value?.clearValidate()
    await loadRealname()
  } catch {} finally {
    rnBusy.value = false
  }
}

function scrollToRealnameIfNeeded() {
  if (route.hash !== '#realname') return
  nextTick(() => {
    const el = document.getElementById('realname')
    if (el) {
      el.scrollIntoView({ behavior: 'smooth', block: 'center' })
      highlightRealname.value = true
      setTimeout(() => { highlightRealname.value = false }, 1800)
    }
  })
}

watch(() => route.hash, scrollToRealnameIfNeeded)

onMounted(async () => {
  try {
    const me = await user.fetchMe()
    form.nickname = me.nickname || ''
    form.phone = me.phone || ''
  } catch {}
  await loadRealname()
  scrollToRealnameIfNeeded()
})

async function saveProfile() {
  if (profileBusy.value) return
  const nickname = form.nickname.trim()
  const phone = form.phone.trim()
  if (!nickname) return ElMessage.warning('昵称不能为空')
  if (!phone) return ElMessage.warning('请输入手机号')
  if (!/^\d{11}$/.test(phone)) return ElMessage.warning('手机号必须为 11 位数字')
  profileBusy.value = true
  try {
    await updateProfile({ nickname, phone })
    ElMessage.success('保存成功')
    await user.fetchMe()
  } catch {} finally {
    profileBusy.value = false
  }
}

async function savePassword() {
  if (pwdBusy.value) return
  if (!password.oldPassword) return ElMessage.warning('请输入原密码')
  if (password.newPassword.length < 6 || password.newPassword.length > 32) {
    return ElMessage.warning('新密码长度需为 6–32 位')
  }
  pwdBusy.value = true
  try {
    await updatePassword(password)
    ElMessage.success('密码已修改')
    password.oldPassword = ''
    password.newPassword = ''
  } catch {} finally {
    pwdBusy.value = false
  }
}
</script>
<template>
  <div class="page-wrap profile-page">
    <header class="page-head">
      <div>
        <h1>个人中心</h1>
        <p class="page-sub">管理基础资料、实名认证与账号安全设置。</p>
      </div>
      <div v-if="user.userInfo?.id" class="profile-head-actions">
        <el-button @click="$router.push('/wallet')">我的钱包</el-button>
        <el-button type="primary" plain @click="$router.push('/credit/' + user.userInfo.id)">我的主页</el-button>
      </div>
    </header>

    <div class="profile-grid">
      <el-card id="avatar">
        <h2 class="card-section-title">个人资料</h2>
        <AvatarUploader :size="84" />
        <el-divider />
        <el-form label-position="top">
          <el-form-item label="用户名"><el-input :model-value="user.userInfo?.username || ''" disabled /></el-form-item>
          <el-form-item label="昵称" required><el-input v-model="form.nickname" maxlength="50" /></el-form-item>
          <el-form-item label="手机号" required><el-input v-model="form.phone" maxlength="11" placeholder="请输入 11 位手机号" /></el-form-item>
          <div class="profile-form-actions">
            <el-button type="primary" :loading="profileBusy" @click="saveProfile">保存资料</el-button>
          </div>
        </el-form>
      </el-card>

      <div class="profile-side">
        <el-card id="realname" :class="{ 'rn-card-highlight': highlightRealname }">
          <div class="rn-card-head">
            <h2 class="card-section-title">实名认证</h2>
            <el-button
              v-if="user.isAdmin"
              link
              type="primary"
              size="small"
              @click="router.push({ path: '/admin/audits', query: { tab: 'realnames' } })"
            >前往审核用户实名申请 →</el-button>
          </div>
          <p class="muted" style="margin: 0 0 12px">通过实名后即可发布闲置或下单租用物品。</p>
          <el-skeleton v-if="!rnLoaded" :rows="3" animated />
          <template v-else>
            <p class="rn-status-line">
              <span>当前状态：</span>
              <el-tag :type="rnMeta.type" size="small" round>{{ rnMeta.label }}</el-tag>
              <span v-if="realname.idCardMasked" class="muted tabular-nums"> · 证件号 {{ realname.idCardMasked }}</span>
            </p>
            <el-alert v-if="realname.realnameStatus === 'REJECTED'" :title="'驳回原因：' + (realname.realnameReason || '未填写')" type="error" :closable="false" show-icon style="margin-bottom:12px" />
            <el-alert v-else-if="realname.realnameStatus === 'PENDING'" title="资料已提交，等待管理员审核（通常 24 小时内）" type="warning" :closable="false" show-icon style="margin-bottom:12px" />

            <el-form
              v-if="realname.realnameStatus !== 'PENDING' && realname.realnameStatus !== 'APPROVED'"
              ref="rnFormRef"
              :model="rnForm"
              :rules="rnRules"
              label-position="top"
            >
              <el-form-item label="真实姓名" prop="realName">
                <el-input v-model="rnForm.realName" maxlength="30" placeholder="与证件一致" clearable />
              </el-form-item>
              <el-form-item label="身份证号" prop="idCard">
                <el-input
                  v-model="rnForm.idCard"
                  maxlength="18"
                  show-word-limit
                  placeholder="请输入 18 位身份证号，仅用于审核，展示时脱敏"
                  clearable
                />
              </el-form-item>
              <el-button type="primary" :loading="rnBusy" @click="submitRealnameForm">提交审核</el-button>
            </el-form>
            <p v-else-if="realname.realnameStatus === 'APPROVED'" class="muted" style="margin: 8px 0 0">已通过实名认证，无需重复提交。</p>
          </template>
        </el-card>

        <el-card>
          <h2 class="card-section-title">修改密码</h2>
          <el-form label-position="top">
            <el-form-item label="原密码"><el-input v-model="password.oldPassword" type="password" show-password /></el-form-item>
            <el-form-item label="新密码（6–32 位）"><el-input v-model="password.newPassword" type="password" show-password maxlength="32" /></el-form-item>
            <el-button type="primary" :loading="pwdBusy" @click="savePassword">修改密码</el-button>
          </el-form>
        </el-card>
      </div>
    </div>
  </div>
</template>

<style scoped>
.profile-head-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.profile-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}

.profile-side {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.rn-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.rn-card-head .card-section-title {
  margin-bottom: 6px;
}

.rn-card-highlight {
  border-color: var(--brand, #fe1251) !important;
  box-shadow: 0 0 0 3px rgba(254, 18, 81, 0.14) !important;
  transition: box-shadow 0.25s ease, border-color 0.25s ease;
}

.rn-status-line {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin: 0 0 14px;
  font-size: 13.5px;
  color: var(--ink, #333);
}

.profile-form-actions {
  display: flex;
  gap: 10px;
  padding-top: 4px;
}

@media (max-width: 860px) {
  .profile-grid {
    grid-template-columns: 1fr;
  }
}
</style>
