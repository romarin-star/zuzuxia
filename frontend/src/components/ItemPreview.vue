<script setup>
import { computed, ref, watch } from 'vue'
import { getItem } from '@/api/item'
import { itemArt } from '@/utils/storefront'
const props=defineProps({ itemId: {type:Number,required:true}, modelValue:Boolean })
const emit=defineEmits(['update:modelValue'])
const item=ref(null), busy=ref(false), error=ref('')
const art=computed(()=>itemArt(item.value))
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
    <div v-else-if="error" class="preview-error">
      <el-alert :title="error" type="error" :closable="false"/>
      <el-button @click="load" style="margin-top:12px">重试</el-button>
    </div>
    <div v-else-if="item" class="preview-content">
      <div class="preview-image-wrap">
        <el-image v-if="item.coverImage" :src="item.coverImage" fit="contain" class="preview-image">
          <template #error><div class="preview-placeholder"><el-icon :size="48"><Goods/></el-icon></div></template>
        </el-image>
        <img v-else-if="art" :src="art" :alt="item.title" class="preview-image preview-image--art" />
        <div v-else class="preview-placeholder">
          <el-icon :size="48"><Goods/></el-icon>
          <span>{{ item.categoryName }}</span>
        </div>
        <span class="preview-badge">{{ item.categoryName }}</span>
      </div>
      <div class="preview-body">
        <p class="preview-meta">{{ item.categoryName }} · {{ item.location || '地点待协商' }}</p>
        <h2>{{ item.title }}</h2>
        <div class="preview-pricing">
          <strong class="preview-price">¥{{ Number(item.dailyPrice).toFixed(2) }}</strong>
          <span class="preview-unit">/ 天</span>
          <span class="preview-deposit">押金 ¥{{ item.deposit }}</span>
        </div>
        <p class="preview-description">{{ item.description || '暂无详细描述' }}</p>
        <p class="preview-owner">出租人：{{ item.ownerNickname }}</p>
      </div>
    </div>
    <template #footer>
      <div class="preview-footer">
        <el-button @click="emit('update:modelValue',false)">继续逛逛</el-button>
        <a v-if="item" :href="'/items/'+itemId" target="_blank" rel="noopener noreferrer" class="preview-detail">查看详情与租期 ↗</a>
      </div>
    </template>
  </el-dialog>
</template>
<style scoped>
.preview-image-wrap{position:relative;border-radius:14px;overflow:hidden;background:var(--grover-surface,#f5f5f5)}
.preview-image{width:100%;height:260px}
.preview-image--art{object-fit:contain;padding:18px}
.preview-placeholder{height:240px;background:var(--grover-surface,#f5f5f5);color:var(--grover-ink,#282828);display:flex;align-items:center;justify-content:center;gap:16px;border-radius:14px;font-size:15px}
.preview-badge{position:absolute;top:12px;left:12px;background:rgba(255,255,255,.92);backdrop-filter:blur(6px);border-radius:999px;padding:4px 14px;font-size:11px;font-weight:600;color:var(--grover-ink,#282828)}
.preview-body{padding:4px 0 0}
.preview-meta{color:var(--grover-muted,#545454);font-size:12px;margin:12px 0 4px}
.preview-content h2{color:var(--grover-ink,#282828);font-size:20px;font-weight:700;margin:0 0 12px;letter-spacing:-0.01em}
.preview-pricing{display:flex;align-items:baseline;gap:6px;margin-bottom:14px}
.preview-price{font-size:28px;color:var(--grover-pink,#fe1251);font-variant-numeric:tabular-nums}
.preview-unit{color:var(--grover-muted,#545454);font-size:14px}
.preview-deposit{margin-left:16px;color:var(--grover-subtle,#8a8a8a);font-size:13px;background:var(--grover-surface,#f5f5f5);border-radius:999px;padding:3px 12px}
.preview-description{line-height:1.9;white-space:pre-wrap;overflow-wrap:anywhere;max-height:140px;overflow:auto;color:var(--grover-muted,#545454);font-size:13px}
.preview-owner{color:var(--grover-subtle,#8a8a8a);font-size:12px;margin-top:8px}
.preview-footer{display:flex;align-items:center;gap:12px}
.preview-detail{display:inline-flex;align-items:center;justify-content:center;min-height:36px;border-radius:999px;background:var(--grover-pink,#fe1251);color:#fff;padding:8px 24px;font-size:14px;font-weight:600;transition:background .18s ease,box-shadow .18s ease}
.preview-detail:hover{background:var(--grover-pink-dark,#d90b43);box-shadow:0 6px 18px rgba(254,18,81,.22)}
</style>
