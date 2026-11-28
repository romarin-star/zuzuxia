<script setup>
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import request from '@/api/request'
import { buildSearchSuggestions, suggestionAction } from '@/utils/searchSuggestions'

const props=defineProps({
  modelValue:{type:String,default:''},
  categories:{type:Array,default:()=>[]},
  placeholder:{type:String,default:'输入物品名称或关键词'},
  buttonLabel:{type:String,default:'搜索物品'},
  ariaLabel:{type:String,default:'搜索物品'}
})
const emit=defineEmits(['update:modelValue','search','category'])
const router=useRouter()
const root=ref(null),focused=ref(false),loading=ref(false),items=ref([]),activeIndex=ref(-1)
let timer,requestId=0
const panelId='smart-search-suggestions'
const keyword=computed({
  get:()=>props.modelValue,
  set:value=>emit('update:modelValue',value)
})
const suggestions=computed(()=>buildSearchSuggestions(props.modelValue,props.categories,items.value))
const open=computed(()=>focused.value&&Boolean(props.modelValue.trim()))
const activeDescendant=computed(()=>activeIndex.value>=0?`${panelId}-${activeIndex.value}`:undefined)

async function loadSuggestions(term,id){
  loading.value=true
  try {
    const data=await request.get('/items',{params:{keyword:term,sort:'hot',size:5},silent:true})
    if(id===requestId)items.value=data.list||[]
  } catch {
    if(id===requestId)items.value=[]
  } finally {
    if(id===requestId)loading.value=false
  }
}

watch(()=>props.modelValue,value=>{
  clearTimeout(timer)
  activeIndex.value=-1
  items.value=[]
  const term=String(value||'').trim()
  const id=++requestId
  if(!term){items.value=[];loading.value=false;return}
  timer=setTimeout(()=>loadSuggestions(term,id),180)
},{immediate:true})

function choose(suggestion){
  const action=suggestionAction(suggestion)
  close()
  if(action.type==='category')emit('category',action.categoryId)
  else if(action.type==='item'){
    const url=router.resolve(`/items/${action.itemId}`).href
    window.open(url,'_blank','noopener,noreferrer')
  } else emit('search',action.keyword)
}
function submit(){
  const term=props.modelValue.trim()
  if(term){close();emit('search',term)}
}
function close(){
  focused.value=false
  activeIndex.value=-1
  root.value?.querySelector('input')?.blur()
}
function onKeydown(event){
  if(event.key==='Escape'){close();return}
  if(!open.value)return
  if(event.key==='ArrowDown'){
    event.preventDefault()
    activeIndex.value=(activeIndex.value+1)%suggestions.value.length
  } else if(event.key==='ArrowUp'){
    event.preventDefault()
    activeIndex.value=activeIndex.value<=0?suggestions.value.length-1:activeIndex.value-1
  } else if(event.key==='Enter'&&activeIndex.value>=0){
    event.preventDefault()
    choose(suggestions.value[activeIndex.value])
  }
}
function onFocusOut(event){
  if(!root.value?.contains(event.relatedTarget))focused.value=false
}
onUnmounted(()=>{clearTimeout(timer);requestId++})
</script>

