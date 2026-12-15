/**
 * Folia 宿主组件(WebView 外壳)
 *
 * 职责:
 *  1. 接收原生侧经 window.Folia 下发的样式 / 歌词 / 进度 / 元数据 / jizura 情绪风格 / 排版参数;
 *  2. 用桌面 folia bridge 的转换器把行级歌词(ms)桥成 FoliaLine(秒),带 words 分段与 trans;
 *  3. 建真 framer-motion MotionValue(clock/power/bands),rAF 逐帧推进;
 *  4. 按注册表渲染样式;不可用样式(pv/tempera)画明确占位,不再静默回退 classic。
 *
 * 时间基(与原生歌词严格同源,2026-12-15):
 *  原生侧 ~200ms 推一次 `position + lyricOffsetMs`(与 LyricsView / AppleMusicLyricView
 *  同一个公式,偏移不在 JS 侧二次计算)。这里按 PlayerLyrics.rememberSmoothPositionMs
 *  的同一套规则做插值:播放中按墙钟外推;新样本与预测偏差 > 40ms 或位置回退时重锚;
 *  暂停时直接跟随最新样本、不再推进。
 *
 * 与桌面 FoliaStage 的差异:
 *  - 没有播放器 audio 元素,音频电平用「播放中缓慢呼吸常量」兜底(与桌面无 analyser 分支一致);
 *  - 没有全局 store,设置项走 storeShim 默认值,排版参数由 setTuning 下发;
 *  - 封面/标题/艺人来自 setMeta 下发。
 */
import { Suspense, useEffect, useMemo, useRef, useState } from 'react'
import { motionValue } from 'framer-motion'
import {
  toFoliaLines,
  toFoliaTheme,
  findLineIndex,
  type FoliaLine,
  type FoliaTheme
} from '../folia/bridge'
import type { LyricLine } from '../host/sharedTypes'
import type {
  FoliaBridge,
  FoliaJizuraPayload,
  FoliaLyricsPayload,
  FoliaMetaPayload,
  FoliaTuningPayload
} from './contract'
import { foliaStyleComponent, foliaStyleMeta } from './registry'
import { JizuraStage } from './JizuraStage'

/** 原生 payload 行 → bridge 接受的 LyricLine(shim 形状) */
function toShimLines(payload: FoliaLyricsPayload): LyricLine[] {
  return payload.lines.map((l) => ({
    timeMs: l.timeMs,
    text: l.text,
    wordTimes: l.wordTimes ?? [],
    // words 已带起止时间;有 words 时 wordTimes 只作兜底,不重复喂
    words: l.words?.map((w) => ({ text: w.text, timeMs: w.timeMs, endMs: w.endMs })),
    trans: l.trans
  }))
}

/** 播放时钟状态:200ms 采样 + 墙钟外推,规则同 PlayerLyrics.rememberSmoothPositionMs */
interface ClockState {
  /** 锚点位置(ms) */
  anchorMs: number
  /** 锚点墙钟(performance.now,ms);0 表示未建锚 */
  anchorAt: number
  /** 最近一次收到的位置(暂停时直接用它) */
  rawMs: number
  playing: boolean
}

const DRIFT_REANCHOR_MS = 40
const REGRESS_REANCHOR_MS = 20

