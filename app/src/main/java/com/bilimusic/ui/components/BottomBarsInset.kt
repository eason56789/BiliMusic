package com.bilimusic.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 当前底部悬浮条（迷你播放条 + 胶囊底栏）占用的高度。
 * 页面滚动内容不再整体裁在悬浮条上方，而是滚动到悬浮条后面（毛玻璃模糊的来源），
 * 各列表把自己的 contentPadding bottom 加上这个值，保证最后一项仍可完整滚出。
 */
val LocalBottomBarsInset = staticCompositionLocalOf { 96.dp }

/** 列表底部留白：悬浮条高度 + 基础留白（默认 24dp） */
@Composable
fun bottomScrollPadding(base: Dp = 24.dp): Dp = LocalBottomBarsInset.current + base