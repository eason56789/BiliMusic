// 临时 CDP 冒烟脚本:加载本地 http 页面,收集 console/异常,注入示例歌词后回读 DOM。
import { spawn } from 'node:child_process'
import { setTimeout as sleep } from 'node:timers/promises'

const PORT = 9333
const URL = process.argv[2] || 'http://127.0.0.1:8098/index.html'

const chrome = spawn('chromium', [
  '--headless', '--no-sandbox', '--disable-gpu', '--disable-dev-shm-usage',
  `--remote-debugging-port=${PORT}`, '--about:blank'
], { stdio: 'ignore' })

await sleep(1200)

const list = await fetch(`http://127.0.0.1:${PORT}/json`).then((r) => r.json())
const page = list.find((t) => t.type === 'page')
const ws = new WebSocket(page.webSocketDebuggerUrl)

let id = 0
const pending = new Map()
const logs = []

ws.addEventListener('message', (ev) => {
  const msg = JSON.parse(ev.data)
  if (msg.id && pending.has(msg.id)) {
    pending.get(msg.id)(msg.result)
    pending.delete(msg.id)
  } else if (msg.method === 'Runtime.consoleAPICalled') {
    const args = msg.params.args.map((a) => a.value ?? a.description ?? a.type).join(' ')
    logs.push(`[console.${msg.params.type}] ${args}`)
  } else if (msg.method === 'Runtime.exceptionThrown') {
    const e = msg.params.exceptionDetails
    logs.push(`[exception] ${e.exception?.description || e.text}`)
  } else if (msg.method === 'Log.entryAdded') {
    logs.push(`[log.${msg.params.entry.level}] ${msg.params.entry.text}`)
  }
})

const send = (method, params = {}) =>
  new Promise((res) => {
    const mid = ++id
    pending.set(mid, res)
    ws.send(JSON.stringify({ id: mid, method, params }))
  })

await new Promise((r) => ws.addEventListener('open', r))
await send('Runtime.enable')
await send('Log.enable')
await send('Page.enable')
await send('Page.navigate', { url: URL })
await sleep(3500)

const hasFolia = await send('Runtime.evaluate', { expression: '!!window.Folia', returnByValue: true })
console.log('window.Folia ready:', hasFolia.result.value)

await send('Runtime.evaluate', { expression: `
  window.Folia && window.Folia.setMeta({title:"テスト曲",artist:"アーティスト",coverUrl:null});
  window.Folia && window.Folia.setLyrics({lines:[
    {timeMs:0,text:"まだ何もない夜に",wordTimes:[0,300,600,900,1200,1500,1800,2100]},
    {timeMs:2400,text:"言葉を並べてみても",wordTimes:[2400,2700,3000,3300,3600,3900,4200]},
    {timeMs:4800,text:"呼吸を合わせた",wordTimes:[4800,5100,5400,5700,6000]},
    {timeMs:7200,text:"この一瞬だけ",wordTimes:[7200,7500,7800,8100,8400]}
  ],positionMs:3000,playing:true,durationMs:12000});
  'ok'` })
await sleep(1200)

const dom = await send('Runtime.evaluate', {
  expression: 'document.getElementById("root").innerText.slice(0,200)',
  returnByValue: true
})
console.log('root innerText:', JSON.stringify(dom.result.value))

const divCount = await send('Runtime.evaluate', {
  expression: 'document.getElementById("root").querySelectorAll("*").length',
  returnByValue: true
})
console.log('root element count:', divCount.result.value)

console.log('--- logs ---')
console.log(logs.slice(0, 40).join('\n'))

chrome.kill()
process.exit(0)
