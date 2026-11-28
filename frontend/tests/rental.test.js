import { test } from 'node:test'
import assert from 'node:assert/strict'
import { rentalTotal, orderActions, availableDate } from '../src/utils/rental.js'
test('inclusive rental days and deposit',()=>assert.equal(rentalTotal(10,100,['2026-11-01','2026-11-02']),120))
test('invalid date range is not payable',()=>assert.equal(rentalTotal(10,100,['2026-11-02','2026-11-01']),null))
test('only lender can confirm',()=>{assert.deepEqual(orderActions({ownerId:1,renterId:2,status:'PENDING'},1),['confirm','reject']);assert.deepEqual(orderActions({ownerId:1,renterId:2,status:'PENDING'},3),[])})
test('reserved renter may pick or cancel',()=>assert.deepEqual(orderActions({ownerId:1,renterId:2,status:'RESERVED'},2),['pick','cancel']))
test('occupied dates cannot be selected',()=>assert.equal(availableDate('2026-11-02',[{startDate:'2026-11-01',endDate:'2026-11-05'}],[{startDate:'2026-11-02',endDate:'2026-11-03'}]),false))
