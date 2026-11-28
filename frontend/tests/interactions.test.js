import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

test('item cards and order item links open a safe new tab', () => {
  for (const path of ['components/ItemCard.vue','views/user/OrderList.vue']) {
    const source=readFileSync(new URL('../src/'+path,import.meta.url),'utf8')
    assert.match(source, /(?:router-link|a)[^>]*target="_blank"[^>]*rel="noopener noreferrer"/)
  }
})
test('history trims, deduplicates and keeps six recent searches', async () => {
  const { addSearch, readSearches, saveSearches }=await import('../src/utils/interactions.js')
  assert.deepEqual(addSearch(['相机','帐篷'],' 帐篷 '),['帐篷','相机'])
  assert.deepEqual(addSearch(['相机'],'  '),['相机'])
  assert.equal(addSearch(['a','b','c','d','e','f'],'g').length,6)
  assert.deepEqual(readSearches({getItem:()=>'{bad'}),[])
  assert.deepEqual(readSearches({getItem:()=>JSON.stringify(['相机',7,null,'相机'])}),['相机'])
  assert.doesNotThrow(()=>saveSearches({setItem(){throw Error('disabled')}},['相机']))
})
test('quick preview escapes transformed card boundaries', () => {
  const source=readFileSync(new URL('../src/components/ItemPreview.vue',import.meta.url),'utf8')
  assert.match(source, /<el-dialog[^>]*append-to-body/)
})
test('detail uses the shared favorite state and busy lock', () => {
  const source=readFileSync(new URL('../src/views/user/ItemDetail.vue',import.meta.url),'utf8')
  assert.match(source,/useFavoritesStore/)
  assert.match(source,/favorites.state.pending.has/)
})
test('favorites list refreshes membership after returning from a detail tab', () => {
  const source=readFileSync(new URL('../src/views/user/ItemList.vue',import.meta.url),'utf8')
  assert.match(source,/addEventListener\('focus', refreshFavorites\)/)
  assert.match(source,/removeEventListener\('focus', refreshFavorites\)/)
})
test('favorite controller ignores duplicate clicks and only commits after success', async () => {
  const { createFavoriteActions }=await import('../src/utils/interactions.js')
  const state={ids:new Set(),pending:new Set()}
  let finish,calls=0
  const actions=createFavoriteActions(state,async()=>{calls++;await new Promise(resolve=>finish=resolve)})
  const first=actions.toggle(5)
  await actions.toggle(5)
  assert.equal(calls,1)
  assert.equal(state.ids.has(5),false)
  assert.equal(state.pending.has(5),true)
  finish();await first
  assert.equal(state.ids.has(5),true)
  assert.equal(state.pending.size,0)
})
test('favorite request failure keeps previous state and releases the busy lock', async () => {
  const { createFavoriteActions }=await import('../src/utils/interactions.js')
  const state={ids:new Set([5]),pending:new Set()}
  const actions=createFavoriteActions(state,async()=>{throw Error('offline')})
  await assert.rejects(actions.toggle(5),/offline/)
  assert.equal(state.ids.has(5),true)
  assert.equal(state.pending.size,0)
})

test('smart search is debounced, race-safe and keyboard accessible', () => {
  const source=readFileSync(new URL('../src/components/SmartSearch.vue',import.meta.url),'utf8')
  assert.match(source,/180/)
  assert.match(source,/requestId/)
  assert.match(source,/role="listbox"/)
  assert.match(source,/role="option"/)
  assert.match(source,/ArrowDown/)
  assert.match(source,/ArrowUp/)
  assert.match(source,/Escape/)
  assert.match(source,/noopener,noreferrer/)
  assert.match(source,/\.blur\(\)/)
  assert.match(source,/\{immediate:true\}/)
  assert.match(source,/activeIndex\.value=-1\s+items\.value=\[\]/)
  assert.match(source,/<input[\s\S]*?role="combobox"/)
  assert.match(source,/:aria-expanded="open"/)
  assert.match(source,/:aria-activedescendant=/)
  assert.match(source,/@click="choose\(suggestion\)"/)
})

test('silent requests suppress global errors without bypassing authorization handling', () => {
  const source=readFileSync(new URL('../src/api/request.js',import.meta.url),'utf8')
  assert.match(source,/response\.config\.silent/)
  assert.match(source,/error\.config\?\.silent/)
})
