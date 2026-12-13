/**
 * 桌面端播放器 store(pinia/zustand)的浏览器 shim。
 *
 * 桌面 VisualizerShell 通过 `useStore((s) => s.library?.settings.motionHifi)`
 * 读全局设置;WebView 没有播放器全局状态,这里返回一份合理的默认值,
 * 样式按默认动效档位渲染。任何后续新增的 store 选择器字段都在下面补默认。
 */

export interface ShimSettings {
  motionHifi: boolean
  accent: string
  latentBackground: boolean
  customBgEnabled: boolean
  customBgImage: string
  customBgDim: number
  customBgBlur: number
}

export interface ShimLibrary {
  settings: ShimSettings
}

export interface ShimState {
  library: ShimLibrary
  playing: boolean
  current: { title?: string; artist?: string; album?: string; coverUrl?: string | null } | null
}

const defaultState: ShimState = {
  library: {
    settings: {
      motionHifi: true,
      accent: '#7aa2ff',
      latentBackground: false,
      customBgEnabled: false,
      customBgImage: '',
      customBgDim: 45,
      customBgBlur: 0
    }
  },
  playing: false,
  current: null
}

type Selector<T> = (state: ShimState) => T

export function useStore<T>(selector: Selector<T>): T {
  return selector(defaultState)
}

export { defaultState as foliaShimState }
