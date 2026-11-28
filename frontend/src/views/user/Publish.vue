<script setup>
import {ref,reactive,onMounted,watch} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {ElMessage,ElMessageBox} from 'element-plus'
import request from '@/api/request'
import {uploadItemImage} from '@/api/item'
import LocationPicker from '@/components/LocationPicker.vue'
const route=useRoute(),router=useRouter(),id=ref(route.query.id),busy=ref(false),categories=ref([]),periods=ref([]),range=ref([]),file=ref(null)
const form=reactive({title:'',categoryId:null,description:'',location:'',address:'',latitude:null,longitude:null,dailyPrice:1,deposit:0,coverImage:''})
async function refresh(){if(id.value){const v=await request.get('/items/'+id.value);Object.assign(form,v);periods.value=v.availablePeriods}}
onMounted(async()=>{try{categories.value=await request.get('/categories');await refresh()}catch{}})
watch(()=>route.query.id,async next=>{
  if(String(next||'')===String(id.value||''))return
  id.value=next;periods.value=[];range.value=[];file.value=null
  Object.assign(form,{title:'',categoryId:null,description:'',location:'',address:'',latitude:null,longitude:null,dailyPrice:1,deposit:0,coverImage:''})
  delete form.images;delete form.availablePeriods
  try{await refresh()}catch{}
})
async function save(){if(!form.title.trim()||!form.categoryId)return ElMessage.warning('请填写标题并选择分类');busy.value=true;try{const v=await request[id.value?'put':'post']('/items'+(id.value?'/'+id.value:''),form);id.value=v.id;await router.replace('/publish?id='+id.value);if(file.value){await uploadItemImage(id.value,file.value);file.value=null}await refresh();ElMessage.success('物品已保存，请设置可租时段')}catch{}finally{busy.value=false}}
async function add(){if(range.value?.length!==2)return ElMessage.warning('请选择起止日期');try{await request.post('/items/'+id.value+'/available-periods',{startDate:range.value[0],endDate:range.value[1]});range.value=[];await refresh()}catch{}}
async function remove(pid){try{await ElMessageBox.confirm('确认删除此可租时段？','提示');await request.delete(`/items/${id.value}/available-periods/${pid}`);await refresh()}catch{}}
</script>
<template><div class="page-heading"><h1>{{ id?'编辑闲置物品':'发布闲置物品' }}</h1><p class="muted">如实描述物品状态，设置租金、押金与可租时间。</p></div><el-card><el-form label-position="top" class="publish-form"><el-form-item label="物品标题" required><el-input v-model="form.title" maxlength="100"/></el-form-item><el-form-item label="分类" required><el-select v-model="form.categoryId"><el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id"/></el-select></el-form-item><el-form-item label="详细描述"><el-input v-model="form.description" type="textarea" :rows="4" maxlength="10000"/></el-form-item><el-form-item label="交接地点"><el-input v-model="form.location" maxlength="100" placeholder="例如：市区指定地点"/></el-form-item><el-form-item label="取件点坐标（地图选点）"><LocationPicker v-model:address="form.address" v-model:latitude="form.latitude" v-model:longitude="form.longitude"/></el-form-item><div class="toolbar"><el-form-item label="日租金（元）" required><el-input-number v-model="form.dailyPrice" :min="0.01" :max="999999" :precision="2"/></el-form-item><el-form-item label="押金（元）"><el-input-number v-model="form.deposit" :min="0" :max="999999" :precision="2"/></el-form-item></div><el-form-item label="上传物品图片（PNG / JPEG，最多 10 MB）"><input type="file" accept="image/png,image/jpeg" @change="file=$event.target.files[0]"/></el-form-item><img v-if="form.coverImage" :src="form.coverImage" alt="当前封面" style="max-width:200px"/><el-button type="primary" :loading="busy" @click="save">保存物品</el-button><el-button @click="router.push('/items/mine')">我的发布</el-button></el-form></el-card><el-card v-if="id" class="section-gap"><h2>可租时间段</h2><div class="toolbar"><el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD"/><el-button type="primary" @click="add">添加时间段</el-button></div><el-table :data="periods"><el-table-column prop="startDate" label="开始日期"/><el-table-column prop="endDate" label="结束日期"/><el-table-column label="操作"><template #default="{row}"><el-button link type="danger" @click="remove(row.id)">删除</el-button></template></el-table-column></el-table></el-card></template>