export function FoliaHost(): JSX.Element {
  const [styleId, setStyleId] = useState<string>('classic')
  const [meta, setMeta] = useState<FoliaMetaPayload>({})
  const [jizura, setJizura] = useState<FoliaJizuraPayload>({ mood: 'auto', style: 'auto' })
  const [tuning, setTuning] = useState<FoliaTuningPayload>({
    fontScale: 1,
    lineSpacing: 1,
    showTranslation: true
  })
  const [lyrics, setLyrics] = useState<FoliaLyricsPayload>({
    lines: [],
    positionMs: 0,
    playing: false,
    durationMs: 0
  })

  // 播放时钟:rAF 里读写 ref,不走 state,避免每帧重组
  const clockRef = useRef<ClockState>({ anchorMs: 0, anchorAt: 0, rawMs: 0, playing: false })
  // 当前行下标用的采样位置(~100ms 粒度足够切句,且不会每帧触发 React 重组)
  const [sampledMs, setSampledMs] = useState(0)

  const applyPosition = (positionMs: number, playing: boolean): void => {
    const c = clockRef.current
    const now = performance.now()
    const predicted = c.anchorAt > 0 ? c.anchorMs + (now - c.anchorAt) : c.anchorMs
    const drift = Math.abs(positionMs - predicted)
    if (!playing || c.anchorAt === 0 || drift > DRIFT_REANCHOR_MS || positionMs < predicted - REGRESS_REANCHOR_MS) {
      c.anchorMs = positionMs
      c.anchorAt = now
    }
    c.rawMs = positionMs
    c.playing = playing
  }

  // 真 MotionValue(样式内部会 useSpring/useTransform,不能用假对象)
  const clockMV = useMemo(() => motionValue(0), [])
  const powerMV = useMemo(() => motionValue(0), [])
  const bandsMV = useMemo(
    () => ({
      bass: motionValue(0),
      lowMid: motionValue(0),
      mid: motionValue(0),
      vocal: motionValue(0),
      treble: motionValue(0)
    }),
    []
  )

  // 逐帧:推进时钟与呼吸电平
  useEffect(() => {
    let raf = 0
    let lastSample = 0
    const tick = (): void => {
      const c = clockRef.current
      const now = performance.now()
      const ms = c.playing && c.anchorAt > 0 ? c.anchorMs + (now - c.anchorAt) : c.rawMs
      clockMV.set(Math.max(0, ms / 1000))
      // 无 analyser:播放中给缓慢呼吸常量,暂停时压低(与桌面兜底分支一致)
      const base = c.playing ? 0.55 + Math.sin(now / 900) * 0.12 : 0.08
      powerMV.set(base)
      bandsMV.bass.set(base)
      bandsMV.lowMid.set(base * 0.8)
      bandsMV.mid.set(base)
      bandsMV.vocal.set(base * 0.6 + base * 0.4)
      bandsMV.treble.set(base)
      if (now - lastSample >= 100) {
        lastSample = now
        setSampledMs(Math.max(0, ms))
      }
      raf = requestAnimationFrame(tick)
    }
    raf = requestAnimationFrame(tick)
    return () => cancelAnimationFrame(raf)
  }, [clockMV, powerMV, bandsMV])

  // 桥接后的行(秒)与当前行下标
  const foliaLines: FoliaLine[] = useMemo(
    () => toFoliaLines(toShimLines(lyrics), Math.max(6000, lyrics.durationMs || 6000)),
    [lyrics]
  )
  const currentLineIndex = useMemo(
    () => findLineIndex(foliaLines, Math.max(0, sampledMs / 1000)),
    [foliaLines, sampledMs]
  )

  const theme: FoliaTheme = useMemo(() => toFoliaTheme({ theme: 'dark', accent: '#7aa2ff' }, true), [])

  // 注入 window.Folia
  useEffect(() => {
    const bridge: FoliaBridge = {
      setStyle: (id: string) => {
        if (typeof id === 'string' && id) setStyleId(id)
      },
      setLyrics: (payload: FoliaLyricsPayload) => {
        if (!payload || !Array.isArray(payload.lines)) return
        applyPosition(payload.positionMs ?? 0, !!payload.playing)
        setLyrics(payload)
      },
      setMeta: (payload: FoliaMetaPayload) => {
        if (payload && typeof payload === 'object') setMeta(payload)
      },
      setPosition: (positionMs: number) => {
        if (typeof positionMs !== 'number' || !Number.isFinite(positionMs)) return
        applyPosition(positionMs, clockRef.current.playing)
        setLyrics((prev) => (prev.positionMs === positionMs ? prev : { ...prev, positionMs }))
      },
      setPlaying: (playing: boolean) => {
        applyPosition(clockRef.current.rawMs, !!playing)
        setLyrics((prev) => (prev.playing === playing ? prev : { ...prev, playing }))
      },
      setJizura: (payload: FoliaJizuraPayload) => {
        if (!payload || typeof payload !== 'object') return
        setJizura((prev) => ({ mood: payload.mood ?? prev.mood, style: payload.style ?? prev.style }))
      },
      setTuning: (payload: FoliaTuningPayload) => {
        if (!payload || typeof payload !== 'object') return
        setTuning((prev) => ({ ...prev, ...payload }))
      },
      getStyleStatus: (id: string) => (foliaStyleMeta(id)?.status === 'webviewReady' ? 'ready' : 'unavailable')
    }
    ;(window as unknown as { Folia: FoliaBridge }).Folia = bridge
    return () => {
      delete (window as unknown as { Folia?: FoliaBridge }).Folia
    }
  }, [])

  const metaInfo = foliaStyleMeta(styleId)

  // jizura(印刷分镜)走独立 Canvas2D 引擎舞台,不进 folia 样式注册表
  if (styleId === 'jizura') {
    return (
      <JizuraStage
        lines={lyrics.lines}
        positionMs={sampledMs}
        playing={lyrics.playing}
        mood={jizura.mood ?? 'auto'}
        style={jizura.style ?? 'auto'}
      />
    )
  }

  // 不可用样式(pv / tempera):画明确占位,不再静默拿 classic 顶替
  const unavailable = metaInfo ? metaInfo.status !== 'webviewReady' : true
  if (unavailable) {
    return (
      <div
        style={{
          position: 'absolute',
          inset: 0,
          background: theme.backgroundColor,
          display: 'flex',
          flexDirection: 'column',
          alignItems: 'center',
          justifyContent: 'center',
          gap: 10,
          padding: '0 24px',
          textAlign: 'center',
          color: 'rgba(255,255,255,0.72)',
          fontFamily: '-apple-system, "PingFang SC", "Noto Sans CJK SC", sans-serif'
        }}
      >
        <div style={{ fontSize: 15, fontWeight: 600 }}>{metaInfo?.label ?? styleId} 在手机端不可用</div>
        <div style={{ fontSize: 12, lineHeight: 1.6, color: 'rgba(255,255,255,0.45)' }}>
          {metaInfo?.note ?? '该样式依赖桌面端专属舞台,暂未移植'}
          <br />
          请在样式列表里换一个可用样式
        </div>
      </div>
    )
  }

  const Active = foliaStyleComponent(styleId)
  const fontScale = typeof tuning.fontScale === 'number' && tuning.fontScale > 0 ? tuning.fontScale : 1
  const showTranslation = tuning.showTranslation !== false

  return (
    <div
      style={{
        position: 'absolute',
        inset: 0,
        overflow: 'hidden',
        background: theme.backgroundColor,
        isolation: 'isolate'
      }}
    >
      {Active ? (
        <Suspense
          fallback={
            <div
              style={{
                position: 'absolute',
                inset: 0,
                background: theme.backgroundColor
              }}
            />
          }
        >
          <Active
            currentLineIndex={currentLineIndex}
            lines={foliaLines}
            theme={theme}
            subtitleTheme={theme}
            currentTime={clockMV}
            audioPower={powerMV}
            audioBands={bandsMV}
            showText
            isDaylight={false}
            paused={!lyrics.playing}
            songTitle={meta.title ?? null}
            songArtist={meta.artist ?? null}
            songAlbum={null}
            coverUrl={meta.coverUrl ?? null}
            latentBackground={false}
            customBgEnabled={false}
            customBgImage={null}
            customBgDim={45}
            customBgBlur={0}
            // 与原生歌词同源的排版参数
            lyricsFontScale={fontScale}
            subtitleFontScale={fontScale}
            hideTranslationSubtitle={!showTranslation}
          />
        </Suspense>
      ) : (
        <div
          style={{
            position: 'absolute',
            inset: 0,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            color: 'rgba(255,255,255,0.45)',
            fontSize: 14
          }}
        >
          可视化样式加载中
        </div>
      )}
    </div>
  )
}