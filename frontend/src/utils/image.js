/**
 * 图片预处理小工具。
 *
 * 头像上传前在浏览器里先摆正、裁方、缩放：
 *   - 浏览器解码 JPEG 时会自动套用 EXIF 方向，比后端 ImageIO 直接读更可靠
 *   - 先把大图压到 512px，减少上传体积与后端压力
 * 处理失败时退回原文件，由后端做同样的裁剪兜底。
 */
export async function toSquareImage(file, edge = 512) {
  try {
    const bitmap = await loadBitmap(file)
    const side = Math.min(bitmap.width, bitmap.height)
    const sx = (bitmap.width - side) / 2
    const sy = (bitmap.height - side) / 2

    const canvas = document.createElement('canvas')
    canvas.width = canvas.height = edge
    const ctx = canvas.getContext('2d')
    ctx.imageSmoothingEnabled = true
    ctx.imageSmoothingQuality = 'high'
    ctx.drawImage(bitmap, sx, sy, side, side, 0, 0, edge, edge)
    bitmap.close?.()

    const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/png'))
    return blob ? new File([blob], 'avatar.png', { type: 'image/png' }) : file
  } catch {
    return file
  }
}

function loadBitmap(file) {
  if (typeof createImageBitmap === 'function') {
    return createImageBitmap(file, { imageOrientation: 'from-image' })
  }
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file)
    const img = new Image()
    img.onload = () => {
      URL.revokeObjectURL(url)
      resolve(img)
    }
    img.onerror = () => {
      URL.revokeObjectURL(url)
      reject(new Error('图片解码失败'))
    }
    img.src = url
  })
}
