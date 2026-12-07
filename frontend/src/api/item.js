import request from './request'

/** 物品详情 */
export const getItem = (id) => request.get(`/items/${id}`)

/** 上架 / 下架 */
export const toggleShelf = (id, onShelf) =>
  request.put(`/items/${id}/shelf`, null, { params: { onShelf } })

/** 违规下架 / 审核驳回后重新发起审核 */
export const resubmitItem = (id) =>
  request.put(`/items/${id}/resubmit`)

/** 切换租赁模式：LONG_TERM 长期租赁 / ONE_TIME 一次租赁 */
export const updateRentalMode = (id, rentalMode) =>
  request.put(`/items/${id}/rental-mode`, null, { params: { rentalMode } })

/** 上传图片，file 为 File 对象；后端返回图片 URL */
export const uploadItemImage = (itemId, file) => {
  const form = new FormData()
  form.append('file', file)
  return request.post(`/items/${itemId}/images`, form, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}
