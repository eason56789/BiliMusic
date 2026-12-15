/**
 * 样式注册表(WebView 侧)
 *
 * id/label 与桌面 SettingsPage.tsx 的 STYLE_TILES 一一对应(17 项)。
 *
 * ready 分类:
 *  - webviewReady:已纳入本包、可在浏览器/WebView 内真实渲染的 folia 样式;
 *  - unavailable:依赖桌面播放器专属依赖图、本包确实起不来的样式(pv/tempera),
 *    宿主**不再静默降级**,而是渲染「样式不可用」占位并回报给原生弹层。
 *
 * 2026-12-15:pixi.js 8.23 / three 0.185 已纳入,原先降级的四款(lumiere/hanabi/
 * sonnet/machi)全部转为 webviewReady;zustand 依赖用 _missing 里的手写 store 替掉,
 * 未额外引入 JS 依赖。
 *
 * 新增可渲染样式时:在 loaders 里登记懒加载模块,并把分类改成 webviewReady。
 */
import type { ComponentType, LazyExoticComponent } from 'react'
import { lazy } from 'react'

export type FoliaStyleStatus = 'webviewReady' | 'unavailable'

export interface FoliaStyleMeta {
  id: string
  label: string
  status: FoliaStyleStatus
  /** 备注:降级/未接入原因 */
  note?: string
}

/** 与桌面 STYLE_TILES 同序的 17 项样式元数据 */
export const FOLIA_STYLE_META: FoliaStyleMeta[] = [
  { id: 'pv', label: '逐字PV', status: 'unavailable', note: '桌面自研 FluentUI 舞台,依赖 pvLayout/pvGlyph/pvMotion/pvArrange 等独立依赖图,未移植' },
  { id: 'partita', label: '云阶', status: 'webviewReady' },
  { id: 'claddagh', label: '回环', status: 'webviewReady' },
  { id: 'still', label: '时计', status: 'webviewReady' },
  { id: 'tempera', label: '凝彩', status: 'unavailable', note: '桌面自研 FluentUI 舞台,依赖 temperaPrims/temperaShots 等独立依赖图,未移植' },
  { id: 'jizura', label: '印刷分镜', status: 'webviewReady', note: '独立 Canvas2D 引擎,经 host/JizuraStage 接入' },
  { id: 'classic', label: '经典', status: 'webviewReady' },
  { id: 'cadenza', label: '商籁', status: 'webviewReady' },
  { id: 'fume', label: '雾里', status: 'webviewReady' },
  { id: 'cappella', label: '群唱', status: 'webviewReady' },
  { id: 'monet', label: '莫奈', status: 'webviewReady' },
  { id: 'pendolo', label: '钟摆', status: 'webviewReady' },
  { id: 'lumiere', label: '绘光', status: 'webviewReady', note: 'pixi.js 8.x WebGL 舞台' },
  { id: 'hanabi', label: '花火', status: 'webviewReady', note: 'pixi.js 8.x WebGL 舞台' },
  { id: 'nebbia', label: '雾笺', status: 'webviewReady' },
  { id: 'sonnet', label: '诗节', status: 'webviewReady', note: 'pixi.js 8.x WebGL 舞台' },
  { id: 'machi', label: '町景', status: 'webviewReady', note: 'three.js 0.185 WebGL 舞台' }
]

/** 懒加载样式表:key 为样式 id,value 为样式组件(默认导出或 VisualizerXxx 命名导出) */
const loaders: Record<string, () => Promise<Record<string, unknown>>> = {
  still: () => import('../folia/styles/still/VisualizerStill'),
  classic: () => import('../folia/styles/classic/VisualizerClassic'),
  partita: () => import('../folia/styles/partita/VisualizerPartita'),
  claddagh: () => import('../folia/styles/claddagh/VisualizerCladdagh'),
  cadenza: () => import('../folia/styles/cadenza/VisualizerCadenza'),
  fume: () => import('../folia/styles/fume/VisualizerFume'),
  cappella: () => import('../folia/styles/cappella/VisualizerCappella'),
  monet: () => import('../folia/styles/monet/VisualizerMonet'),
  pendolo: () => import('../folia/styles/pendolo/VisualizerPendolo'),
  nebbia: () => import('../folia/styles/nebbia/VisualizerNebbia'),
  // 2026-12-15:纳入 pixi.js 8.x / three 0.185 后接通的四款
  lumiere: () => import('../folia/styles/lumiere/VisualizerLumiere'),
  hanabi: () => import('../folia/styles/hanabi/VisualizerHanabi'),
  sonnet: () => import('../folia/styles/sonnet/VisualizerSonnet'),
  machi: () => import('../folia/styles/machi/VisualizerMachi')
}

function resolveComponent(mod: Record<string, unknown>): ComponentType<Record<string, unknown>> {
  const named = mod.VisualizerStill ?? mod.VisualizerClassic ?? mod.VisualizerPartita ??
    mod.VisualizerCladdagh ?? mod.VisualizerCadenza ?? mod.VisualizerFume ??
    mod.VisualizerCappella ?? mod.VisualizerMonet ?? mod.VisualizerPendolo ??
    mod.VisualizerNebbia
  return (named ?? mod.default) as ComponentType<Record<string, unknown>>
}

const lazyCache = new Map<string, LazyExoticComponent<ComponentType<Record<string, unknown>>>>()

/** 取样式懒加载组件;未登记/降级样式返回 undefined,由宿主回退 classic */
export function foliaStyleComponent(id: string): LazyExoticComponent<ComponentType<Record<string, unknown>>> | undefined {
  const loader = loaders[id]
  if (!loader) return undefined
  let comp = lazyCache.get(id)
  if (!comp) {
    comp = lazy(() => loader().then((m) => ({ default: resolveComponent(m) })))
    lazyCache.set(id, comp)
  }
  return comp
}

/** 元数据查表 */
export function foliaStyleMeta(id: string): FoliaStyleMeta | undefined {
  return FOLIA_STYLE_META.find((s) => s.id === id)
}
