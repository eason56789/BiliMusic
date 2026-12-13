import { spawn } from 'node:child_process'
import { setTimeout as sleep } from 'node:timers/promises'
const PORT = 9335
const URL = process.argv[2]
const STYLES = ['partita','claddagh','still','jizura','classic','cadenza','fume','cappella','monet','pendolo','nebbia']
const chrome = spawn('chromium', ['--headless','--no-sandbox','--disable-gpu','--disable-dev-shm-usage',`--remote-debugging-port=${PORT}`,'about:blank'], { stdio: 'ignore' })
await sleep(1200)
const list = await fetch(`http://127.0.0.1:${PORT}/json`).then(r=>r.json())
const ws = new WebSocket(list.find(t=>t.type==='page').webSocketDebuggerUrl)
let id=0; const pend=new Map(); const errors=[]
ws.addEventListener('message',ev=>{const m=JSON.parse(ev.data); if(m.id&&pend.has(m.id)){pend.get(m.id)(m.result);pend.delete(m.id)}
  if(m.method==='Runtime.exceptionThrown'){const e=m.params.exceptionDetails;errors.push(e.exception?.description||e.text)}})
const send=(method,params={})=>new Promise(res=>{const i=++id;pend.set(i,res);ws.send(JSON.stringify({id:i,method,params}))})
const evalExpr=async(expr)=>{const r=await send('Runtime.evaluate',{expression:expr,returnByValue:true});return r.result?.value}
await new Promise(r=>ws.addEventListener('open',r))
await send('Runtime.enable'); await send('Page.enable')
await send('Page.navigate',{url:URL}); await sleep(2500)
await evalExpr(`window.Folia.setLyrics({lines:[{timeMs:0,text:"まだ何もない夜に",wordTimes:[0,300,600,900,1200,1500,1800,2100]},{timeMs:2400,text:"言葉を並べてみても",wordTimes:[2400,2700,3000,3300,3600,3900,4200]}],positionMs:3000,playing:true,durationMs:12000})`)
for (const s of STYLES) {
  errors.length = 0
  await evalExpr(`window.Folia.setStyle(${JSON.stringify(s)})`)
  await sleep(500)
  const n = await evalExpr(`document.getElementById('root').querySelectorAll('*').length`)
  const err = errors[0] ? ` ERR: ${errors[0].slice(0,80)}` : ''
  console.log(`${s.padEnd(10)} elements=${n}${err}`)
}
chrome.kill(); process.exit(0)
