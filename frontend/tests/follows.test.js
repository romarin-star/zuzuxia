import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

test('following list route and page are wired into navigation', () => {
  const routes = readFileSync(new URL('../src/router/index.js', import.meta.url), 'utf8')
  const layout = readFileSync(new URL('../src/layouts/UserLayout.vue', import.meta.url), 'utf8')
  const messages = readFileSync(new URL('../src/views/user/Messages.vue', import.meta.url), 'utf8')
  const following = readFileSync(new URL('../src/views/user/Following.vue', import.meta.url), 'utf8')

  assert.match(routes, /path:'follows'[\s\S]*?views\/user\/Following\.vue/)
  assert.match(layout, /to="\/follows"/)
  assert.match(layout, /useFollowsStore/)
  assert.doesNotMatch(messages, /to="\/follows"/)
  assert.match(following, /useFollowsStore/)
  assert.match(following, /我的关注/)
  assert.match(following, /取消关注/)
})

test('rental views display 已关注 badge after lessor name via shared follows store', () => {
  const itemCard = readFileSync(new URL('../src/components/ItemCard.vue', import.meta.url), 'utf8')
  const itemDetail = readFileSync(new URL('../src/views/user/ItemDetail.vue', import.meta.url), 'utf8')
  const orderList = readFileSync(new URL('../src/views/user/OrderList.vue', import.meta.url), 'utf8')

  for (const source of [itemCard, itemDetail, orderList]) {
    assert.match(source, /useFollowsStore/)
    assert.match(source, /class="followed-badge">已关注</)
  }

  // ItemCard places the badge immediately after ownerNickname
  assert.match(itemCard, /ownerNickname[\s\S]*?followed-badge">已关注</)
  // ItemDetail places the badge right after ownerNickname and supports follow toggle
  assert.match(itemDetail, /ownerNickname[\s\S]*?followed-badge">已关注</)
  assert.match(itemDetail, /toggleFollowOwner/)
})
