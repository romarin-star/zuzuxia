<script setup>
/**
 * 地址信息页（我的收货与取货地址列表）。
 *
 * 新增与修改均跳转至独立网页 /address/new 与 /address/:id/edit，不再使用悬浮窗，也不展示邮编。
 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  deleteAddress,
  listAddresses,
  setDefaultAddress,
  setTopAddress
} from '@/api/address'

const router = useRouter()

const rows = ref([])
const busy = ref(false)
const loadError = ref('')
const rowBusyId = ref(null)

const count = computed(() => rows.value.length)
const is = (v) => v === 1 || v === true
const needsContact = (row) => !row.receiverName || !row.receiverPhone

async function load() {
  busy.value = true
  loadError.value = ''
  try {
    const data = await listAddresses()
    rows.value = Array.isArray(data) ? data : []
  } catch (e) {
    rows.value = []
    loadError.value = e?.message || '地址加载失败，请重试'
  } finally {
    busy.value = false
  }
}

function goAdd() {
  router.push('/address/new')
}

function goEdit(row) {
  router.push(`/address/${row.id}/edit`)
}

async function toggleDefault(row) {
  if (rowBusyId.value != null) return
  const next = !is(row.isDefault)
  rowBusyId.value = row.id
  try {
    await setDefaultAddress(row.id, next)
    ElMessage.success(next ? '已设为默认地址' : '已取消默认')
    await load()
    window.dispatchEvent(new CustomEvent('zuzuxia:address-updated'))
  } catch {} finally {
    rowBusyId.value = null
  }
}

async function toggleTop(row) {
  if (rowBusyId.value != null) return
  const next = !is(row.isTop)
  rowBusyId.value = row.id
  try {
    await setTopAddress(row.id, next)
    ElMessage.success(next ? '已置顶' : '已取消置顶')
    await load()
    window.dispatchEvent(new CustomEvent('zuzuxia:address-updated'))
  } catch {} finally {
    rowBusyId.value = null
  }
}

async function remove(row) {
  if (rowBusyId.value != null) return
  try {
    await ElMessageBox.confirm(`删除「${row.receiverName || '未填写'}」的这条地址？`, '删除地址', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  rowBusyId.value = row.id
  try {
    await deleteAddress(row.id)
    ElMessage.success('地址已删除')
    await load()
    window.dispatchEvent(new CustomEvent('zuzuxia:address-updated'))
  } catch {} finally {
    rowBusyId.value = null
  }
}

onMounted(load)
</script>

<template>
  <div class="addr-page">
    <header class="addr-head">
      <div>
        <h1 class="addr-title">地址信息</h1>
        <p class="page-sub">管理常用收货与同城取货地址，默认地址将自动用于发布闲置与订单交接。</p>
      </div>
      <button type="button" class="addr-add" @click="goAdd">
        <el-icon :size="15"><Plus /></el-icon>
        添加地址
      </button>
    </header>

    <section class="addr-card" aria-label="收货地址列表">
      <div class="addr-table-wrap">
        <table class="addr-table">
          <thead>
            <tr>
              <th class="col-name">收货人</th>
              <th class="col-phone">电话 / 手机</th>
              <th class="col-region">所在地区</th>
              <th class="col-address">详细地址</th>
              <th class="col-actions">操作</th>
            </tr>
          </thead>

          <tbody v-if="busy && !count">
            <tr v-for="n in 3" :key="'s' + n" class="addr-row is-skeleton">
              <td v-for="c in 5" :key="c"><span class="sk-line" /></td>
            </tr>
          </tbody>

          <tbody v-else-if="count">
            <tr v-for="row in rows" :key="row.id" class="addr-row">
              <td class="cell-name" data-label="收货人">
                <span class="name-text">{{ row.receiverName || '—' }}</span>
                <span v-if="needsContact(row)" class="tag-warn">待补全</span>
              </td>

              <td class="cell-phone tabular-nums" data-label="电话/手机">
                {{ row.receiverPhone || '—' }}
              </td>

              <td class="cell-region" data-label="所在地区">{{ row.region || '—' }}</td>

              <td class="cell-address" data-label="详细地址">
                <span class="address-text">{{ row.address }}</span>
                <span v-if="is(row.isDefault)" class="tag-default">默认</span>
                <span v-if="is(row.isTop)" class="tag-top">置顶</span>
              </td>

              <td class="cell-actions" data-label="操作">
                <button type="button" class="row-action" :disabled="rowBusyId === row.id" @click="goEdit(row)">修改</button>
                <button type="button" class="row-action row-action--danger" :disabled="rowBusyId === row.id" @click="remove(row)">删除</button>
                <button type="button" class="row-action row-action--brand" :disabled="rowBusyId === row.id" @click="toggleDefault(row)">
                  {{ is(row.isDefault) ? '取消默认' : '设为默认' }}
                </button>
                <button type="button" class="row-action" :disabled="rowBusyId === row.id" @click="toggleTop(row)">
                  {{ is(row.isTop) ? '取消置顶' : '置顶' }}
                </button>
              </td>
            </tr>
          </tbody>

          <tbody v-else>
            <tr>
              <td colspan="5">
                <div class="addr-empty">
                  <span class="addr-empty-icon" aria-hidden="true">
                    <el-icon :size="24"><LocationInformation /></el-icon>
                  </span>
                  <p class="addr-empty-title">{{ loadError || '还没有保存地址' }}</p>
                  <el-button v-if="loadError" size="small" type="primary" plain @click="load">重试</el-button>
                  <el-button v-else type="primary" style="margin-top: 8px" @click="goAdd">立即添加地址</el-button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>

<style scoped>
.addr-page {
  display: flex;
  flex-direction: column;
  gap: 18px;
  max-width: 1120px;
  margin-inline: auto;
  padding-bottom: 36px;
}

.addr-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 24px;
  padding-top: 6px;
}

.addr-title {
  margin: 0;
  font-family: var(--font-display);
  font-size: 30px;
  font-weight: 800;
  letter-spacing: -0.025em;
  line-height: 1.2;
  color: var(--ink-strong);
}

.addr-add {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  flex: none;
  height: 40px;
  padding: 0 20px;
  border: 0;
  border-radius: var(--radius-pill);
  background: var(--brand);
  color: #fff;
  font-family: var(--font-ui);
  font-size: 13.5px;
  font-weight: 700;
  cursor: pointer;
  transition: background-color 0.16s ease, transform 0.12s ease;
}

.addr-add:hover {
  background: var(--brand-deep);
}

.addr-add:active {
  transform: scale(0.98);
}

.addr-card {
  border: 1.5px solid var(--line);
  border-radius: 18px;
  background: #fff;
  overflow: hidden;
}

.addr-table-wrap {
  width: 100%;
}

.addr-table {
  width: 100%;
  border-collapse: collapse;
  table-layout: fixed;
}

.addr-table th {
  padding: 13px 18px;
  background: var(--surface-2, #fbfbfb);
  border-bottom: 1px solid var(--line);
  font-size: 12px;
  font-weight: 600;
  color: var(--subtle);
  text-align: left;
  white-space: nowrap;
}

.addr-table td {
  padding: 20px 18px;
  border-bottom: 1px solid var(--line);
  font-size: 13.5px;
  line-height: 1.6;
  color: var(--ink);
  vertical-align: middle;
  overflow-wrap: anywhere;
}

.addr-row:last-child td {
  border-bottom: 0;
}

.addr-row:hover td {
  background: #fffafb;
}

.col-name { width: 12%; }
.col-phone { width: 15%; }
.col-region { width: 24%; }
.col-address { width: 27%; }
.col-actions { width: 22%; }

.cell-name {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink-strong);
}

.name-text {
  margin-right: 6px;
}

.cell-phone {
  color: var(--muted);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.cell-region {
  color: var(--muted);
}

.address-text {
  margin-right: 8px;
}

.tag-default,
.tag-top,
.tag-warn {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 7px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 700;
  white-space: nowrap;
  vertical-align: 1px;
}

.tag-default {
  background: var(--brand-soft);
  color: var(--brand);
  border: 1px solid var(--brand-line);
}

.tag-top {
  margin-left: 4px;
  background: var(--surface);
  color: var(--muted);
  border: 1px solid var(--line-strong);
}

.tag-warn {
  background: #fff7e6;
  color: #d46b08;
  border: 1px solid #ffd591;
}

.cell-actions {
  white-space: nowrap;
}

.row-action {
  padding: 2px 0;
  margin-left: 14px;
  border: 0;
  background: none;
  font-family: var(--font-ui);
  font-size: 12.5px;
  font-weight: 600;
  color: var(--muted);
  cursor: pointer;
  transition: color 0.14s ease;
}

.row-action:first-child {
  margin-left: 0;
}

.row-action:hover {
  color: var(--ink-strong);
  text-decoration: underline;
  text-underline-offset: 3px;
}

.row-action--brand {
  color: var(--brand);
}

.row-action--brand:hover {
  color: var(--brand-deep);
}

.row-action--danger {
  color: #cf1322;
}

.row-action--danger:hover {
  color: #a30f1a;
}

.is-skeleton td {
  padding: 20px 18px;
}

.sk-line {
  display: block;
  height: 12px;
  width: 72%;
  border-radius: 6px;
  background: linear-gradient(90deg, #f2f2f2 25%, #fafafa 37%, #f2f2f2 63%);
  background-size: 400% 100%;
  animation: sk 1.4s ease infinite;
}

@keyframes sk {
  0% { background-position: 100% 50%; }
  100% { background-position: 0 50%; }
}

.addr-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 46px 20px 50px;
  text-align: center;
}

.addr-empty-icon {
  display: grid;
  place-items: center;
  width: 50px;
  height: 50px;
  border-radius: 50%;
  background: var(--brand-soft);
  color: var(--brand);
}

.addr-empty-title {
  margin: 6px 0 0;
  font-size: 15px;
  font-weight: 800;
  color: var(--ink-strong);
}

@media (max-width: 860px) {
  .addr-head {
    flex-direction: column;
    align-items: flex-start;
    gap: 14px;
  }

  .addr-title {
    font-size: 26px;
  }

  .addr-table thead {
    display: none;
  }

  .addr-table,
  .addr-table tbody,
  .addr-table tr,
  .addr-table td {
    display: block;
    width: 100%;
  }

  .addr-row {
    padding: 14px 16px;
    border-bottom: 1px solid var(--line);
  }

  .addr-row:last-child {
    border-bottom: 0;
  }

  .addr-table td {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 12px;
    padding: 6px 0;
    border-bottom: 0;
    text-align: right;
  }

  .addr-table td::before {
    content: attr(data-label);
    flex: none;
    font-size: 12px;
    font-weight: 600;
    color: var(--subtle);
    text-align: left;
  }

  .cell-actions {
    justify-content: flex-end;
    padding-top: 10px;
    margin-top: 4px;
    border-top: 1px dashed var(--line);
    white-space: normal;
  }

  .cell-actions::before {
    display: none;
  }
}
</style>
