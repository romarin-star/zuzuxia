import request from './request'

/** 账号设置相关接口：资料、密码、实名认证、头像 */

export const updateProfile = (data) => request.put('/user/profile', data)

export const updatePassword = (data) => request.put('/user/password', data)

export const getRealname = () => request.get('/user/realname')

export const submitRealname = (data) => request.post('/user/realname', data)

/** 上传头像：后端裁成 512×512 的 png，返回最新用户信息 */
export const uploadAvatar = (file) => {
  const form = new FormData()
  form.append('file', file)
  return request.post('/user/avatar', form, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

/** 移除头像，回落到昵称首字 */
export const removeAvatar = () => request.delete('/user/avatar')