<template>
  <div ref="root" class="smart-search" @focusin="focused=true" @focusout="onFocusOut" @keydown="onKeydown">
    <form class="smart-search-form" @submit.prevent="submit">
      <div class="smart-search-field">
        <el-icon aria-hidden="true"><Search/></el-icon>
        <input v-model="keyword" role="combobox" :aria-label="ariaLabel" :aria-expanded="open" :aria-controls="panelId" :aria-activedescendant="activeDescendant" aria-autocomplete="list" :placeholder="placeholder" autocomplete="off"/>
        <button v-if="keyword" type="button" class="smart-search-clear" aria-label="清空搜索内容" @click="keyword=''"><el-icon><CircleClose/></el-icon></button>
      </div>
      <el-button native-type="submit" type="primary">{{ buttonLabel }} <el-icon><ArrowRight/></el-icon></el-button>
    </form>
    <div v-if="open" :id="panelId" class="suggestion-panel" role="listbox" aria-label="搜索建议">
      <div class="suggestion-heading"><span>智能搜索建议</span><span v-if="loading">正在匹配…</span></div>
      <button
        v-for="(suggestion,index) in suggestions"
        :key="suggestion.key"
        :id="`${panelId}-${index}`"
        type="button"
        role="option"
        :aria-selected="activeIndex===index"
        :class="['suggestion-option',{active:activeIndex===index}]"
        @mouseenter="activeIndex=index"
        @focus="activeIndex=index"
        @mousedown.prevent="choose(suggestion)"
        @click="choose(suggestion)"
      >
        <span class="suggestion-icon" aria-hidden="true">
          <el-icon><Search v-if="suggestion.kind==='keyword'"/><CollectionTag v-else-if="suggestion.kind==='category'"/><Goods v-else/></el-icon>
        </span>
        <span class="suggestion-copy">
          <strong>{{ suggestion.label }}</strong>
          <small v-if="suggestion.kind==='keyword'">查看全部匹配结果</small>
          <small v-else-if="suggestion.kind==='category'">在该分类中浏览</small>
          <small v-else>{{ suggestion.item.categoryName }} · ¥{{ Number(suggestion.item.dailyPrice).toFixed(2) }}/天</small>
        </span>
        <span class="suggestion-action">{{ suggestion.kind==='item'?'新标签打开':'选择' }}</span>
      </button>
      <p v-if="!loading&&suggestions.length===1" class="suggestion-empty">暂无匹配建议，按回车搜索全部物品</p>
      <p class="suggestion-help">↑ ↓ 选择 · Enter 确认 · Esc 关闭</p>
    </div>
  </div>
</template>

<style scoped>
.smart-search{position:relative;width:100%;z-index:20}.smart-search-form{display:flex;background:#fff;padding:7px;border:1px solid #f0d6cd;border-radius:12px;gap:8px;box-shadow:0 10px 30px #8f25220d}.smart-search-form:focus-within{border-color:var(--el-color-primary);box-shadow:0 0 0 3px #c5342f12,0 14px 35px #8f252218}.smart-search-field{display:flex;align-items:center;gap:8px;min-width:0;flex:1;padding:0 8px;color:#a8abb2}.smart-search-field input{width:100%;min-width:0;border:0;outline:0;background:transparent;color:var(--rental-text);font:inherit}.smart-search-field input::placeholder{color:#a8abb2}.smart-search-clear{display:grid;place-items:center;flex:0 0 auto;border:0;background:transparent;color:#a8abb2;cursor:pointer;padding:4px}.smart-search-form .el-button{min-width:112px}.suggestion-panel{position:absolute;top:calc(100% + 10px);left:0;right:0;background:#fff;border:1px solid var(--rental-border);border-radius:14px;padding:8px;box-shadow:0 20px 45px #57201a24;z-index:30}.suggestion-heading{display:flex;justify-content:space-between;padding:8px 10px 10px;color:var(--rental-muted);font-size:11px;letter-spacing:.08em}.suggestion-option{display:flex;width:100%;align-items:center;gap:12px;border:0;border-radius:10px;background:transparent;padding:11px 10px;color:var(--rental-text);font:inherit;text-align:left;cursor:pointer}.suggestion-option:hover,.suggestion-option.active{background:var(--rental-soft)}.suggestion-icon{display:grid;place-items:center;width:34px;height:34px;flex:0 0 auto;border-radius:9px;background:#f9e5dd;color:var(--el-color-primary)}.suggestion-copy{display:flex;min-width:0;flex:1;flex-direction:column;gap:3px}.suggestion-copy strong{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:13px}.suggestion-copy small{color:var(--rental-muted);font-size:11px}.suggestion-action{flex:0 0 auto;color:#a76b61;font-size:10px}.suggestion-empty,.suggestion-help{margin:6px 10px;color:var(--rental-muted);font-size:11px}.suggestion-help{border-top:1px solid var(--rental-border);padding-top:9px;text-align:right}@media(max-width:520px){.smart-search-form{gap:4px}.smart-search-form .el-button{min-width:84px;padding:8px}.suggestion-action{display:none}.suggestion-panel{max-height:60vh;overflow:auto}}@media(prefers-reduced-motion:reduce){.smart-search-form{transition:none}}
</style>
