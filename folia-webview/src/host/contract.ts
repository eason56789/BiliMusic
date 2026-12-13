/**
 * Android ↔ WebView JS 桥接契约(R2 方案)
 *
 * 原生侧通过 WebView.evaluateJavascript 调用 window.Folia 上的三个方法:
 *
 *   window.Folia.setStyle(id: string)
 *   window.Folia.setLyrics(payload: FoliaLyricsPayload)
 *   window.Folia.setMeta(payload: FoliaMetaPayload)
 *
 * 歌词行结构对齐 Android 侧 com.bilimusic.data.api.LyricLine:
 * timeMs(ms) / text / wordTimes(逐字 ms,可空)。本契约里 words 为可选逐字分段,
 * 现有播放页只给行级 + wordTimes,没有独立 words 分段时传空即可。
 */

export interface FoliaPayloadWord {
  text: string
  timeMs: number
}

export interface FoliaPayloadLine {
  /** 行起始时间(毫秒) */
  timeMs: number
  text: string
  /** 逐字绝对起始时间戳(ms),与 text 可见字符一一对应;无逐字数据时给空数组 */
  wordTimes?: number[]
  /** 可选逐字分段(现有结构缺省时可省略) */
  words?: FoliaPayloadWord[]
  /** 翻译行(可选) */
  trans?: string
}

export interface FoliaLyricsPayload {
  lines: FoliaPayloadLine[]
  /** 当前播放位置(毫秒) */
  positionMs: number
  playing: boolean
  /** 歌曲总时长(毫秒),未知给 0 */
  durationMs: number
}

export interface FoliaMetaPayload {
  title?: string | null
  artist?: string | null
  coverUrl?: string | null
}

/** 暴露给原生的桥接对象形状(注入到 window.Folia) */
export interface FoliaBridge {
  setStyle: (id: string) => void
  setLyrics: (payload: FoliaLyricsPayload) => void
  setMeta: (payload: FoliaMetaPayload) => void
  /** 节流后的进度推进:只更新 positionMs,不重发歌词行 */
  setPosition: (positionMs: number) => void
}
