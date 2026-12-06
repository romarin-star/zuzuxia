/** 展示层格式化工具 */

const pad2 = (n) => String(n).padStart(2, '0')
const WEEK = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

function startOfDay(ts) {
  const d = new Date(ts)
  d.setHours(0, 0, 0, 0)
  return d.getTime()
}

/** 会话列表时间：今天 HH:mm / 昨天 / 周几 / MM/DD */
export function formatConvTime(ts) {
  if (!ts) return ''
  const d = new Date(ts)
  if (Number.isNaN(d.getTime())) return ''
  const dayDiff = Math.round((startOfDay(Date.now()) - startOfDay(d.getTime())) / 86400000)
  if (dayDiff === 0) return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`
  if (dayDiff === 1) return '昨天'
  if (dayDiff >= 2 && dayDiff < 7) return WEEK[d.getDay()]
  return `${pad2(d.getMonth() + 1)}/${pad2(d.getDate())}`
}

/** 消息流时间分割线 */
export function formatDivider(ts) {
  if (!ts) return ''
  const d = new Date(ts)
  if (Number.isNaN(d.getTime())) return ''
  const dayDiff = Math.round((startOfDay(Date.now()) - startOfDay(d.getTime())) / 86400000)
  const hm = `${pad2(d.getHours())}:${pad2(d.getMinutes())}`
  if (dayDiff === 0) return hm
  if (dayDiff === 1) return `昨天 ${hm}`
  if (dayDiff >= 2 && dayDiff < 7) return `${WEEK[d.getDay()]} ${hm}`
  return `${d.getFullYear()}/${pad2(d.getMonth() + 1)}/${pad2(d.getDate())} ${hm}`
}

/** 会话列表的消息预览 */
export function previewOf(message, currentUserId = null) {
  if (!message) return { tag: '', text: '暂无消息' }
  if (message.recalled) {
    const isSelf =
      currentUserId != null &&
      message.recalledBy != null &&
      Number(message.recalledBy) === Number(currentUserId)
    return {
      tag: '',
      text: isSelf ? '你撤回了一条消息' : `${shortName(message.recalledByName) || '对方'} 撤回了一条消息`,
    }
  }
  switch (message.type) {
    case 'image':
      return { tag: '[图片] ', text: '' }
    case 'product':
      return { tag: '[物品] ', text: message.payload?.title || '' }
    case 'order':
      return { tag: '[租借单] ', text: message.payload?.orderId || '' }
    case 'contract':
      return { tag: '[合同] ', text: message.payload?.itemTitle || '租赁合同已生效' }
    default:
      return { tag: '', text: message.text || '' }
  }
}

/** 对方在消息里显示的名字：取「·」之后的部分，如「光影影像租赁 · 小满」→「小满」 */
export function shortName(name) {
  if (!name) return ''
  const parts = name.split('·')
  return parts.length > 1 ? parts[parts.length - 1].trim() : name
}
