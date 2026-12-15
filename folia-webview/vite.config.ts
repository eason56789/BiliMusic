import { defineConfig, type Plugin } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { fileURLToPath, URL } from 'node:url'
import fs from 'node:fs'

/**
 * 把 Vite 默认注入的 <script type="module"> 改写为经典 <script src>。
 * iife 产物本身已无顶层 import/export,file:// 源下经典脚本不受 module CORS 拦截。
 */
const classicScript: Plugin = {
  name: 'folia-classic-script',
  closeBundle() {
    const htmlPath = fileURLToPath(new URL('../app/src/main/assets/folia/index.html', import.meta.url))
    if (!fs.existsSync(htmlPath)) return
    let html = fs.readFileSync(htmlPath, 'utf8')
    const m = html.match(/<script[^>]*type="module"[^>]*src="([^"]+)"[^>]*><\/script>/)
    if (m) {
      const classic = `<script src="${m[1]}"></script>`
      html = html.replace(m[0], '')
      // 经典脚本挪到 #root 之后,保证挂载时 DOM 已就绪
      html = html.replace(/<div id="root"><\/div>/, `<div id="root"></div>\n    ${classic}`)
    }
    fs.writeFileSync(htmlPath, html)
  }
}

/**
 * folia-webview 构建配置
 *
 * 产物直接落到 Android 工程 assets: app/src/main/assets/folia/
 * 由 WebView 以 file:///android_asset/folia/index.html 加载,
 * 因此 base 必须用相对路径 './',资源 URL 不能带绝对根路径。
 */
export default defineConfig({
  plugins: [react(), tailwindcss(), classicScript],
  base: './',
  resolve: {
    alias: {
      // 桌面端 @shared/types(LyricLine / Settings)在 WebView 里用本地 shim 替代
      '@shared/types': fileURLToPath(new URL('./src/host/sharedTypes.ts', import.meta.url))
    }
  },
  build: {
    outDir: '../app/src/main/assets/folia',
    emptyOutDir: true,
    target: 'es2020',
    sourcemap: false,
    chunkSizeWarningLimit: 2000,
    // WebView 以 file:///android_asset/ 加载:file:// 源下 ES module 子资源会被
    // CORS(opaque origin)拦截。这里打成单文件经典脚本(iife),关闭 module preload
    // 与动态分包,动态 import 由 inlineDynamicImports 内联为静态加载。
    modulePreload: false,
    rollupOptions: {
      output: {
        format: 'iife',
        inlineDynamicImports: true,
        entryFileNames: 'assets/folia.js',
        assetFileNames: 'assets/[name]-[hash][extname]'
      }
    }
  },
  server: {
    host: '127.0.0.1',
    port: 5199
  }
})
