import { createRoot } from 'react-dom/client'
import { FoliaHost } from './host/FoliaHost'

function mount(): void {
  const container = document.getElementById('root')
  if (!container) throw new Error('folia-webview: #root 容器缺失')
  createRoot(container).render(<FoliaHost />)
}

// 经典脚本可能被放在 <head> 注入;等待 DOM 解析完成后再挂载,避免 root 节点尚未解析。
if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', mount)
} else {
  mount()
}
