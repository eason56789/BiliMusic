/**
 * folia 桥接冒烟(CDP):验证 window.Folia 的整套契约
 *
 * 用法: node cdp-smoke.mjs file:///.../index.html
 *
 * 覆盖:
 *  1. setMeta / setLyrics(带 words 起止 + trans 译文)/ setPosition / setPlaying;
 *  2. setTuning(字号、译文开关)/ setJizura(情绪、风格);
 *  3. getStyleStatus 的 17 项可用性;
 *  4. 不可用样式(pv / tempera)必须渲染明确占位,而不是静默回退 classic;
 *  5. 逐字推进 + 译文是否真的进了样式。
 */
import { spawn } from 'node:child_process'
import { setTimeout as sleep } from 'node:timers/promises'

const PORT = 9700 + Math.floor(Math.random() * 200)
const URL = process.argv[2]

const chrome = spawn('chromium', [
  '--headless=new',
  '--no-sandbox',
  '--disable-dev-shm-usage',
  '--use-gl=angle',
  '--use-angle=swiftshader',
  '--enable-unsafe-swiftshader',
  `--remote-debugging-port=${PORT}`,
  'about:blank'
], { stdio: 'ignore' })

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
  console.error('chromium 未就绪')
  process.exit(2)
}

const ws = new WebSocket(list.find((t) => t.type === 'page').webSocketDebuggerUrl)
let id = 0
const pend = new Map()
const logs = []

ws.addEventListener('message', (ev) => {
  const m = JSON.parse(ev.data)
  if (m.id && pend.has(m.id)) {
    pend.get(m.id)(m.result)
    pend.delete(m.id)
  } else if (m.method === 'Runtime.consoleAPICalled' && m.params.type !== 'log') {
    logs.push(`[${m.params.type}] ` + m.params.args.map((a) => a.value ?? a.description ?? '').join(' '))
  } else if (m.method === 'Runtime.exceptionThrown') {
    logs.push('[exception] ' + (m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text || ''))
  } else if (m.method === 'Log.entryAdded' && m.params.entry.level === 'error') {
    logs.push('[log.error] ' + m.params.entry.text)
  }
})

const send = (method, params = {}) =>
  new Promise((res) => {
    const i = ++id
    pend.set(i, res)
    ws.send(JSON.stringify({ id: i, method, params }))
  })
const ev = async (expr) => {
  const r = await send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true })
  if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description || 'eval failed')
  return r.result?.value
}

await new Promise((r) => ws.addEventListener('open', r))
await send('Runtime.enable')
await send('Log.enable')
await send('Page.enable')
await send('Page.navigate', { url: URL })
await sleep(3000)

console.log('window.Folia ready:', await ev('!!window.Folia'))
console.log('bridge methods:', await ev('Object.keys(window.Folia).sort().join(",")'))

// 完整歌词:words 带起止 + trans 译文
const lines = [
  {
    timeMs: 0, endMs: 2400, text: 'まだ何もない夜に', wordTimes: [0, 300, 600, 900, 1200, 1500, 1800, 2100],
    words: [
      { text: 'まだ', timeMs: 0, endMs: 300 },
      { text: '何も', timeMs: 300, endMs: 900 },
      { text: 'ない', timeMs: 900, endMs: 1500 },
      { text: '夜に', timeMs: 1500, endMs: 2400 }
    ],
    trans: '在这什么都还没有的夜里'
  },
  {
    timeMs: 2400, endMs: 4800, text: '言葉を並べてみても', wordTimes: [2400, 2700, 3000, 3300, 3600, 3900, 4200],
    words: [
      { text: '言葉', timeMs: 2400, endMs: 3000 },
      { text: 'を', timeMs: 3000, endMs: 3300 },
      { text: '並べて', timeMs: 3300, endMs: 3900 },
      { text: 'みても', timeMs: 3900, endMs: 4800 }
    ],
    trans: '把词语排列起来也好'
  },
  { timeMs: 4800, endMs: 7200, text: '呼吸を合わせた', wordTimes: [4800, 5100, 5400, 5700, 6000], trans: '我们的呼吸合上了' }
]

await ev(`window.Folia.setMeta({title:'テスト曲',artist:'アーティスト',coverUrl:null})`)
await ev(`window.Folia.setJizura({mood:'glitch',style:'noir'})`)
await ev(`window.Folia.setTuning({fontScale:1.2,lineSpacing:1.1,showTranslation:true})`)
await ev(`window.Folia.setLyrics(${JSON.stringify({ lines, positionMs: 3000, playing: true, durationMs: 12000 })})`)
await sleep(800)

console.log('\n[1] 经典样式文本(含译文):')
const classicText = await ev(`(()=>{window.Folia.setStyle('classic');return new Promise(r=>setTimeout(()=>r(document.getElementById('root').innerText.replace(/\\s+/g,' ')),300))})()`)
console.log('   ', classicText.slice(0, 160))
console.log('    译文存在:', classicText.includes('把词语排列起来也好'))

console.log('\n[2] 逐字推进(同一样式在不同进度下的高亮 span 数):')
for (const p of [2500, 3100, 4000, 4700]) {
  const info = await ev(`(()=>{
    window.Folia.setPosition(${p});
    const root=document.getElementById('root');
    const spans=[...root.querySelectorAll('span')];
    const styled=spans.filter(s=>{const c=getComputedStyle(s);return c.opacity!=='1'||c.transform!=='none'});
    return {p:${p},spans:spans.length,styled:styled.length,text:root.innerText.replace(/\\s+/g,' ').slice(0,30)}
  })()`)
  console.log('   ', JSON.stringify(info))
}

console.log('\n[3] 不可用样式占位:')
for (const s of ['pv', 'tempera']) {
  const t = await ev(`(()=>{window.Folia.setStyle(${JSON.stringify(s)});return new Promise(r=>setTimeout(()=>r(document.getElementById('root').innerText.replace(/\\s+/g,' ')),400))})()`)
  console.log(`    ${s}: ${JSON.stringify(t.slice(0, 80))}`)
}

console.log('\n[4] getStyleStatus(17 项):')
const status = await ev(`(()=>{
  const ids=['pv','partita','claddagh','still','tempera','jizura','classic','cadenza','fume','cappella','monet','pendolo','lumiere','hanabi','nebbia','sonnet','machi'];
  return ids.map(i=>i+'='+window.Folia.getStyleStatus(i)).join(' ')
})()`)
console.log('   ', status)

console.log('\n[5] jizura 情绪/风格切换:')
for (const pair of [['auto', 'auto'], ['glitch', 'noir'], ['chaos', 'paper']]) {
  const mood = pair[0]
  const style = pair[1]
  const info = await ev(`(()=>{
    window.Folia.setStyle('jizura');
    window.Folia.setJizura({mood:${JSON.stringify(mood)},style:${JSON.stringify(style)}});
    return new Promise(r=>setTimeout(()=>{
      const cv=document.querySelector('#root canvas');
      r({mood:${JSON.stringify(mood)},style:${JSON.stringify(style)},canvas:cv?cv.width+'x'+cv.height:'none'})
    },1500))
  })()`)
  console.log('   ', JSON.stringify(info))
}

console.log('\n[6] 控制台异常:')
const errs = logs.filter((l) => !l.startsWith('[log]'))
console.log('   ', errs.length ? errs.slice(0, 6).join('\n    ') : '(无)')

chrome.kill()
process.exit(0)