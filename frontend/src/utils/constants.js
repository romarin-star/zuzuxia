/**
 * 全局常量与枚举。
 *
 * 与后端 ResultCode.java、数据库中的状态字符串保持一一对应。
 * 前端不要在各页面里手写 'PENDING' 这类字面量，一律引用这里。
 */

/** 订单状态 */
export const ORDER_STATUS = {
  PENDING: 'PENDING',
  REJECTED: 'REJECTED',
  CANCELLED: 'CANCELLED',
  RESERVED: 'RESERVED',
  PAID: 'PAID',
  RENTING: 'RENTING',
  RETURNING: 'RETURNING',
  OVERDUE: 'OVERDUE',
  DISPUTED: 'DISPUTED',
  FINISHED: 'FINISHED'
}

/** 状态中文名 + Element Plus 标签配色 */
export const ORDER_STATUS_META = {
  // 四档：待我处理（橙）· 履约中（蓝）· 异常（红）· 已终结（绿/灰）
  PENDING: { label: '待审批', type: 'warning' },
  RESERVED: { label: '待支付', type: 'warning' },
  RETURNING: { label: '待验收', type: 'warning' },
  PAID: { label: '待交付', type: 'primary' },
  RENTING: { label: '租赁中', type: 'primary' },
  OVERDUE: { label: '已逾期', type: 'danger' },
  DISPUTED: { label: '争议中', type: 'danger' },
  FINISHED: { label: '已完成', type: 'success' },
  REJECTED: { label: '已拒绝', type: 'info' },
  CANCELLED: { label: '已取消', type: 'info' }
}

/** 订单状态 → 色调（四档：待处理/履约中/异常/已终结） */
export const ORDER_TONE = {
  PENDING: 'amber', RESERVED: 'amber', RETURNING: 'amber',
  PAID: 'blue', RENTING: 'blue',
  OVERDUE: 'red', DISPUTED: 'red',
  FINISHED: 'green', REJECTED: 'gray', CANCELLED: 'gray'
}
export const orderTone = (status) => ORDER_TONE[status] || 'gray'

/** 通知类型 → 文案与配色 */
export const NOTIFICATION_TYPE_META = {
  ORDER_APPLY: { label: '新申请', type: 'warning' },
  ORDER_APPROVED: { label: '已同意', type: 'primary' },
  ORDER_REJECTED: { label: '已拒绝', type: 'info' },
  ORDER_PAID: { label: '已支付', type: 'primary' },
  ORDER_PICKED: { label: '已交付', type: 'success' },
  ORDER_RETURNED: { label: '待验收', type: 'warning' },
  ORDER_FINISHED: { label: '已完成', type: 'success' },
  ORDER_CANCELLED: { label: '已取消', type: 'info' },
  ORDER_OVERDUE: { label: '已逾期', type: 'danger' },
  ORDER_DISPUTE: { label: '争议', type: 'danger' },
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
  DEPOSIT_FREEZE: '冻结押金',
  DEPOSIT_REFUND: '退还押金',
  DEPOSIT_DEDUCT: '扣除押金'
}

/** 订单操作类型 → 中文，用于按钮文案 */
export const ORDER_ACTION_LABEL = {
  confirm: '同意出租',
  reject: '拒绝',
  pay: '去支付',
  cancel: '取消',
  pick: '确认取件',
  return: '发起归还',
  finish: '确认验收',
  dispute: '登记损坏'
}

/** 信用分区间 → 展示文案 */
/** 信用分区间（规格：≥90 优秀、80–89 良好、60–79 一般、<60 受限） */
export function creditLevel(score) {
  const n = Number(score) || 0
  if (n >= 90) return { label: '优秀', type: 'success' }
  if (n >= 80) return { label: '良好', type: 'primary' }
  if (n >= 60) return { label: '一般', type: 'warning' }
  return { label: '受限', type: 'danger' }
}
