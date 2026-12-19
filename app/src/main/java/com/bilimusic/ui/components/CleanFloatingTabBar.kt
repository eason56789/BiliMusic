package com.bilimusic.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bilimusic.ui.components.neri.NeriGlassSurface
import com.bilimusic.ui.navigation.Screen
import com.bilimusic.ui.theme.neri.NeriMotion
import dev.chrisbanes.haze.HazeState

/**
 * Neri Clean 悬浮玻璃胶囊底栏（移植/简化自 NeriPlayer `CleanFloatingTabBar.kt`）：
 * - 高 64dp、左右与底部距屏 16dp、CircleShape 胶囊
 * - hazeChild 玻璃（背后 tab 列表内容透出被模糊）+ 发丝描边 + 柔和阴影
 * - 选中项 primary、未选中 onSurface 72%；图标 + 10.5sp 标签
 * - 选中胶囊（primary 14%）随 selectedIndex 平滑滑动
 *
 * 注：NeriPlayer 原版的「透镜拖动放大」需自绘 graphicsLayer 与逐帧果冻弹簧，这里简化掉了，
 * 只保留选中胶囊滑动动画。
 */
@Composable
fun CleanFloatingTabBar(
    items: List<Screen>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
    ) {
        NeriGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            shape = CircleShape,
            hazeState = hazeState,
            tintColor = colors.surfaceContainerLow,
            tintAlpha = 0.42f,
            borderColor = colors.onSurface.copy(alpha = 0.12f),
            shadowElevation = 18.dp,
            blurRadius = 28.dp
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val horizontalPadding = 6.dp
                val count = items.size.coerceAtLeast(1)
                val itemWidth = (maxWidth - horizontalPadding * 2) / count
                val pillOffset by animateDpAsState(
                    targetValue = itemWidth * selectedIndex.coerceIn(0, count - 1),
                    animationSpec = NeriMotion.smooth(),
                    label = "tab_pill_offset"
                )
                // 选中胶囊（primary 低透明底）
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .padding(horizontal = horizontalPadding)
                ) {
                    Box(
                        modifier = Modifier
                            .offset(x = pillOffset)
                            .padding(vertical = 7.dp)
                            .width(itemWidth - 8.dp)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(colors.primary.copy(alpha = 0.14f), CircleShape)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = horizontalPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    items.forEachIndexed { index, screen ->
                        val selected = index == selectedIndex
                        val tint by animateColorAsState(
                            targetValue = if (selected) colors.primary else colors.onSurface.copy(alpha = 0.72f),
                            animationSpec = NeriMotion.smooth(),
                            label = "tab_tint"
                        )
                        Column(
                            modifier = Modifier
                                .width(itemWidth)
                                .fillMaxHeight()
                                .semantics {
                                    role = Role.Tab
                                    this.selected = selected
                                }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { onSelect(index) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Crossfade(
                                targetState = selected,
                                animationSpec = NeriMotion.smooth(),
                                label = "nav_icon"
                            ) { isSelected ->
                                Icon(
                                    imageVector = if (isSelected) screen.selectedIcon else screen.unselectedIcon,
                                    contentDescription = screen.title,
                                    tint = tint,
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                            Text(
                                text = screen.title,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = tint,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}