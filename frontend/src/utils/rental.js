export function rentalTotal(price, deposit, dates) {
  if (!dates?.[0] || !dates?.[1]) return null
  const days = (Date.parse(dates[1])-Date.parse(dates[0]))/86400000+1
  return Number.isFinite(days)&&days>0 ? (Math.round(Number(price)*100)*days+Math.round(Number(deposit)*100))/100 : null
}
export function orderActions(order,userId) {
  if(Number(order.ownerId)===Number(userId)) return ({PENDING:['confirm','reject'],RETURNING:['finish']})[order.status]||[]
  if(Number(order.renterId)===Number(userId)) return ({PENDING:['cancel'],RESERVED:['pick','cancel'],RENTING:['return']})[order.status]||[]
  return []
}
export function availableDate(date,periods,occupied=[]) {
  return periods.some(p=>date>=p.startDate&&date<=p.endDate)&&!occupied.some(p=>date>=p.startDate&&date<=p.endDate)
}
