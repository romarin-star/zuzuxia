export function rentalTotal(price, deposit, dates) {
  if (!dates?.[0] || !dates?.[1]) return null
  const days = (Date.parse(dates[1])-Date.parse(dates[0]))/86400000+1
  return Number.isFinite(days)&&days>0 ? (Math.round(Number(price)*100)*days+Math.round(Number(deposit)*100))/100 : null
}
export function orderActions(order,userId) {
  const isOwner = Number(order.ownerId)===Number(userId)
  const isRenter = Number(order.renterId)===Number(userId)
  if(!isOwner && !isRenter) return []
  const s = order.status
  if(s==='PENDING') return isOwner ? ['confirm','reject'] : ['cancel']
  if(s==='RESERVED') return isRenter ? ['pay','cancel'] : []
  if(s==='PAID') return isRenter ? ['cancel'] : []
  if(s==='RENTING' || s==='OVERDUE') return isRenter ? ['return'] : []
  if(s==='RETURNING') return isOwner ? ['finish','dispute'] : ['dispute']
  return []
}
export function availableDate(date,periods,occupied=[]) {
  return periods.some(p=>date>=p.startDate&&date<=p.endDate)&&!occupied.some(p=>date>=p.startDate&&date<=p.endDate)
}
