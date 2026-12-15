/**
 * Android ↔ WebView JS 桥接契约(R2 方案)
 *
 * 原生侧通过 WebView.evaluateJavascript 调用 window.Folia 上的方法:
 *
 *   window.Folia.setStyle(id: string)
 *   window.Folia.setLyrics(payload: FoliaLyricsPayload)
 *   window.Folia.setMeta(payload: FoliaMetaPayload)
 *   window.Folia.setPosition(positionMs: number)
 *   window.Folia.setJizura(settings: FoliaJizuraPayload)   // 2026-12-15 新增:mood/style 可调
 *   window.Folia.setTuning(tuning: FoliaTuningPayload)     // 2026-12-15 新增:歌词/排版同源参数
 *
 * 歌词行结构对齐 Android 侧 com.bilimusic.data.api.LyricLine:
 * timeMs(ms) / text / wordTimes(逐字 ms,可空)。
 *
 * 2026-12-15:补全歌词数据粒度——
 *  - words:独立逐字分段(text + timeMs + endMs),用于逐字高亮/卡拉OK;有 words 时
 *    wordTimes 只作为兜底(两者不同时喂给 folia,避免重复渲染);
 *  - trans:译文行,进 folia 的 translation 字段,双语字幕由各样式自己排。
 */

export interface FoliaPayloadWord {
  text: string
  /** 该分段的起始时间(毫秒,绝对时间轴) */
  timeMs: number
  /** 该分段的结束时间(毫秒,绝对时间轴);缺省时用下一个分段的起点 */
  endMs?: number
}

export interface FoliaPayloadLine {
  /** 行起始时间(毫秒) */
  timeMs: number
  /** 行结束时间(毫秒),缺省时用下一行起点 */
  endMs?: number
  text: string
  /** 逐字绝对起始时间戳(ms),与 text 可见字符一一对应;无逐字数据时给空数组 */
  wordTimes?: number[]
  /** 逐字分段(优先于 wordTimes) */
  words?: FoliaPayloadWord[]
  /** 翻译行(可选) */
  trans?: string
  /** 罗马音(可选) */
  roman?: string
  /** 是否副歌行(可选,样式用来加花) */
  chorus?: boolean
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

/** jizura(印刷分镜)的情绪 / 风格 */
export interface FoliaJizuraPayload {
  /** 情绪:auto / calm / happy / sad / angry / cool / cute */
  mood?: string
  /** 风格:auto / manga / poster / newspaper / type */
  style?: string
}

/** 与原生歌词视图同源的排版参数(切样式不错位) */
export interface FoliaTuningPayload {
  /** 歌词整体偏移(毫秒),正数=延后 */
  offsetMs?: number
  /** 字号缩放,1 = 默认 */
  fontScale?: number
  /** 行间距倍数 */
  lineSpacing?: number
  /** 是否显示译文 */
  showTranslation?: boolean
}

/** 暴露给原生的桥接对象形状(注入到 window.Folia) */
export interface FoliaBridge {
  setStyle: (id: string) => void
  setLyrics: (payload: FoliaLyricsPayload) => void
  setMeta: (payload: FoliaMetaPayload) => void
  /** 节流后的进度推进:只更新 positionMs,不重发歌词行 */
  setPosition: (positionMs: number) => void
  /** jizura 情绪 / 风格 */
  setJizura: (payload: FoliaJizuraPayload) => void
  /** 排版 / 偏移参数(与原生歌词视图同源) */
  setTuning: (payload: FoliaTuningPayload) => void
  /** 查询样式可用性:返回 'ready' | 'unavailable' */
  getStyleStatus: (id: string) => string
}