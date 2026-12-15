/**
 * @shared/types 的浏览器 shim
 *
 * 桌面端这两个类型来自 src/shared/types.ts(播放器全局模型)。WebView 工程里
 * 只保留 folia bridge 实际读取的字段:LyricLine(timeMs/text/wordTimes/words/trans)
 * 与 Settings(theme/accent,其余字段按可选降级)。
 */

export interface LyricWord {
  text: string
  /** 分段起始(ms,绝对时间轴) */
  timeMs: number
  /** 分段结束(ms,绝对时间轴);缺省时 bridge 用下一个分段的起点兜底 */
  endMs?: number
}

export interface LyricLine {
  timeMs: number
  text: string
  /** 逐字绝对起始时间戳(ms),与 text 可见字符一一对应;空数组表示无逐字数据 */
  wordTimes?: number[]
  /** KTV 逐字分段(网易 YRC),有则按字高亮 */
  words?: LyricWord[]
  /** 翻译行 */
  trans?: string
}

export interface Settings {
  theme: 'system' | 'light' | 'dark'
  accent: string
  [key: string]: unknown
}
