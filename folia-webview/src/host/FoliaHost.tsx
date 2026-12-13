/**
 * Folia 宿主组件(WebView 外壳)
 *
 * 职责:
 *  1. 接收原生侧经 window.Folia 下发的样式 / 歌词进度 / 曲目元数据;
 *  2. 用桌面 folia bridge 的转换器把行级歌词(ms)桥成 FoliaLine(秒);
 *  3. 建真 framer-motion MotionValue(clock/power/bands),rAF 逐帧推进;
 *  4. 按注册表渲染样式,未登记/降级样式回退 classic。
 *
 * 与桌面 FoliaStage 的差异:
 *  - 没有播放器 audio 元素,音频电平用「播放中缓慢呼吸常量」兜底(与桌面无 analyser 分支一致);
 *  - 没有全局 store,设置项走 folia/storeShim 默认值;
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
import type { FoliaBridge, FoliaLyricsPayload, FoliaMetaPayload } from './contract'
import { foliaStyleComponent } from './registry'
import { JizuraStage } from './JizuraStage'

/** 把原生 payload 行桥成 bridge 接受的 LyricLine(shim 形状) */
function toShimLines(payload: FoliaLyricsPayload): LyricLine[] {
  return payload.lines.map((l) => ({
    timeMs: l.timeMs,
    text: l.text,
    wordTimes: l.wordTimes ?? [],
    words: l.words,
    trans: l.trans
  }))
}

export function FoliaHost(): JSX.Element {
  const [styleId, setStyleId] = useState<string>('classic')
  const [meta, setMeta] = useState<FoliaMetaPayload>({})
  const [lyrics, setLyrics] = useState<FoliaLyricsPayload>({
    lines: [],
    positionMs: 0,
    playing: false,
    durationMs: 0
  })

  // 最新歌词/进度放在 ref 里,rAF 循环只读 ref,避免每帧重建
  const lyricsRef = useRef(lyrics)
  lyricsRef.current = lyrics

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
    const tick = (): void => {
      const cur = lyricsRef.current
      const t = Math.max(0, cur.positionMs / 1000)
      clockMV.set(t)
      // 无 analyser:播放中给缓慢呼吸常量,暂停时压低(与桌面兜底分支一致)
      const base = cur.playing ? 0.55 + Math.sin(performance.now() / 900) * 0.12 : 0.08
      powerMV.set(base)
      bandsMV.bass.set(base)
      bandsMV.lowMid.set(base * 0.8)
      bandsMV.mid.set(base)
      bandsMV.vocal.set(base * 0.6 + base * 0.4)
      bandsMV.treble.set(base)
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
    () => findLineIndex(foliaLines, Math.max(0, lyrics.positionMs / 1000)),
    [foliaLines, lyrics.positionMs]
  )

  const theme: FoliaTheme = useMemo(
    () => toFoliaTheme({ theme: 'dark', accent: '#7aa2ff' }, true),
    []
  )

  // 注入 window.Folia
  useEffect(() => {
    const bridge: FoliaBridge = {
      setStyle: (id: string) => {
        if (typeof id === 'string' && id) setStyleId(id)
      },
      setLyrics: (payload: FoliaLyricsPayload) => {
        if (payload && Array.isArray(payload.lines)) setLyrics(payload)
      },
      setMeta: (payload: FoliaMetaPayload) => {
        if (payload && typeof payload === 'object') setMeta(payload)
      },
      setPosition: (positionMs: number) => {
        if (typeof positionMs === 'number' && Number.isFinite(positionMs)) {
          setLyrics((prev) => ({ ...prev, positionMs }))
        }
      }
    }
    ;(window as unknown as { Folia: FoliaBridge }).Folia = bridge
    return () => {
      delete (window as unknown as { Folia?: FoliaBridge }).Folia
    }
  }, [])

  // jizura(印刷分镜)走独立 Canvas2D 引擎舞台,不进 folia 样式注册表
  if (styleId === 'jizura') {
    return <JizuraStage lines={lyrics.lines} positionMs={lyrics.positionMs} playing={lyrics.playing} />
  }

  const Comp = foliaStyleComponent(styleId) ?? foliaStyleComponent('classic')
  const fallback = foliaStyleComponent('classic')
  const Active = Comp ?? fallback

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
