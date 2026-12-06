import { onBeforeUnmount, ref, watch } from 'vue'

/**
 * 横向轨道（分类条、商品行）的滚动控制。
 *
 * 参考站的商品行是原生横向滚动容器 + 两侧圆形箭头：
 * 箭头按可滚动余量置灰，点击按「一屏」推进，拖拽与触屏滑动保持原生。
 *
 * 轨道内容可能是异步渲染的（v-if + 接口数据），所以监听元素本身，
 * 元素一出现就挂监听与尺寸观察，元素销毁时解绑。
 */
export function useRail(step = 0.82) {
  const el = ref(null)
  const canPrev = ref(false)
  const canNext = ref(false)

  let observer = null
  let mutationObserver = null
  let attached = null
  let rafId = null
  let timerId = null

  function measure() {
    const node = el.value
    if (!node) return
    const max = node.scrollWidth - node.clientWidth
    canPrev.value = node.scrollLeft > 4
    canNext.value = max > 4 && node.scrollLeft < max - 4
  }

  function detach() {
    if (rafId != null) {
      cancelAnimationFrame(rafId)
      rafId = null
    }
    if (timerId != null) {
      clearTimeout(timerId)
      timerId = null
    }
    if (!attached) return
    attached.removeEventListener('scroll', measure)
    window.removeEventListener('resize', measure)
    observer?.disconnect()
    observer = null
    mutationObserver?.disconnect()
    mutationObserver = null
    attached = null
  }

  function attach(node) {
    detach()
    if (!node) return
    attached = node
    node.addEventListener('scroll', measure, { passive: true })
    window.addEventListener('resize', measure)
    if ('ResizeObserver' in window) {
      observer = new ResizeObserver(measure)
      observer.observe(node)
      for (const child of node.children) observer.observe(child)
    }
    if ('MutationObserver' in window) {
      mutationObserver = new MutationObserver(() => {
        if (observer) {
          for (const child of node.children) observer.observe(child)
        }
        measure()
      })
      mutationObserver.observe(node, { childList: true })
    }
    // 数据从接口回来时元素内部会再变化一次，下一帧与稍后各测一次
    rafId = requestAnimationFrame(() => {
      rafId = null
      measure()
    })
    timerId = setTimeout(() => {
      timerId = null
      measure()
    }, 260)
  }

  watch(el, (node) => attach(node), { immediate: true, flush: 'post' })
  onBeforeUnmount(detach)

  function move(dir) {
    const node = el.value
    if (!node) return
    node.scrollBy({ left: dir * node.clientWidth * step, behavior: 'smooth' })
  }

  const prev = () => move(-1)
  const next = () => move(1)

  /** 键盘：轨道获得焦点后可用左右方向键推进 */
  function onKeydown(event) {
    if (event.key === 'ArrowRight') {
      event.preventDefault()
      next()
    } else if (event.key === 'ArrowLeft') {
      event.preventDefault()
      prev()
    }
  }

  return { el, canPrev, canNext, prev, next, measure, onKeydown }
}
