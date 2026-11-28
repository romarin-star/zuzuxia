<script setup>
import {ref,watch} from 'vue'
import {useRoute} from 'vue-router'
import request from '@/api/request'
const route=useRoute(),credit=ref({}),rows=ref([]),page=ref(1),total=ref(0)
async function load(){try{credit.value=await request.get('/user/'+route.params.id+'/credit');const v=await request.get('/reviews/user/'+route.params.id,{params:{page:page.value,size:10}});rows.value=v.list;total.value=v.total}catch{}}
watch(()=>route.params.id,load,{immediate:true})
</script>
<template><h1>{{ credit.nickname }}的信用档案</h1><div class="stats-grid"><el-card><p>信用分</p><h2>{{ credit.creditScore }}</h2></el-card><el-card><p>完成订单</p><h2>{{ credit.completedOrders }}</h2></el-card><el-card><p>平均评分</p><h2>{{ Number(credit.averageScore||0).toFixed(1) }} / 5</h2></el-card></div><el-card class="section-gap"><h2>收到的评价</h2><el-empty v-if="!rows.length" description="暂无评价"/><div v-for="r in rows" :key="r.id"><p>{{ r.reviewerNickname }} · {{ r.score }} 分 · {{ r.createdAt }}</p><p>{{ r.content||'未填写内容' }}</p><el-divider/></div><el-pagination v-model:current-page="page" :total="total" :page-size="10" layout="prev,pager,next" @current-change="load"/></el-card></template>
