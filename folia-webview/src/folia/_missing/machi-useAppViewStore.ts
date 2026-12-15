// stub: 上游依赖播放器全局状态(useAppViewStore,zustand),此处降级实现。
// machi 只读 `view === 'player'`(决定取景控制条是否可用);本项目宿主不接播放页路由,
// 默认按「在播放页」处理( true )以保留样式行为,可通过 setState 覆盖。
//
// 为不再引入 zustand 依赖,这里用 useSyncExternalStore 手写一个同签名的最小 store:
// 支持 useAppViewStore(selector) / .getState() / .setState(partial) / .subscribe(fn)。
import { useSyncExternalStore } from 'react';

export type AppView = 'home' | 'player' | 'lattice';

export interface MachiAppViewState {
  view: AppView;
}

let state: MachiAppViewState = { view: 'player' };

const listeners = new Set<() => void>();

const subscribe = (listener: () => void): (() => void) => {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
};

const getState = (): MachiAppViewState => state;

const setState = (partial: Partial<MachiAppViewState>): void => {
  const next = { ...state, ...partial };
  if (next.view === state.view) return;
  state = next;
  listeners.forEach((l) => l());
};

interface MachiAppViewStore {
  <T>(selector: (s: MachiAppViewState) => T): T;
  getState: typeof getState;
  setState: typeof setState;
  subscribe: typeof subscribe;
}

const useStore = <T>(selector: (s: MachiAppViewState) => T): T =>
  useSyncExternalStore(
    subscribe,
    () => selector(state),
    () => selector(state)
  );

export const useAppViewStore: MachiAppViewStore = Object.assign(useStore, {
  getState,
  setState,
  subscribe
});

export default useAppViewStore;