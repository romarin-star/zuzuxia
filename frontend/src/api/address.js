import request from './request'

/** 地址簿：收件人、电话、所在地区、详细地址、邮编与默认/置顶标记 */

export const listAddresses = () => request.get('/addresses')

export const saveAddress = (data) => request.post('/addresses', data)

export const updateAddress = (id, data) => request.put(`/addresses/${id}`, data)

export const deleteAddress = (id) => request.delete(`/addresses/${id}`)

export const setDefaultAddress = (id, on = true) =>
  request.put(`/addresses/${id}/default`, null, { params: { on } })

export const setTopAddress = (id, on = true) =>
  request.put(`/addresses/${id}/top`, null, { params: { on } })
