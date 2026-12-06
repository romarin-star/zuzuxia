export function rentalTotal(price, deposit, dates) {
  if (!dates?.[0] || !dates?.[1]) return null
  const p = Number(price)
  const dep = Number(deposit)
  if (!Number.isFinite(p) || !Number.isFinite(dep)) return null
  const days = Math.round((Date.parse(dates[1]) - Date.parse(dates[0])) / 86400000) + 1
  return Number.isFinite(days) && days > 0 ? (Math.round(p * 100) * days + Math.round(dep * 100)) / 100 : null
}

export function orderActions(order, userId) {
  const isOwner = Number(order.ownerId) === Number(userId)
  const isRenter = Number(order.renterId) === Number(userId)
  if (!isOwner && !isRenter) return []
  const s = order.status
  if (s === 'RESERVED') return isRenter ? ['pay', 'cancel'] : []
  if (s === 'PAID') return isOwner ? ['deliver'] : ['cancel']
  if (s === 'RENTING' || s === 'OVERDUE') return isRenter ? ['return'] : []
  if (s === 'RETURNING') return isOwner ? ['finish', 'dispute'] : []
  return []
}

export function availableDate(date, periods, occupied = [], allTimeRentable = false) {
  const inOccupied = occupied.some((p) => date >= p.startDate && date <= p.endDate)
  if (inOccupied) return false
  if (allTimeRentable) return true
  return periods.some((p) => date >= p.startDate && date <= p.endDate)
}

export function isDateRangeAvailable(startDate, endDate, periods, occupied = [], minDate = '', allTimeRentable = false) {
  if (!startDate || !endDate || startDate > endDate) return false
  if (minDate && startDate < minDate) return false
  const start = Date.parse(startDate)
  const end = Date.parse(endDate)
  if (!Number.isFinite(start) || !Number.isFinite(end)) return false
  const totalDays = Math.round((end - start) / 86400000) + 1
  if (totalDays <= 0 || totalDays > 730) return false
  for (let i = 0; i < totalDays; i++) {
    const d = new Date(start + i * 86400000).toISOString().slice(0, 10)
    if (!availableDate(d, periods, occupied, allTimeRentable)) return false
  }
  return true
}
