import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

test('discovery uses a separate page from the catalog', () => {
  const routes=readFileSync(new URL('../src/router/index.js',import.meta.url),'utf8')
  assert.match(routes,/name: 'home',[\s\S]*?views\/user\/Discovery.vue/)
})
test('catalog parameters survive category navigation and reject invalid values', async () => {
  const { catalogQuery }=await import('../src/utils/catalog.js')
  assert.deepEqual(catalogQuery({categoryId:'3',keyword:' 相机 ',sort:'hot',page:'2'}),{categoryId:3,keyword:'相机',sort:'hot',page:2,scope:'',size:12})
  assert.deepEqual(catalogQuery({categoryId:'bad',sort:'bad',page:'-1',scope:'all'}),{categoryId:'',keyword:'',sort:'latest',page:1,scope:'all',size:12})
  assert.deepEqual(catalogQuery({categoryId:'bad',sort:'bad',page:'-1'}),{categoryId:'',keyword:'',sort:'latest',page:1,scope:'',size:12})
})

test('smart search suggestions combine keyword, category and item matches', async () => {
  const { buildSearchSuggestions, suggestionAction }=await import('../src/utils/searchSuggestions.js')
  const categories=[
    {id:2,name:'摄影相机'},
    {id:3,name:'相机配件'},
    {id:4,name:'数码相机'},
    {id:5,name:'户外装备'}
  ]
  const items=Array.from({length:7},(_,index)=>({
    id:index+9,
    title:`佳能相机 ${index+1}`,
    categoryName:'摄影器材',
    dailyPrice:58+index
  }))
  const result=buildSearchSuggestions(' 相机 ',categories,items)
  assert.deepEqual(result.map(({kind,label})=>({kind,label})),[
    {kind:'keyword',label:'搜索“相机”'},
    {kind:'category',label:'摄影相机'},
    {kind:'category',label:'相机配件'},
    ...items.slice(0,5).map(item=>({kind:'item',label:item.title}))
  ])
  assert.deepEqual(suggestionAction(result[0]),{type:'search',keyword:'相机'})
  assert.deepEqual(suggestionAction(result[1]),{type:'category',categoryId:2})
  assert.deepEqual(suggestionAction(result[3]),{type:'item',itemId:9})
  assert.deepEqual(buildSearchSuggestions('   ',categories,items),[])
  assert.equal(buildSearchSuggestions('CAM',[{id:8,name:'Camera'}],[])[1].label,'Camera')
})

test('catalog owns category browsing and smart search while homepage loads safely', () => {
  const discovery=readFileSync(new URL('../src/views/user/Discovery.vue',import.meta.url),'utf8')
  const catalog=readFileSync(new URL('../src/views/user/ItemList.vue',import.meta.url),'utf8')
  assert.doesNotMatch(discovery,/class="category-browser"/)
  assert.doesNotMatch(discovery,/class="category-grid"/)
  assert.match(discovery,/Promise\.allSettled/)
  assert.match(catalog,/class="cat-picker"/)
  assert.match(catalog,/'全部物品'/)
  assert.match(catalog,/import SmartSearch/)
  assert.match(catalog,/@category=/)
  assert.match(catalog,/function selectCategory\(categoryId\)\s*\{\s*query\.keyword\s*=\s*''\s*\r?\n\s*query\.categoryId\s*=/)
  assert.match(catalog,/<section v-if="mode === 'all'"[\s\S]*?<SmartSearch/)
})
