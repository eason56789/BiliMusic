/**
 * folia 画面级冒烟(CDP + 截图):证明样式真的在画、并且跟随进度变化
 *
 * 用法: node cdp-shots.mjs file:///.../index.html outDir [style,style,...]
 *
 * 对每个样式:在 positionMs=A 截一张,在 positionMs=B 截一张,输出 PNG 到 outDir,
 * 由外部脚本比较两张图的差异(差异越大说明确实在按时间推进)。
 */
import { spawn } from 'node:child_process'
import { setTimeout as sleep } from 'node:timers/promises'
import fs from 'node:fs'
import path from 'node:path'

const PORT = 9900 + Math.floor(Math.random() * 90)
const URL = process.argv[2]
const OUT = process.argv[3] || './shots'
const STYLES = (process.argv[4] || 'classic,partita,claddagh,still,cadenza,fume,cappella,monet,pendolo,nebbia,lumiere,hanabi,sonnet,machi,jizura')
  .split(',').map((s) => s.trim()).filter(Boolean)

fs.mkdirSync(OUT, { recursive: true })

const chrome = spawn('chromium', [
  '--headless=new', '--no-sandbox', '--disable-dev-shm-usage',
  '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader',
  '--window-size=720,1280',
  `--remote-debugging-port=${PORT}`, 'about:blank'
], { stdio: 'ignore' })

let list = null
for (let i = 0; i < 40; i++) {
  try {
    list = await fetch(`http://127.0.0.1:${PORT}/json`).then((r) => r.json())
    if (list?.length) break
  } catch { await sleep(500) }
}
if (!list?.length) { console.error('chromium 未就绪'); process.exit(2) }

const ws = new WebSocket(list.find((t) => t.type === 'page').webSocketDebuggerUrl)
let id = 0
const pend = new Map()
const errs = []
ws.addEventListener('message', (ev) => {
  const m = JSON.parse(ev.data)
  if (m.id && pend.has(m.id)) { pend.get(m.id)(m.result); pend.delete(m.id) }
  if (m.method === 'Runtime.exceptionThrown') errs.push((m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text || '').split('\n')[0])
  if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'error') errs.push(m.params.args.map((a) => a.value ?? a.description ?? '').join(' ').split('\n')[0])
})
const send = (method, params = {}) => new Promise((res) => { const i = ++id; pend.set(i, res); ws.send(JSON.stringify({ id: i, method, params })) })
const ev = async (e) => {
  const r = await send('Runtime.evaluate', { expression: e, returnByValue: true, awaitPromise: true })
  return r.result?.value
}
const shot = async (file) => {
  const r = await send('Page.captureScreenshot', { format: 'png' })
  fs.writeFileSync(file, Buffer.from(r.data, 'base64'))
}

await new Promise((r) => ws.addEventListener('open', r))
await send('Runtime.enable'); await send('Page.enable')
await send('Emulation.setDeviceMetricsOverride', { width: 720, height: 1280, deviceScaleFactor: 1, mobile: true })
await send('Page.navigate', { url: URL }); await sleep(2500)

const lines = [
  { timeMs: 0, endMs: 2400, text: 'まだ何もない夜に', words: [{ text: 'まだ', timeMs: 0, endMs: 600 }, { text: '何も', timeMs: 600, endMs: 1200 }, { text: 'ない', timeMs: 1200, endMs: 1800 }, { text: '夜に', timeMs: 1800, endMs: 2400 }], trans: '在这什么都还没有的夜里' },
  { timeMs: 2400, endMs: 4800, text: '言葉を並べてみても', words: [{ text: '言葉', timeMs: 2400, endMs: 3000 }, { text: 'を', timeMs: 3000, endMs: 3300 }, { text: '並べて', timeMs: 3300, endMs: 3900 }, { text: 'みても', timeMs: 3900, endMs: 4800 }], trans: '把词语排列起来也好' },
  { timeMs: 4800, endMs: 7200, text: '呼吸を合わせた', words: [{ text: '呼吸', timeMs: 4800, endMs: 5400 }, { text: 'を', timeMs: 5400, endMs: 5700 }, { text: '合わせた', timeMs: 5700, endMs: 7200 }], trans: '我们的呼吸合上了' },
  { timeMs: 7200, endMs: 9600, text: 'この一瞬だけ', words: [{ text: 'この', timeMs: 7200, endMs: 7800 }, { text: '一瞬', timeMs: 7800, endMs: 8400 }, { text: 'だけ', timeMs: 8400, endMs: 9600 }], trans: '只有这一瞬间' }
]

await ev(`window.Folia.setMeta({title:'テスト曲',artist:'アーティスト',coverUrl:null})`)
await ev(`window.Folia.setTuning({fontScale:1,lineSpacing:1,showTranslation:true})`)

const rows = []
for (const s of STYLES) {
  errs.length = 0
  await ev(`window.Folia.setLyrics(${JSON.stringify({ lines, positionMs: 2600, playing: true, durationMs: 12000 })})`)
  await ev(`window.Folia.setStyle(${JSON.stringify(s)})`)
  await sleep(2600)
  const a = path.join(OUT, `${s}-a.png`)
  const b = path.join(OUT, `${s}-b.png`)
  await shot(a)
  await ev(`window.Folia.setPosition(4600)`)
  await sleep(1200)
  await ev(`window.Folia.setPosition(4700)`)
  await sleep(700)
  await shot(b)
  const info = await ev(`(()=>{const r=document.getElementById('root');const cv=[...r.querySelectorAll('canvas')];return {els:r.querySelectorAll('*').length,canvas:cv.length,size:cv.map(c=>c.width+'x'+c.height).join('/')}})()`)
  rows.push({ s, ...info, err: errs[0] ?? '' })
  console.log(`${s.padEnd(9)} els=${String(info.els).padStart(3)} canvas=${info.canvas} size=${info.size}${errs[0] ? ' ERR=' + errs[0].slice(0, 70) : ''}`)
}

fs.writeFileSync(path.join(OUT, 'report.json'), JSON.stringify(rows, null, 2))
chrome.kill()
process.exit(0)