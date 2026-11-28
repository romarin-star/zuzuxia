<script setup>
import {reactive,ref,onMounted} from 'vue'
import request from '@/api/request'
import {useUserStore} from '@/stores/user'
import {ElMessage} from 'element-plus'
const user=useUserStore(),form=reactive({nickname:'',phone:'',avatar:''}),password=reactive({oldPassword:'',newPassword:''}),busy=ref(false)
onMounted(async()=>{try{Object.assign(form,await user.fetchMe())}catch{}})
async function save(pwd=false){busy.value=true;try{await request.put(pwd?'/user/password':'/user/profile',pwd?password:form);ElMessage.success('保存成功');if(pwd){password.oldPassword='';password.newPassword=''}else await user.fetchMe()}catch{}finally{busy.value=false}}
</script>
<template><h1>个人中心</h1><div class="detail-grid"><el-card><h2>个人资料</h2><el-form label-position="top"><el-form-item label="用户名"><el-input :model-value="user.userInfo?.username" disabled/></el-form-item><el-form-item label="昵称"><el-input v-model="form.nickname" maxlength="50"/></el-form-item><el-form-item label="电话"><el-input v-model="form.phone" maxlength="20"/></el-form-item><el-button type="primary" :loading="busy" @click="save(false)">保存资料</el-button><el-button @click="$router.push('/credit/'+user.userInfo.id)">信用档案</el-button></el-form></el-card><el-card><h2>修改密码</h2><el-form label-position="top"><el-form-item label="原密码"><el-input v-model="password.oldPassword" type="password" show-password/></el-form-item><el-form-item label="新密码（6–32 位）"><el-input v-model="password.newPassword" type="password" show-password maxlength="32"/></el-form-item><el-button type="primary" :loading="busy" @click="save(true)">修改密码</el-button></el-form></el-card></div></template>
