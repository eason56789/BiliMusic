import { createRoot } from 'react-dom/client'
// Tailwind 层必须在样式组件之前加载:lumiere/hanabi/sonnet/machi 的布局全靠 utility class
import './host/tailwind.css'
import { FoliaHost } from './host/FoliaHost'

/**
 * Android WebView 兜底:部分 WebView 里 CSS 视口高度会塌成 0
 * (`100vh` / `height:100%` 的初始包含块高度为 0,但 window.innerHeight 是正确值),
 * 导致 #root 与舞台容器高度为 0、整页不可见。
 * 这里直接用实测像素锁死 html/body/#root 的尺寸与定位上下文,
 * 并注入 --folia-vh(1% 视口高度) 供样式里原本的 vh 使用。
 */
function syncViewportBox(): void {
  const container = document.getElementById('root')
  if (!container) return
  const width = Math.max(1, window.innerWidth || document.documentElement.clientWidth || 0)
  const height = Math.max(1, window.innerHeight || document.documentElement.clientHeight || 0)
  const w = `${width}px`
  const h = `${height}px`
  for (const el of [document.documentElement, document.body, container]) {
    el.style.width = w
    el.style.height = h
    el.style.position = 'relative'
  }
  document.documentElement.style.setProperty('--folia-vh', `${height / 100}px`)
}

function mount(): void {
  const container = document.getElementById('root')
  if (!container) throw new Error('folia-webview: #root 容器缺失')
  syncViewportBox()
  window.addEventListener('resize', syncViewportBox)
  window.visualViewport?.addEventListener('resize', syncViewportBox)
  createRoot(container).render(<FoliaHost />)
}

// 经典脚本可能被放在 <head> 注入;等待 DOM 解析完成后再挂载,避免 root 节点尚未解析。
if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', mount)
} else {
  mount()
}
