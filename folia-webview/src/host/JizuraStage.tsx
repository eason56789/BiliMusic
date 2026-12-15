/**
 * JIZURA(印刷分镜)宿主舞台
 *
 * 移植自桌面 components/JizuraLyrics.tsx:
 *  - 去掉 @fluentui/react-components 的 makeStyles,改内联样式;
 *  - 情绪 / 风格不再写死 auto:由宿主经 setJizura 下发(原生侧存 DataStore),
 *    切换即时重排;数值域与桌面 SettingsPage 的 JIZURA_MOODS / JIZURA_STYLES 一致;
 *  - 播放时间由宿主经 positionMs 传入(与原生歌词同一时间基);
 *  - 引擎来自 ../jizura(IIFE 注册到 window.J),与桌面同一套文件。
 *
 * 引擎异常/未就绪时渲染降级提示,不影响其它 folia 样式。
 */
import { useEffect, useMemo, useRef, useState } from 'react'
import { getJizura, hasJizura, type JizuraPlan, type JizuraProject } from '../jizura'
import type { FoliaPayloadLine } from './contract'

/** 整首歌词序列化成 JIZURA 能解析的带时间标记 LRC 文本 */
function toLrcText(lines: FoliaPayloadLine[]): string {
  const pad = (n: number, w = 2): string => String(Math.floor(n)).padStart(w, '0')
  const out: string[] = []
  for (const l of lines) {
    if (!l.text || !l.text.trim()) continue
    const ms = Math.max(0, Math.round(l.timeMs))
    const m = Math.floor(ms / 60000)
    const s = Math.floor((ms % 60000) / 1000)
    const cs = Math.floor((ms % 1000) / 10)
    out.push(`[${pad(m)}:${pad(s)}.${pad(cs)}]${l.text}`)
  }
  return out.join('\n')
}

/** 从容器宽高比挑 JIZURA 支持的画幅(只接受固定几种比例) */
function pickAspect(w: number, h: number): string {
  if (h <= 0 || w <= 0) return '16:9'
  const r = w / h
  const options = [
    { key: '21:9', r: 21 / 9 },
    { key: '16:9', r: 16 / 9 },
    { key: '4:3', r: 4 / 3 },
    { key: '1:1', r: 1 },
    { key: '4:5', r: 4 / 5 },
    { key: '3:4', r: 3 / 4 },
    { key: '9:16', r: 9 / 16 }
  ]
  let best = options[1]
  for (const o of options) {
    if (Math.abs(o.r - r) < Math.abs(best.r - r)) best = o
  }
  return best.key
}

export interface JizuraStageProps {
  lines: FoliaPayloadLine[]
  positionMs: number
  playing: boolean
  /** 情绪:auto / glitch / calm / pop / graphic / editorial / emotional / chaos */
  mood?: string
  /** 风格:auto / noir / crimson / caution / magenta / paper / hud / mint / specimen / transit / blueprint / rouge / mono */
  style?: string
}

const engineReady = ((): boolean => {
  try {
    return hasJizura()
  } catch {
    return false
  }
})()

export function JizuraStage({ lines, positionMs, mood = 'auto', style = 'auto' }: JizuraStageProps): JSX.Element {
  const boxRef = useRef<HTMLDivElement>(null)
  const canvasRef = useRef<HTMLCanvasElement>(null)
  const [size, setSize] = useState({ w: 1280, h: 720 })
  const [failed, setFailed] = useState(!engineReady)
  const positionRef = useRef(positionMs)
  positionRef.current = positionMs

  // 容器尺寸(ResizeObserver)
  useEffect(() => {
    const el = boxRef.current
    if (!el) return
    const measure = (): void => setSize({ w: el.clientWidth || 1280, h: el.clientHeight || 720 })
    const ro = new ResizeObserver(measure)
    ro.observe(el)
    measure()
    return () => ro.disconnect()
  }, [])

  const lrcText = useMemo(() => toLrcText(lines), [lines])

  const project = useMemo<JizuraProject | null>(() => {
    if (!engineReady || !lrcText) return null
    try {
      const J = getJizura()
      const base = J.defaultProject()
      const p: JizuraProject = {
        ...base,
        lyrics: lrcText,
        aspect: pickAspect(size.w, size.h),
        res: 720,
        fps: 24,
        seed: 20260922
      }
      // style / mood:'auto' 交给引擎按种子自选(与桌面 JizuraLyrics 的写法一致)
      if (style && style !== 'auto') p.style = style
      if (mood && mood !== 'auto') p.mood = mood
      return p
    } catch (e) {
      console.warn('[Jizura] project build failed', e)
      return null
    }
  }, [lrcText, size.w, size.h, mood, style])

  const plan = useMemo<JizuraPlan | null>(() => {
    if (!project) return null
    try {
      const J = getJizura()
      return J.plan(project, null)
    } catch (e) {
      console.error('[Jizura] plan failed', e)
      setFailed(true)
      return null
    }
  }, [project])

  const rendererRef = useRef<{ frame: (...args: unknown[]) => void } | null>(null)
  useEffect(() => {
    if (!engineReady) return
    try {
      const J = getJizura()
      rendererRef.current = new J.Renderer()
    } catch (e) {
      console.error('[Jizura] renderer init failed', e)
      setFailed(true)
    }
  }, [])

  // 逐帧渲染
  useEffect(() => {
    const canvas = canvasRef.current
    const renderer = rendererRef.current
    if (!canvas || !renderer || !plan) return
    const ctx = canvas.getContext('2d')
    if (!ctx) return

    const dpr = Math.min(2, window.devicePixelRatio || 1)
    const targetW = Math.round(Math.min(plan.W, size.w * dpr))
    const targetH = Math.round(targetW / (plan.W / plan.H))
    if (canvas.width !== targetW || canvas.height !== targetH) {
      canvas.width = Math.max(1, targetW)
      canvas.height = Math.max(1, targetH)
    }

    let raf = 0
    let dead = false
    const paint = (): void => {
      if (dead) return
      try {
        const t = Math.max(0, positionRef.current / 1000)
        renderer.frame(ctx, plan, t, { scale: canvas.width / plan.W })
      } catch (e) {
        console.warn('[Jizura] frame error', e)
      }
      raf = requestAnimationFrame(paint)
    }
    raf = requestAnimationFrame(paint)
    return () => {
      dead = true
      cancelAnimationFrame(raf)
    }
  }, [plan, size.w, size.h])

  if (failed || !engineReady) {
    return (
      <div
        ref={boxRef}
        style={{
          position: 'absolute',
          inset: 0,
          overflow: 'hidden',
          background: '#0a0a0c',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          color: 'rgba(255,255,255,0.5)',
          fontSize: 14,
          textAlign: 'center',
          lineHeight: 1.7,
          whiteSpace: 'pre-line'
        }}
      >
        {'印刷分镜舞台暂不可用\n请切换为其它排布样式'}
      </div>
    )
  }

  return (
    <div ref={boxRef} style={{ position: 'absolute', inset: 0, overflow: 'hidden', background: '#0a0a0c' }}>
      <canvas ref={canvasRef} style={{ position: 'absolute', inset: 0, width: '100%', height: '100%', display: 'block' }} />
    </div>
  )
}
