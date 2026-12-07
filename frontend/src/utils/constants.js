/**
 * 全局常量与枚举。
 *
 * 与后端 ResultCode.java、数据库中的状态字符串保持一一对应。
 * 前端不要在各页面里手写 'PENDING' 这类字面量，一律引用这里。
 */

/** 默认头像：未设置头像的用户统一使用本程序 Logo */
const DEFAULT_AVATAR = '/logo-192.png'
export function avatarUrl(url) {
  return url && String(url).trim() ? url : DEFAULT_AVATAR
}

/** 合并省市区与详细地址，避免重复前缀 */
export function formatFullAddress(region, address) {
  const r = String(region || '').trim()
  const a = String(address || '').trim()
  if (!r) return a
  if (!a) return r
  return a.startsWith(r) ? a : `${r} ${a}`
}

/** 状态中文名 + Element Plus 标签配色（全站与数据库 orders.status 严格保持一致） */
export const ORDER_STATUS_META = {
  // 四档：待我处理（橙）· 履约中（蓝）· 异常（红）· 已终结（绿/灰）
  PENDING: { label: '待确认', type: 'warning' },
  RESERVED: { label: '待支付', type: 'warning' },
  RETURNING: { label: '待验收', type: 'warning' },
  PAID: { label: '待送达', type: 'primary' },
  RENTING: { label: '租用中', type: 'primary' },
  OVERDUE: { label: '已逾期', type: 'danger' },
  DISPUTED: { label: '争议中', type: 'danger' },
  FINISHED: { label: '已完成', type: 'success' },
  REJECTED: { label: '已拒绝', type: 'info' },
  CANCELLED: { label: '已取消', type: 'info' }
}

/** 订单状态 → 色调（四档：待处理/履约中/异常/已终结） */
const ORDER_TONE = {
  PENDING: 'amber', RESERVED: 'amber', RETURNING: 'amber',
  PAID: 'blue', RENTING: 'blue',
  OVERDUE: 'red', DISPUTED: 'red',
  FINISHED: 'green', REJECTED: 'gray', CANCELLED: 'gray'
}
export const orderTone = (status) => ORDER_TONE[status] || 'gray'

/** 通知类型 → 文案与配色 */
export const NOTIFICATION_TYPE_META = {
  ORDER_CREATED: { label: '新订单', type: 'warning' },
  ORDER_APPLY: { label: '新订单', type: 'warning' },
  ORDER_APPROVED: { label: '待支付', type: 'primary' },
  ORDER_REJECTED: { label: '已关闭', type: 'info' },
  ORDER_PAID: { label: '已支付', type: 'primary' },
  ORDER_DELIVERED: { label: '已送达', type: 'success' },
  ORDER_DELIVERY_OVERDUE: { label: '逾期交货', type: 'danger' },
  ORDER_RETURNED: { label: '待验收', type: 'warning' },
  ORDER_FINISHED: { label: '已完成', type: 'success' },
  ORDER_CANCELLED: { label: '已取消', type: 'info' },
  ORDER_OVERDUE: { label: '已逾期', type: 'danger' },
  ORDER_DISPUTE: { label: '争议仲裁', type: 'danger' },
  ORDER_DISPUTE_DEDUCT: { label: '仲裁赔付', type: 'warning' },
  ORDER_DISPUTE_RESOLVED: { label: '仲裁结单', type: 'success' },
  ITEM_AUDIT: { label: '物品审核', type: 'primary' },
  REALNAME_AUDIT: { label: '实名审核', type: 'primary' }
}

/** 物品状态 */
export const ITEM_STATUS_META = {
  PENDING_REVIEW: { label: '待审核', type: 'warning' },
  ON_SHELF: { label: '已上架', type: 'success' },
  OFF_SHELF: { label: '已下架', type: 'info' },
  REJECTED_APPROVAL: { label: '审核驳回', type: 'danger' },
  DELISTED: { label: '违规下架', type: 'danger' }
}

/** 物品租赁模式（仅出租方在发布与「我的发布」可见，不向其他用户展示） */
export const RENTAL_MODE = {
  LONG_TERM: 'LONG_TERM',
  ONE_TIME: 'ONE_TIME'
}

export const RENTAL_MODE_META = {
  LONG_TERM: { label: '长期租赁', shortLabel: '长期', desc: '租用归还后自动恢复待出租，可循环出租' },
  ONE_TIME: { label: '一次租赁', shortLabel: '一次', desc: '完成一次租用归还后自动下架' }
}

/** 物品出租状态（优先反映进行中的租借订单，其次反映上下架/审核状态） */
export function itemRentalStatusMeta(item) {
  if (!item) return { label: '待出租', tone: 'green' }
  const active = item.activeOrderStatus
  if (active === 'RENTING') return { label: '出租中', tone: 'blue' }
  if (active === 'PAID') return { label: '待送达', tone: 'blue' }
  if (active === 'RESERVED') return { label: '待支付', tone: 'amber' }
  if (active === 'RETURNING') return { label: '待验收', tone: 'amber' }
  if (active === 'OVERDUE') return { label: '已逾期', tone: 'red' }
  if (active === 'DISPUTED') return { label: '争议中', tone: 'red' }
  if (item.rented) return { label: '已出租', tone: 'blue' }
  switch (item.status) {
    case 'PENDING_REVIEW': return { label: '待审核', tone: 'amber' }
    case 'REJECTED_APPROVAL': return { label: '审核驳回', tone: 'red' }
    case 'OFF_SHELF': return { label: '已下架', tone: 'gray' }
    case 'DELISTED': return { label: '违规下架', tone: 'red' }
    default: return { label: '待出租', tone: 'green' }
  }
}

/** 实名认证状态 */
export const REALNAME_STATUS_META = {
  NONE: { label: '未提交', type: 'info' },
  PENDING: { label: '待审核', type: 'warning' },
  APPROVED: { label: '已通过', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' }
}

/** 用户状态 */
export const USER_STATUS_META = {
  NORMAL: { label: '正常', type: 'success' },
  BANNED: { label: '已封禁', type: 'danger' }
}

/** 钱包流水类型 */
export const WALLET_TYPE_META = {
  RECHARGE: '充值',
  RENT_PAY: '支付租金',
  RENT_REFUND: '退还租金',
  RENT_INCOME: '租金收入',
  OVERDUE_FEE: '逾期归还费用',
  OVERDUE_INCOME: '逾期归还收入',
  DEPOSIT_FREEZE: '冻结押金',
  DEPOSIT_REFUND: '退还押金',
  DEPOSIT_DEDUCT: '扣除押金'
}

/** 订单操作类型 → 中文，用于按钮文案 */
export const ORDER_ACTION_LABEL = {
  pay: '去支付',
  deliver: '已送达',
  cancel: '取消订单',
  return: '已归还',
  finish: '确认完好',
  dispute: '登记损坏'
}

/** 后台与筛选器使用的现行订单状态（不含已移除的审批阶段） */
export const ACTIVE_ORDER_STATUS_KEYS = ['RESERVED', 'PAID', 'RENTING', 'RETURNING', 'OVERDUE', 'DISPUTED', 'FINISHED', 'CANCELLED']

/** 信用分区间 → 展示文案 */
/** 信用分区间（规格：≥90 优秀、80–89 良好、60–79 一般、<60 受限） */
export function creditLevel(score) {
  const n = Number(score) || 0
  if (n >= 90) return { label: '优秀', type: 'success' }
  if (n >= 80) return { label: '良好', type: 'primary' }
  if (n >= 60) return { label: '一般', type: 'warning' }
  return { label: '受限', type: 'danger' }
}
