/**
 * 前台素材映射。
 *
 * 演示库中的物品没有上传封面，前端用一套本地生成的产品去底图承担视觉：
 *   1. 先按物品 id 精确匹配（同一品类里的不同物品也有各自的样子）；
 *   2. 匹配不到时退回该品类的代表图；
 *   3. 都没有（新增品类）时返回 null，由卡片走占位方案。
 */
const files = import.meta.glob('../assets/goods/*.webp', { eager: true, import: 'default' })

const url = (name) => files[`../assets/goods/${name}.webp`] || null

/** 物品 id → 素材名 */
const ITEM_ART = {
  1: 'camera',
  2: 'camera-sony',
  3: 'camera',
  4: 'projector',
  5: 'headphones',
  6: 'headphones',
  7: 'tent',
  8: 'tent',
  9: 'tent',
  10: 'drill',
  11: 'drill',
  12: 'drill',
  13: 'vacuum',
  14: 'vacuum',
  15: 'vacuum',
  16: 'tablet',
  17: 'console',
  18: 'pocket',
  19: 'guitar',
  20: 'piano',
  21: 'keyboard',
  22: 'bike',
  23: 'dumbbell',
  24: 'ski'
}

/**
 * 后续补录的物品（id 不在 ITEM_ART 里）按标题关键词挑图。
 * 同一关键词可能命中多张图，用 id 轮转，避免同类物品整页一张脸。
 * 顺序有意义：先匹配到的规则优先（例如「电箱吉他 + 小音箱」应该走乐器而不是音箱）。
 */
const TITLE_ART = [
  [/吉他|尤克里里|电子琴|钢琴|非洲鼓|卡宏鼓|二胡|长笛|口琴|鼓|琴/i, ['guitar', 'piano', 'keyboard']],
  [/镜头|微单|单反|相机|云台|稳定器|三脚架|补光|闪光|无人机|电影机/i, ['camera-sony', 'camera', 'pocket']],
  [/投影|幕布|音箱|音响|麦克风|耳机|回音壁|声卡|电视/i, ['projector', 'headphones', 'console']],
  [/帐篷|天幕|睡袋|睡垫|桌椅|卡式炉|炉具|炊具|露营|吊床|保温箱|推车|电源/i, ['tent', 'ski']],
  [/登山|头盔|护具|滑雪|滑板/i, ['ski']],
  [/钻|角磨|圆锯|曲线锯|热风|水平仪|螺丝刀|工具|钉枪|工作台|云石/i, ['drill']],
  [/净化|吸尘|风扇|冰箱|除湿|空调|吹风|挂烫|电饭|电煮锅|水壶|微波|扫地/i, ['vacuum', 'kit-home']],
  [/硬盘|存储|内存卡|读卡|充电|鼠标|键盘|平板|扩展坞|显示器|摄像头|打印机/i, ['tablet', 'keyboard', 'kit-digital']],
  [/自行车|单车|山地车/i, ['bike']],
  [/足球/i, ['football']],
  [/篮球/i, ['basketball']],
  [/乒乓|羽毛球|网球|球拍/i, ['racket']],
  [/跳绳/i, ['rope']],
  [/跑步机|哑铃|壶铃|排球|球|瑜伽|泡沫轴/i, ['dumbbell']]
]

/**
 * 品类色带：每类一套渐变色 + 前景色。
 * `band` 决定卡片文字用深色还是白色；`tint` 用于物品卡的浅色底。
 */
const CATEGORY_STYLE = [
  {
    match: /摄影|相机|镜头/,
    art: 'kit-photo-tight',
    scale: 1.04,
    band: '#333333',
    ink: '#ffffff',
    tint: '#f0f0f2'
  },
  {
    match: /影音|投影|音响|耳机/,
    art: 'kit-av-tight',
    scale: 0.94,
    band: '#ffc700',
    ink: '#3a2a00',
    tint: '#fff6df'
  },
  {
    match: /户外|露营|帐篷/,
    art: 'tent-tight',
    wide: true,
    scale: 0.94,
    band: '#3acfb9',
    ink: '#1f3a1c',
    tint: '#eef8e9'
  },
  {
    match: /工具|电动|维修|钻/,
    art: 'drill-tight',
    scale: 0.86,
    band: '#59def3',
    ink: '#12293d',
    tint: '#eef5fc'
  },
  {
    match: /家电|电器|清洁|净化/,
    art: 'kit-home-tight',
    scale: 1,
    band: '#b8a4f7',
    ink: '#241a3d',
    tint: '#f3efff'
  },
  {
    match: /数码|平板|游戏|配件/,
    art: 'kit-digital-tight',
    scale: 1,
    band: '#59def3',
    ink: '#0f2f33',
    tint: '#ecfafb'
  },
  {
    match: /乐器|吉他|琴/,
    art: 'guitar-tight',
    scale: 1.02,
    band: '#ffb27d',
    ink: '#3d2110',
    tint: '#fff2ea'
  },
  {
    match: /运动|健身|骑行|滑/,
    art: 'bike-tight',
    scale: 1,
    band: '#fe88a8',
    ink: '#3d1020',
    tint: '#fff0f4'
  }
]

const FALLBACK_STYLE = {
  art: 'camera',
  band: '#e8e8e8',
  ink: '#2a2a2a',
  tint: '#f5f5f5'
}

/** 品类视觉：按名称匹配，匹配不到按序号轮流取一套，保证不空。 */
export function categoryStyle(category, index = 0) {
  const name = category?.name || ''
  const hit = CATEGORY_STYLE.find((s) => s.match.test(name))
  return hit || CATEGORY_STYLE[index % CATEGORY_STYLE.length] || FALLBACK_STYLE
}

/** 品类代表图（品类卡、详情占位用）。 */
export function categoryArt(category, index = 0) {
  return url(categoryStyle(category, index).art)
}

/** 物品图：优先使用真实上传的封面/首图，否则按 id、标题关键词、品类匹配素材。 */
export function itemArt(item, categories = []) {
  if (!item) return null
  const uploaded = item.coverImage || item.itemFirstImage || item.productCover
  if (uploaded && String(uploaded).trim() && !String(uploaded).startsWith('/uploads/demo/')) {
    return uploaded
  }
  return itemFallbackArt(item, categories)
}

/** 纯本地占位素材图（供真实图片加载失败时回退） */
export function itemFallbackArt(item, categories = []) {
  if (!item) return null
  const byId = ITEM_ART[Number(item.id)]
  if (byId) return url(byId)

  const title = String(item.title || item.itemTitle || item.productTitle || '')
  for (const [pattern, pool] of TITLE_ART) {
    if (pattern.test(title)) {
      const pick = pool[(Number(item.id) || 0) % pool.length]
      const art = url(pick)
      if (art) return art
      break
    }
  }

  const cat = categories.find((c) => Number(c.id) === Number(item.categoryId || item.itemCategoryId))
  return categoryArt(cat || { name: item.categoryName || item.itemCategoryName || '' })
}

/** 品类最低日租金，用于「¥40 起/天」。 */
export function lowestDailyPrice(items, categoryId) {
  const prices = items
    .filter((i) => Number(i.categoryId) === Number(categoryId))
    .map((i) => Number(i.dailyPrice))
    .filter((n) => Number.isFinite(n))
  return prices.length ? Math.min(...prices) : null
}
