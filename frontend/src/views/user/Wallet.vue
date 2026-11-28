<script setup>
import {ref,onMounted} from 'vue'
import request from '@/api/request'
import {useUserStore} from '@/stores/user'
import {WALLET_TYPE_META} from '@/utils/constants'
import {ElMessage,ElMessageBox} from 'element-plus'
const wallet=ref({}),rows=ref([]),total=ref(0),page=ref(1),amount=ref(100),busy=ref(false),user=useUserStore()
async function load(){try{wallet.value=await request.get('/wallet');const v=await request.get('/wallet/transactions',{params:{page:page.value,size:10}});rows.value=v.list;total.value=v.total;await user.fetchMe()}catch{}}
async function charge(){try{await ElMessageBox.confirm(`模拟充值 ¥${amount.value}，不涉及真实支付。`,'演示充值');busy.value=true;await request.post('/wallet/recharge',null,{params:{amount:amount.value}});ElMessage.success('模拟充值成功');await load()}catch{}finally{busy.value=false}}
onMounted(load)
</script>
<template><h1>我的钱包</h1><el-alert title="课程演示钱包：所有余额均为模拟资金，不涉及真实支付。" type="info" :closable="false"/><div class="stats-grid section-gap"><el-card v-for="(label,key) in {balance:'可用余额',frozenBalance:'冻结押金',totalAssets:'总资产'}" :key="key"><p class="muted">{{ label }}</p><h2>¥{{ Number(wallet[key]||0).toFixed(2) }}</h2></el-card></div><el-card class="section-gap"><div class="toolbar"><el-input-number v-model="amount" :min="0.01" :max="100000" :precision="2"/><el-button type="primary" :loading="busy" @click="charge">模拟充值</el-button></div><h2>交易流水</h2><el-table :data="rows"><el-table-column prop="createdAt" label="时间" min-width="180"/><el-table-column label="类型"><template #default="{row}">{{ WALLET_TYPE_META[row.type]||row.type }}</template></el-table-column><el-table-column prop="amount" label="变动金额"/><el-table-column prop="balanceAfter" label="可用余额"/><el-table-column prop="remark" label="说明" min-width="150"/></el-table><el-pagination v-model:current-page="page" :page-size="10" :total="total" layout="prev,pager,next,total" @current-change="load"/></el-card></template>
