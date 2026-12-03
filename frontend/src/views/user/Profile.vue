<script setup>
import {reactive,ref,onMounted,computed} from 'vue'
import request from '@/api/request'
import {useUserStore} from '@/stores/user'
import {ElMessage} from 'element-plus'
import {REALNAME_STATUS_META} from '@/utils/constants'
const user=useUserStore(),form=reactive({nickname:'',phone:'',avatar:''}),password=reactive({oldPassword:'',newPassword:''}),busy=ref(false)

// 实名认证
const realname=ref({}),rnForm=reactive({realName:'',idCard:''}),rnBusy=ref(false)
const rnMeta=computed(()=>REALNAME_STATUS_META[realname.value.realnameStatus]||REALNAME_STATUS_META.NONE)
async function loadRealname(){try{Object.assign(realname.value,await request.get('/user/realname'))}catch{}}
async function submitRealname(){
  rnBusy.value=true
  try{
    await request.post('/user/realname',{realName:rnForm.realName,idCard:rnForm.idCard})
    ElMessage.success('已提交，等待管理员审核')
    rnForm.realName='';rnForm.idCard=''
    await loadRealname()
  }catch{}finally{rnBusy.value=false}
}
onMounted(async()=>{
  try{Object.assign(form,await user.fetchMe())}catch{}
  loadRealname()
})
async function save(pwd=false){busy.value=true;try{await request.put(pwd?'/user/password':'/user/profile',pwd?password:form);ElMessage.success('保存成功');if(pwd){password.oldPassword='';password.newPassword=''}else await user.fetchMe()}catch{}finally{busy.value=false}}
</script>
<template>
  <h1>个人中心</h1>
  <div class="detail-grid">
    <el-card>
      <h2>个人资料</h2>
      <el-form label-position="top">
        <el-form-item label="用户名"><el-input :model-value="user.userInfo?.username" disabled/></el-form-item>
        <el-form-item label="昵称"><el-input v-model="form.nickname" maxlength="50"/></el-form-item>
        <el-form-item label="电话"><el-input v-model="form.phone" maxlength="20"/></el-form-item>
        <el-button type="primary" :loading="busy" @click="save(false)">保存资料</el-button>
        <el-button @click="$router.push('/credit/'+user.userInfo.id)">信用档案</el-button>
      </el-form>
    </el-card>

    <el-card>
      <h2>实名认证</h2>
      <p class="muted">通过实名后才能发布物品、发起租借申请。</p>
      <p>
        当前状态：
        <el-tag :type="rnMeta.type" size="small">{{ rnMeta.label }}</el-tag>
        <span v-if="realname.idCardMasked" class="muted"> · 证件号 {{ realname.idCardMasked }}</span>
      </p>
      <el-alert v-if="realname.realnameStatus==='REJECTED'" :title="'驳回原因：'+(realname.realnameReason||'未填写')" type="error" :closable="false" show-icon style="margin-bottom:12px"/>
      <el-alert v-else-if="realname.realnameStatus==='PENDING'" title="资料已提交，等待管理员审核（通常 24 小时内）" type="warning" :closable="false" show-icon style="margin-bottom:12px"/>

      <el-form v-if="realname.realnameStatus!=='PENDING' && realname.realnameStatus!=='APPROVED'" label-position="top">
        <el-form-item label="真实姓名">
          <el-input v-model="rnForm.realName" maxlength="30" placeholder="与证件一致"/>
        </el-form-item>
        <el-form-item label="身份证号">
          <el-input v-model="rnForm.idCard" maxlength="18" placeholder="18 位，仅用于审核，展示时脱敏"/>
        </el-form-item>
        <el-button type="primary" :loading="rnBusy" @click="submitRealname">提交审核</el-button>
      </el-form>
      <p v-else-if="realname.realnameStatus==='APPROVED'" class="muted">已通过实名认证，无需重复提交。</p>
    </el-card>

    <el-card>
      <h2>修改密码</h2>
      <el-form label-position="top">
        <el-form-item label="原密码"><el-input v-model="password.oldPassword" type="password" show-password/></el-form-item>
        <el-form-item label="新密码（6–32 位）"><el-input v-model="password.newPassword" type="password" show-password maxlength="32"/></el-form-item>
        <el-button type="primary" :loading="busy" @click="save(true)">修改密码</el-button>
      </el-form>
    </el-card>
  </div>
</template>
