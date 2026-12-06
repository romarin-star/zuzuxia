import { test } from 'node:test'
import assert from 'node:assert/strict'
import { rentalTotal, orderActions, availableDate, isDateRangeAvailable } from '../src/utils/rental.js'

test('inclusive rental days and deposit', () => assert.equal(rentalTotal(10, 100, ['2026-11-01', '2026-11-02']), 120))
test('invalid date range or price is not payable', () => {
  assert.equal(rentalTotal(10, 100, ['2026-11-02', '2026-11-01']), null)
  assert.equal(rentalTotal('bad', 100, ['2026-11-01', '2026-11-02']), null)
})
test('approval actions (PENDING confirm/reject) are removed', () => {
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'PENDING' }, 1), [])
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'PENDING' }, 2), [])
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'PENDING' }, 3), [])
})
test('reserved renter pays, paid lender delivers, renting renter returns, returning owner finishes', () => {
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'RESERVED' }, 2), ['pay', 'cancel'])
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'RESERVED' }, 1), [])
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'PAID' }, 1), ['deliver'])
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'PAID' }, 2), ['cancel'])
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'RENTING' }, 2), ['return'])
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'OVERDUE' }, 2), ['return'])
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'RETURNING' }, 1), ['finish', 'dispute'])
  assert.deepEqual(orderActions({ ownerId: 1, renterId: 2, status: 'RETURNING' }, 2), [])
})
test('occupied dates and ranges spanning occupied gaps cannot be selected', () => {
  const periods = [{ startDate: '2026-11-01', endDate: '2026-11-10' }]
  const occupied = [{ startDate: '2026-11-04', endDate: '2026-11-05' }]
  assert.equal(availableDate('2026-11-04', periods, occupied), false)
  assert.equal(isDateRangeAvailable('2026-11-02', '2026-11-07', periods, occupied, '2026-11-01'), false)
  assert.equal(isDateRangeAvailable('2026-11-01', '2026-11-03', periods, occupied, '2026-11-02'), false)
  assert.equal(isDateRangeAvailable('2026-11-06', '2026-11-09', periods, occupied, '2026-11-02'), true)
})
test('allTimeRentable allows any non-occupied date >= minDate without explicit periods', () => {
  const occupied = [{ startDate: '2026-12-15', endDate: '2026-12-16' }]
  assert.equal(availableDate('2026-12-10', [], occupied, true), true)
  assert.equal(availableDate('2026-12-15', [], occupied, true), false)
  assert.equal(isDateRangeAvailable('2026-12-10', '2026-12-14', [], occupied, '2026-12-06', true), true)
  assert.equal(isDateRangeAvailable('2026-12-14', '2026-12-17', [], occupied, '2026-12-06', true), false)
})
