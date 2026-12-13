/**
 * 样式注册表(WebView 侧)
 *
 * id/label 与桌面 SettingsPage.tsx 的 STYLE_TILES 一一对应(17 项)。
 *
 * ready 分类:
 *  - webviewReady:已纳入本包、可在浏览器/WebView 内真实渲染的 folia 样式;
 *  - degraded:依赖 pixi.js / three.js 运行时(hanabi/lumiere/sonnet/machi),
 *    本包未打包对应引擎,运行时回退到 classic 布局;
 *  - notWired:桌面自研舞台(pv/tempera)与独立引擎(jizura),依赖桌面 store、
 *    pvLayout/pvGlyph/temperaShots 等独立依赖图,本次未移植,同样回退 classic。
 *
 * 新增可渲染样式时:在 loaders 里登记懒加载模块,并把分类改成 webviewReady。
 */
import type { ComponentType, LazyExoticComponent } from 'react'
import { lazy } from 'react'

export type FoliaStyleStatus = 'webviewReady' | 'degraded' | 'notWired'

export interface FoliaStyleMeta {
  id: string
  label: string
  status: FoliaStyleStatus
  /** 备注:降级/未接入原因 */
  note?: string
}

/** 与桌面 STYLE_TILES 同序的 17 项样式元数据 */
export const FOLIA_STYLE_META: FoliaStyleMeta[] = [
  { id: 'pv', label: '逐字PV', status: 'notWired', note: '桌面自研 FluentUI 舞台,依赖 pvLayout/pvGlyph/pvMotion/pvArrange 等独立依赖图,未移植' },
  { id: 'partita', label: '云阶', status: 'webviewReady' },
  { id: 'claddagh', label: '回环', status: 'webviewReady' },
  { id: 'still', label: '时计', status: 'webviewReady' },
  { id: 'tempera', label: '凝彩', status: 'notWired', note: '桌面自研 FluentUI 舞台,依赖 temperaPrims/temperaShots 等独立依赖图,未移植' },
  { id: 'jizura', label: '印刷分镜', status: 'webviewReady', note: '独立 Canvas2D 引擎,经 host/JizuraStage 接入;风格/情绪固定 auto,无逐字分段时按行级时间排布' },
  { id: 'classic', label: '经典', status: 'webviewReady' },
  { id: 'cadenza', label: '商籁', status: 'webviewReady' },
  { id: 'fume', label: '雾里', status: 'webviewReady' },
  { id: 'cappella', label: '群唱', status: 'webviewReady' },
  { id: 'monet', label: '莫奈', status: 'webviewReady' },
  { id: 'pendolo', label: '钟摆', status: 'webviewReady' },
  { id: 'lumiere', label: '绘光', status: 'degraded', note: 'pixi.js/three 运行时舞台,本包未纳入,回退经典' },
  { id: 'hanabi', label: '花火', status: 'degraded', note: 'pixi.js 运行时舞台,本包未纳入,回退经典' },
  { id: 'nebbia', label: '雾笺', status: 'webviewReady' },
  { id: 'sonnet', label: '诗节', status: 'degraded', note: 'pixi.js/three 运行时舞台,本包未纳入,回退经典' },
  { id: 'machi', label: '町景', status: 'degraded', note: 'three.js 运行时舞台,本包未纳入,回退经典' }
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
  nebbia: () => import('../folia/styles/nebbia/VisualizerNebbia')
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
