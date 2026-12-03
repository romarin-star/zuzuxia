<script setup>
import { ref, reactive, onMounted, watch, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/api/request'
import { uploadItemImage } from '@/api/item'
import LocationPicker from '@/components/LocationPicker.vue'

/**
 * 发布页结构参考闲鱼「发闲置」：只有三段——基础信息（图 + 描述）、价格、交付。
 * 标题不单独占一栏，由描述自动带出（可改），降低填写负担。
 */
const route = useRoute(), router = useRouter()
const id = ref(route.query.id)
const busy = ref(false)
const categories = ref([])
const periods = ref([])
const range = ref([])
const file = ref(null)
const preview = ref('')

const form = reactive({
  title: '', categoryId: null, description: '', location: '', address: '',
  latitude: null, longitude: null, dailyPrice: 20, deposit: 200, coverImage: ''
})

const addresses = ref([])
const pickedAddress = ref(null)
const pasteText = ref('')
const parsing = ref(false)
const guess = ref('')

const hasCoord = computed(() => form.latitude != null && form.longitude != null)
const hasImage = computed(() => !!preview.value || !!form.coverImage || !!file.value)
const descCount = computed(() => (form.description || '').length)

/** 发布前缺什么，直接写在底部条上 */
const missing = computed(() => {
  const list = []
  if (!hasImage.value) list.push('物品图片')
  if (!(form.description || '').trim()) list.push('描述')
  if (!form.categoryId) list.push('分类')
  if (!(form.dailyPrice > 0)) list.push('日租金')
  if (!hasCoord.value) list.push('取件点')
  return list
})
const ready = computed(() => missing.value.length === 0)

/** 闲鱼的「智能识别属性」：从描述里猜品类，猜中就替用户选好 */
const CATEGORY_HINTS = [
  [/相机|镜头|微单|单反|云台|三脚架|无人机|摄影|闪光灯|稳定器/i, '摄影器材'],
  [/投影|音箱|音响|麦克风|耳机|电视|K歌/i, '影音设备'],
  [/帐篷|天幕|露营|睡袋|折叠椅|野餐|户外/i, '户外露营'],
  [/电钻|电锤|角磨|锯|工具|螺丝刀|水平仪/i, '电动工具'],
  [/除湿|挂烫|空调|冰箱|净化|电饭|吹风|洗衣机/i, '家用电器'],
  [/充电宝|硬盘|键盘|鼠标|扩展坞|显示器|数据线/i, '数码配件'],
  [/吉他|琴|鼓|长笛|二胡|尤克里里|口琴/i, '乐器'],
  [/球拍|篮球|足球|跳绳|健身|哑铃|瑜伽|单车|自行车|山地车|公路车|骑行|跑步机|帐篷|背包|登山/i, '运动健身']
]

let guessTimer = null
function guessCategory() {
  clearTimeout(guessTimer)
  guessTimer = setTimeout(() => {
    const text = `${form.title} ${form.description}`
    const hit = CATEGORY_HINTS.find(([re]) => re.test(text))
    if (!hit) { guess.value = ''; return }
    const cat = categories.value.find((c) => c.name === hit[1])
    if (!cat) { guess.value = ''; return }
    if (form.categoryId === cat.id) { guess.value = `已识别为「${cat.name}」`; return }
    if (!form.categoryId) {
      form.categoryId = cat.id
      guess.value = `已按描述识别为「${cat.name}」，可手动改`
    } else {
      guess.value = `这条更像「${cat.name}」`
    }
  }, 500)
}

/** 标题留空时用描述首句顶上，闲鱼也是这么干的 */
function ensureTitle() {
  if (form.title.trim()) return
  const first = (form.description || '').split(/[。！？\n]/)[0].trim()
  if (first) form.title = first.slice(0, 30)
}

async function loadAddresses() {
  try { addresses.value = await request.get('/addresses') } catch { addresses.value = [] }
}

async function refresh() {
  if (!id.value) return
  const v = await request.get('/items/' + id.value)
  Object.assign(form, v)
  periods.value = v.availablePeriods || []
  preview.value = v.coverImage || ''
}

onMounted(async () => {
  try {
    categories.value = await request.get('/categories')
    await loadAddresses()
    await refresh()
  } catch {}
})

watch(() => route.query.id, async (next) => {
  if (String(next || '') === String(id.value || '')) return
  id.value = next
  periods.value = []; range.value = []; file.value = null; preview.value = ''
  Object.assign(form, { title: '', categoryId: null, description: '', location: '', address: '', latitude: null, longitude: null, dailyPrice: 20, deposit: 200, coverImage: '' })
  delete form.images; delete form.availablePeriods
  try { await refresh() } catch {}
})

function useAddress(idValue) {
  const a = addresses.value.find((x) => x.id === idValue)
  if (!a) return
  form.address = a.address
  form.location = a.location || a.label || ''
  form.latitude = Number(a.latitude)
  form.longitude = Number(a.longitude)
  ElMessage.success('已填入常用地址')
}

async function rememberCurrent() {
  if (!hasCoord.value || !form.address) return ElMessage.warning('先在地图上选好取件点再保存')
  const res = await ElMessageBox.prompt('给这个地点起个名字，下次直接选', '存为常用地址', {
    inputValue: form.location || form.address.slice(0, 8),
    inputPlaceholder: '例如：宿舍楼下 / 学院南门'
  }).catch(() => null)
  if (!res?.value) return
  try {
    await request.post('/addresses', {
      label: res.value, address: form.address, location: form.location,
      latitude: form.latitude, longitude: form.longitude
    })
    await loadAddresses()
    ElMessage.success('已保存，下次发布可以直接选')
  } catch {}
}

async function removeAddress(idValue) {
  try {
    await ElMessageBox.confirm('删除这条常用地址？', '提示')
    await request.delete('/addresses/' + idValue)
    if (pickedAddress.value === idValue) pickedAddress.value = null
    await loadAddresses()
  } catch {}
}

async function parsePaste() {
  if (!pasteText.value.trim()) return ElMessage.warning('先粘贴一段地址文字')
  parsing.value = true
  try {
    const r = await request.post('/geo/parse', { text: pasteText.value })
    form.address = r.address
    form.location = r.location
    form.latitude = Number(r.latitude)
    form.longitude = Number(r.longitude)
    ElMessage.success(`已识别为：${r.location}`)
    pasteText.value = ''
  } catch {} finally {
    parsing.value = false
  }
}

function onFile(e) {
  const f = e.target.files?.[0]
  if (!f) return
  if (!/^image\/(png|jpeg|webp)$/.test(f.type)) return ElMessage.warning('只支持 PNG / JPEG / WebP')
  if (f.size > 10 * 1024 * 1024) return ElMessage.warning('图片不能超过 10 MB')
  file.value = f
  preview.value = URL.createObjectURL(f)
}

async function save() {
  if (!ready.value) return ElMessage.warning(`还差：${missing.value.join('、')}`)
  ensureTitle()

  busy.value = true
  try {
    const v = await request[id.value ? 'put' : 'post']('/items' + (id.value ? '/' + id.value : ''), { ...form })
    id.value = v.id
    if (file.value) {
      const up = await uploadItemImage(id.value, file.value)
      form.coverImage = up?.url || form.coverImage
      file.value = null
    }
    try {
      await request.post('/addresses', {
        label: form.location || form.address.slice(0, 8),
        address: form.address, location: form.location,
        latitude: form.latitude, longitude: form.longitude
      })
      await loadAddresses()
    } catch {}
    await router.replace('/publish?id=' + id.value)
    await refresh()
    ElMessage.success(v.status === 'PENDING_REVIEW' ? '已提交审核，通过后自动上架' : '已发布，记得补上可租时段')
  } catch {} finally {
    busy.value = false
  }
}

async function add() {
  if (range.value?.length !== 2) return ElMessage.warning('请选择起止日期')
  try {
    await request.post('/items/' + id.value + '/available-periods', { startDate: range.value[0], endDate: range.value[1] })
    range.value = []
    await refresh()
  } catch {}
}

async function remove(pid) {
  try {
    await ElMessageBox.confirm('确认删除此可租时段？', '提示')
    await request.delete(`/items/${id.value}/available-periods/${pid}`)
    await refresh()
  } catch {}
}
</script>

<template>
  <div class="pub">
    <header class="pub-head">
      <h1>{{ id ? '编辑闲置' : '发布闲置' }}</h1>
      <p class="pub-sub">拍张照、写两句，剩下的交给平台。租金和押金随时能改。</p>
    </header>

    <!-- ① 基础信息 -->
    <section class="block">
      <div class="block-head">
        <h2>基础信息</h2>
        <span class="block-note">图是买家最先看的，尽量拍清楚成色和配件</span>
      </div>

      <div class="pic-row">
        <label class="pic-box">
          <input type="file" accept="image/png,image/jpeg,image/webp" @change="onFile" />
          <img v-if="preview" :src="preview" alt="物品图片" />
          <span v-else class="pic-hint">
            <el-icon :size="24"><Plus /></el-icon>
            <em>添加首图</em>
            <i>PNG / JPEG，≤10 MB</i>
          </span>
        </label>

        <div class="pic-side">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="7"
            maxlength="1500"
            show-word-limit
            placeholder="写清楚：什么型号、几成新、配件齐不齐、有无磕碰。例如：捷安特 ATX 山地车，27.5 寸，车架无磕碰，带车锁和前后灯，适合 170–180cm。"
            @input="guessCategory"
          />
          <div class="guess-line">
            <template v-if="guess">
              <el-icon :size="13"><MagicStick /></el-icon>{{ guess }}
            </template>
            <template v-else>
              <span class="muted">写几句，会自动帮你选分类</span>
            </template>
          </div>
        </div>
      </div>

      <div class="field-row">
        <label class="field">
          <span class="field-label">分类 <i>*</i></span>
          <el-select v-model="form.categoryId" placeholder="选择分类">
            <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </label>
        <label class="field">
          <span class="field-label">标题</span>
          <el-input v-model="form.title" maxlength="60" placeholder="留空就用描述第一句" />
        </label>
      </div>
    </section>

    <!-- ② 价格 -->
    <section class="block">
      <div class="block-head">
        <h2>价格</h2>
        <span class="block-note">押金只是冻结，归还验收通过后原额退回钱包</span>
      </div>
      <div class="field-row">
        <label class="field">
          <span class="field-label">日租金（元） <i>*</i></span>
          <el-input-number v-model="form.dailyPrice" :min="0.01" :max="999999" :precision="2" controls-position="right" />
        </label>
        <label class="field">
          <span class="field-label">押金（元）</span>
          <el-input-number v-model="form.deposit" :min="0" :max="999999" :precision="2" controls-position="right" />
        </label>
        <p class="price-hint">
          租 3 天预估到手
          <strong>¥{{ ((Number(form.dailyPrice) || 0) * 3).toFixed(0) }}</strong>
          ，另冻结押金 ¥{{ Number(form.deposit) || 0 }}
        </p>
      </div>
    </section>

    <!-- ③ 交付 -->
    <section class="block">
      <div class="block-head">
        <h2>交付与租期</h2>
        <span class="block-note">当面取件、当面验收，同城更容易成交</span>
      </div>

      <div class="addr-row">
        <el-select v-model="pickedAddress" placeholder="从常用地址里选" clearable class="addr-select" @change="useAddress">
          <el-option v-for="a in addresses" :key="a.id" :label="a.label + '｜' + a.address" :value="a.id" />
        </el-select>
        <el-button :disabled="!hasCoord" @click="rememberCurrent">存为常用</el-button>
        <el-button v-if="pickedAddress" link type="danger" @click="removeAddress(pickedAddress)">删除</el-button>
      </div>

      <div class="addr-row">
        <el-input v-model="pasteText" placeholder="或粘贴一段地址，例如：本地高校南区北门，学府路" clearable @keyup.enter="parsePaste" />
        <el-button :loading="parsing" @click="parsePaste">识别地址</el-button>
      </div>

      <LocationPicker v-model:address="form.address" v-model:latitude="form.latitude" v-model:longitude="form.longitude" />

      <p v-if="hasCoord" class="coord-line">取件点：{{ form.address || '未填写地址' }} · {{ Number(form.latitude).toFixed(6) }}, {{ Number(form.longitude).toFixed(6) }}</p>
      <p v-else class="coord-line muted">还没选取件点：用「使用我的位置」、在图上点一下，或从上面选/粘贴地址。</p>

      <div v-if="id" class="period-box">
        <div class="period-head">
          <span class="field-label">可租时段</span>
          <el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD" size="small" />
          <el-button size="small" type="primary" @click="add">添加</el-button>
        </div>
        <div v-if="periods.length" class="period-tags">
          <el-tag v-for="p in periods" :key="p.id" closable effect="plain" @close="remove(p.id)">
            {{ p.startDate }} 至 {{ p.endDate }}
          </el-tag>
        </div>
        <p v-else class="muted small">还没设置可租时段，买家无法下单。</p>
      </div>
    </section>

    <!-- 底部操作条 -->
    <div class="pub-bar">
      <p class="bar-hint">
        <template v-if="ready">信息齐了，可以发布</template>
        <template v-else>还差：{{ missing.join('、') }}</template>
      </p>
      <div class="bar-actions">
        <el-button @click="router.push('/items/mine')">我的发布</el-button>
        <el-button type="primary" size="large" :loading="busy" :disabled="!ready" @click="save">
          {{ id ? '保存修改' : '发布' }}
        </el-button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.pub { max-width: 1040px; margin: 0 auto; padding: 8px 0 96px; }
.pub-head { margin-bottom: 18px; }
.pub-head h1 { margin: 0 0 6px; font-size: 26px; letter-spacing: -0.02em; }
.pub-sub { margin: 0; color: var(--muted); font-size: 13.5px; }

.block {
  background: #fff;
  border: 1px solid var(--line, #f1f1f1);
  border-radius: 18px;
  padding: 22px 24px 24px;
  margin-bottom: 16px;
}
.block-head { display: flex; align-items: baseline; gap: 12px; margin-bottom: 16px; }
.block-head h2 { margin: 0; font-size: 16px; letter-spacing: -0.01em; }
.block-note { color: var(--subtle); font-size: 12.5px; }

.pic-row { display: flex; gap: 18px; align-items: stretch; }
.pic-box {
  position: relative;
  flex: 0 0 172px;
  height: 172px;
  border: 1px dashed var(--line-strong, #e2e2e2);
  border-radius: 14px;
  background: var(--surface, #f7f7f7);
  display: grid;
  place-items: center;
  overflow: hidden;
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}
.pic-box:hover { border-color: var(--brand); background: var(--brand-soft, #fff0f4); }
.pic-box input { position: absolute; inset: 0; opacity: 0; cursor: pointer; }
.pic-box img { width: 100%; height: 100%; object-fit: cover; }
.pic-hint { display: flex; flex-direction: column; align-items: center; gap: 4px; color: var(--subtle); }
.pic-hint em { font-style: normal; font-size: 13px; color: var(--ink); }
.pic-hint i { font-style: normal; font-size: 11px; }

.pic-side { flex: 1; display: flex; flex-direction: column; gap: 6px; }
.pic-side :deep(.el-textarea__inner) { border-radius: 12px; font-size: 13.5px; line-height: 1.7; }
.guess-line { display: flex; align-items: center; gap: 6px; font-size: 12.5px; color: var(--brand); min-height: 18px; }

.field-row { display: flex; gap: 16px; flex-wrap: wrap; margin-top: 16px; }
.field { display: flex; flex-direction: column; gap: 6px; flex: 1; min-width: 220px; }
.field-label { font-size: 13px; color: var(--muted); }
.field-label i { color: var(--brand); font-style: normal; }
.field :deep(.el-input-number) { width: 100%; }
.field :deep(.el-input__inner) { text-align: left; }
.price-hint { flex: 1 0 100%; margin: 0; font-size: 12.5px; color: var(--subtle); }
.price-hint strong { color: var(--brand); font-size: 15px; }

.addr-row { display: flex; gap: 10px; align-items: center; margin-bottom: 10px; }
.addr-select { flex: 1; }
.coord-line { margin: 8px 0 0; font-size: 12.5px; }

.period-box { margin-top: 16px; padding-top: 16px; border-top: 1px dashed var(--line, #f1f1f1); }
.period-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.period-tags { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 10px; }
.small { font-size: 12.5px; }

.pub-bar {
  position: sticky;
  bottom: 12px;
  z-index: 5;
  box-shadow: 0 12px 28px rgba(0, 0, 0, 0.08);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-top: 10px;
  padding: 14px 22px;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(10px);
  border: 1px solid var(--line, #f1f1f1);
  border-radius: 18px;
}
.bar-hint { margin: 0; font-size: 13px; color: var(--muted); }
.bar-actions { display: flex; gap: 10px; }
.bar-actions :deep(.el-button--primary) { min-width: 132px; border-radius: 999px; }
</style>
