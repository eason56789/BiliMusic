/**
 * folia 样式冒烟(CDP)
 *
 * 用法:
 *   node cdp-styles.mjs file:///.../index.html [style,style,...]
 *
 * 与旧版的差别:
 *  - 打开 SwiftShader WebGL(pixi.js 8 / three 0.185 需要 WebGL2),否则 pixi/three 舞台必然建不起来;
 *  - 收集 Runtime.exceptionThrown + Log.entryAdded + console error/warning,逐样式分类;
 *  - 除元素数外,额外上报 canvas 数量 / canvas 像素尺寸;
 *  - 样式列表可由命令行传入,默认跑全量 17 项。
 */
import { spawn } from 'node:child_process'
import { setTimeout as sleep } from 'node:timers/promises'

const PORT = 9335 + Math.floor(Math.random() * 200)
const URL = process.argv[2]
const ALL = ['pv', 'partita', 'claddagh', 'still', 'tempera', 'jizura', 'classic', 'cadenza',
  'fume', 'cappella', 'monet', 'pendolo', 'lumiere', 'hanabi', 'nebbia', 'sonnet', 'machi']
const STYLES = process.argv[3] ? process.argv[3].split(',').map((s) => s.trim()).filter(Boolean) : ALL

const chrome = spawn('chromium', [
  '--headless=new',
  '--no-sandbox',
  '--disable-dev-shm-usage',
  '--use-gl=angle',
  '--use-angle=swiftshader',
  '--enable-unsafe-swiftshader',
  '--enable-webgl',
  '--ignore-gpu-blocklist',
  `--remote-debugging-port=${PORT}`,
  'about:blank'
], { stdio: 'ignore' })

await sleep(1500)
// 冷启动 + SwiftShader 初始化可能较慢:轮询 /json 直到端口就绪(最多 20s)
let list = null
for (let i = 0; i < 40; i++) {
  try {
    list = await fetch(`http://127.0.0.1:${PORT}/json`).then((r) => r.json())
    if (list?.length) break
  } catch {
    await sleep(500)
  }
}
if (!list?.length) {
  console.error('chromium 未就绪(CDP 端口无响应)')
  chrome.kill()
  process.exit(2)
}
const ws = new WebSocket(list.find((t) => t.type === 'page').webSocketDebuggerUrl)

let id = 0
const pend = new Map()
const errors = []

ws.addEventListener('message', (ev) => {
  const m = JSON.parse(ev.data)
  if (m.id && pend.has(m.id)) {
    pend.get(m.id)(m.result)
    pend.delete(m.id)
  }
  if (m.method === 'Runtime.exceptionThrown') {
    const e = m.params.exceptionDetails
    errors.push('EXC ' + (e.exception?.description || e.text || '').split('\n')[0])
  }
  if (m.method === 'Runtime.consoleAPICalled' && (m.params.type === 'error' || m.params.type === 'warning')) {
    const txt = (m.params.args || []).map((a) => a.value ?? a.description ?? '').join(' ')
    errors.push(m.params.type.toUpperCase() + ' ' + txt.split('\n')[0])
  }
  if (m.method === 'Log.entryAdded' && m.params.entry.level === 'error') {
    errors.push('LOG ' + (m.params.entry.text || '').split('\n')[0])
  }
})

const send = (method, params = {}) =>
  new Promise((res) => {
    const i = ++id
    pend.set(i, res)
    ws.send(JSON.stringify({ id: i, method, params }))
  })

const evalExpr = async (expr) => {
  const r = await send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true })
  return r.result?.value
}

await new Promise((r) => ws.addEventListener('open', r))
await send('Runtime.enable')
await send('Log.enable')
await send('Page.enable')
await send('Page.navigate', { url: URL })
await sleep(3000)

const webgl = await evalExpr(`(() => {
  try {
    const c = document.createElement('canvas')
    const gl2 = c.getContext('webgl2')
    const gl1 = c.getContext('webgl')
    const dbg = (gl2 || gl1) && (gl2 || gl1).getExtension('WEBGL_debug_renderer_info')
    return { webgl2: !!gl2, webgl1: !!gl1, renderer: dbg ? (gl2 || gl1).getParameter(dbg.UNMASKED_RENDERER_WEBGL) : null }
  } catch (e) { return { error: String(e) } }
})()`)
console.log('webgl:', JSON.stringify(webgl))

const ready = await evalExpr('typeof window.Folia === "object" && typeof window.Folia.setStyle === "function"')
console.log('window.Folia ready:', ready)

await evalExpr(`window.Folia.setLyrics({
  lines: [
    { timeMs: 0, text: 'まだ何もない夜に', wordTimes: [0,300,600,900,1200,1500,1800,2100],
      words: [{ text: 'まだ', timeMs: 0, endMs: 300 },{ text: '何も', timeMs: 300, endMs: 700 },
              { text: 'ない', timeMs: 700, endMs: 1100 },{ text: '夜に', timeMs: 1100, endMs: 2100 }],
      trans: '在这什么都还没有的夜里' },
    { timeMs: 2400, text: '言葉を並べてみても', wordTimes: [2400,2700,3000,3300,3600,3900,4200],
      words: [{ text: '言葉', timeMs: 2400, endMs: 3000 },{ text: 'を', timeMs: 3000, endMs: 3300 },
              { text: '並べて', timeMs: 3300, endMs: 3900 },{ text: 'みても', timeMs: 3900, endMs: 4800 }],
      trans: '把词语排列起来也好' }
  ],
  positionMs: 3000, playing: true, durationMs: 12000
})`)
await evalExpr(`window.Folia.setMeta && window.Folia.setMeta({ title: 'テスト', artist: 'テスト歌手', coverUrl: null })`)

const rows = []
for (const s of STYLES) {
  errors.length = 0
  await evalExpr(`window.Folia.setStyle(${JSON.stringify(s)})`)
  await sleep(2400) // pixi/three 建上下文 + 首帧需要时间
  const info = await evalExpr(`(() => {
    const root = document.getElementById('root')
    const cv = [...root.querySelectorAll('canvas')]
    return {
      els: root.querySelectorAll('*').length,
      canvas: cv.length,
      canvasSizes: cv.map(c => c.width + 'x' + c.height).slice(0, 4),
      text: (root.innerText || '').replace(/\\s+/g, ' ').slice(0, 60)
    }
  })()`)
  rows.push({ style: s, ...info, errors: errors.slice(0, 2) })
  console.log(
    `${s.padEnd(10)} els=${String(info.els).padStart(4)} canvas=${info.canvas} size=${(info.canvasSizes || []).join('/')}` +
    (info.text ? ` text="${info.text}"` : '') +
    (errors.length ? `\n    !! ${errors.slice(0, 2).join('\n    !! ')}` : '')
  )
}

console.log('\n--- summary ---')
const UNAVAILABLE = new Set(['pv', 'tempera'])
for (const r of rows) {
  // pv / tempera 由桌面自研 FluentUI 舞台承载,手机端按设计渲染「不可用」占位:
  // 占位文本里带「不可用」即视为符合预期,不当作失败。
  const placeholder = r.text.includes('不可用')
  const ok = r.canvas > 0 || (r.els > 8 && !placeholder)
  const tag = UNAVAILABLE.has(r.style)
    ? (placeholder ? 'N/A ' : 'FAIL')
    : (ok ? 'OK  ' : 'FAIL')
  console.log(`${tag} ${r.style} (canvas=${r.canvas}, els=${r.els}, errors=${r.errors.length})`)
}
chrome.kill()
process.exit(0)