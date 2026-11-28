<script setup>
import { ref, watch } from 'vue'
import { getItem } from '@/api/item'
const props=defineProps({ itemId: {type:Number,required:true}, modelValue:Boolean })
const emit=defineEmits(['update:modelValue'])
const item=ref(null), busy=ref(false), error=ref('')
let generation=0
async function load() {
  const current=++generation
  busy.value=true; error.value=''; item.value=null
  try { const result=await getItem(props.itemId); if(current===generation)item.value=result }
  catch(e){ if(current===generation)error.value=e.message }
  finally{ if(current===generation)busy.value=false }
}
watch(()=>props.modelValue,open=>{if(open)load();else generation++},{immediate:true})
</script>
<template>
  <el-dialog append-to-body :model-value="modelValue" @update:model-value="emit('update:modelValue',$event)" title="物品快速预览" class="rental-preview" width="min(640px, calc(100vw - 32px))" destroy-on-close>
    <el-skeleton v-if="busy" :rows="6" animated/>
    <div v-else-if="error"><el-alert :title="error" type="error" :closable="false"/><el-button @click="load">重试</el-button></div>
    <div v-else-if="item" class="preview-content">
      <el-image v-if="item.coverImage" :src="item.coverImage" fit="contain" class="preview-image"><template #error><div class="preview-placeholder"><el-icon :size="48"><Goods/></el-icon></div></template></el-image>
      <div v-else class="preview-placeholder"><el-icon :size="48"><Goods/></el-icon><span>{{ item.categoryName }}</span></div>
      <p class="preview-meta">{{ item.categoryName }} · {{ item.location || '地点待协商' }}</p><h2>{{ item.title }}</h2>
      <p><strong class="preview-price">¥{{ Number(item.dailyPrice).toFixed(2) }}</strong> / 天 <span class="preview-deposit">押金 ¥{{ item.deposit }}</span></p>
      <p class="preview-description">{{ item.description || '暂无详细描述' }}</p><p class="preview-meta">出租人：{{ item.ownerNickname }}</p>
    </div>
    <template #footer><el-button @click="emit('update:modelValue',false)">继续逛逛</el-button><a v-if="item" :href="'/items/'+itemId" target="_blank" rel="noopener noreferrer" class="preview-detail">查看详情与租期 ↗</a></template>
  </el-dialog>
</template>
<style scoped>
.preview-image{width:100%;height:220px}.preview-placeholder{height:200px;background:var(--rental-soft);color:var(--el-color-primary);display:flex;align-items:center;justify-content:center;gap:16px;border-radius:12px}.preview-meta{color:var(--rental-muted);font-size:13px}.preview-content h2{color:var(--rental-text)}.preview-price{font-size:26px;color:var(--el-color-primary)}.preview-deposit{margin-left:20px;color:var(--rental-muted)}.preview-description{line-height:1.9;white-space:pre-wrap;overflow-wrap:anywhere;max-height:150px;overflow:auto}.preview-detail{display:inline-flex;align-items:center;justify-content:center;min-height:32px;border-radius:5px;background:var(--el-color-primary);color:#fff;margin-left:12px;padding:7px 15px}
</style>
