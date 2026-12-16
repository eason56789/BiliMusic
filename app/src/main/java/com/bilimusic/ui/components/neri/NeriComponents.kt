package com.bilimusic.ui.components.neri

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.theme.neri.LocalHasCustomBackground
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import com.bilimusic.ui.theme.neri.NeriMotion

/**
 * Neri 大标题（iOS Large Title 风）：headlineLarge 粗体、紧字距；
 * 提供 [collapsedFraction] 时随滚动轻微渐隐 + 上移（0 = 完全展开，1 = 完全折叠）。
 */
@Composable
fun NeriLargeTitle(
    text: String,
    modifier: Modifier = Modifier,
    collapsedFraction: Float = 0f,
    subtitle: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val f = collapsedFraction.coerceIn(0f, 1f)
    Column(
        modifier = modifier
            .graphicsLayer {
                alpha = 1f - f * 0.9f
                translationY = -f * 12.dp.toPx()
            }
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.headlineLarge.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.016f * 30).sp
            ),
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/** 顶部标准大标题栏：左右 20dp 边距 + 大标题 + 可选的右侧操作 */
@Composable
fun NeriLargeTopBar(
    title: String,
    modifier: Modifier = Modifier,
    collapsedFraction: Float = 0f,
    subtitle: String? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val tokens = LocalNeriDesign.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = tokens.pageHorizontalPadding,
                end = tokens.pageHorizontalPadding,
                top = 14.dp,
                bottom = 4.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) {
            NeriLargeTitle(text = title, collapsedFraction = collapsedFraction, subtitle = subtitle)
        }
        if (actions != null) actions()
    }
}

/**
 * 分区标题：Clean 风格纯文字 + 可选 chevron（去掉了旧版图标圆底）。
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailingText: String? = null,
    showChevron: Boolean = onClick != null,
) {
    val colors = MaterialTheme.colorScheme
    val clickMod = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else Modifier
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .then(clickMod)
            .heightIn(min = 36.dp)
            .padding(top = 2.dp, bottom = 2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (trailingText != null) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * Neri 歌曲行：可选序号（primary 色，28dp 固定宽）+ 44dp 连续圆角（10dp）封面
 * + titleSmall / bodySmall onSurfaceVariant + 右侧 MoreVert。
 */
@Composable
fun NeriSongRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverUrl: String? = null,
    index: Int? = null,
    onMoreClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    coverModifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    highlightColor: Color? = null,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = LocalNeriDesign.current
    val rowMod = if (onLongClick != null) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.clickable(onClick = onClick)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(if (highlightColor != null) Modifier.background(highlightColor) else Modifier)
            .then(rowMod)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (index != null) {
            Text(
                text = index.toString(),
                style = MaterialTheme.typography.titleSmall,
                color = colors.primary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                modifier = Modifier
                    .width(30.dp)
                    .padding(end = 6.dp)
            )
        }
        BiliAsyncImage(
            model = coverUrl,
            contentDescription = title,
            modifier = Modifier
                .size(44.dp)
                .clip(tokens.coverSmallShape)
                .then(coverModifier)
        )
        Spacer(Modifier.width(10.dp))
        Column(
            Modifier
                .weight(1f)
                .padding(end = 4.dp)
        ) {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            if (footer != null) footer()
        }
        if (trailing != null) trailing()
        if (onMoreClick != null) {
            IconButton(onClick = onMoreClick, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = "更多",
                    tint = colors.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Clean 胶囊搜索框（移植 NeriPlayer CleanSearchField）：
 * 46dp 高、CircleShape、onSurface 6% 填充、聚焦时 primary 50% 细环、搜索图标着色、清除按钮缩放出现。
 */
@Composable
fun CleanSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val ring by animateColorAsState(
        targetValue = if (focused) colors.primary.copy(alpha = 0.5f) else Color.Transparent,
        animationSpec = NeriMotion.smooth(),
        label = "clean_search_ring"
    )
    val iconTint by animateColorAsState(
        targetValue = if (focused) colors.primary else colors.onSurfaceVariant,
        animationSpec = NeriMotion.smooth(),
        label = "clean_search_icon"
    )
    val fill = if (LocalHasCustomBackground.current) colors.onSurface.copy(alpha = 0.08f)
    else colors.onSurface.copy(alpha = 0.06f)

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        interactionSource = interactionSource,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            onSearch?.invoke()
            focusManager.clearFocus()
        }),
        modifier = modifier
            .height(46.dp)
            .clip(CircleShape)
            .background(fill, CircleShape)
            .border(1.dp, ring, CircleShape),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 15.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
                AnimatedVisibility(
                    visible = value.isNotEmpty(),
                    enter = fadeIn() + scaleIn(initialScale = 0.6f),
                    exit = fadeOut() + scaleOut(targetScale = 0.6f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable {
                                onValueChange("")
                                onClear?.invoke()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .background(colors.onSurfaceVariant.copy(alpha = 0.55f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "清除",
                                tint = colors.surface,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
            }
        }
    )
}

/**
 * Clean 胶囊分段控件：onSurface 6% 轨道 + 选中项 primary 14% 胶囊（颜色做平滑过渡）。
 */
@Composable
fun CleanSegmentedTabs(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 38.dp,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(colors.onSurface.copy(alpha = 0.06f), CircleShape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val bg by animateColorAsState(
                targetValue = if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent,
                animationSpec = NeriMotion.smooth(),
                label = "seg_bg"
            )
            val fg by animateColorAsState(
                targetValue = if (selected) colors.primary else colors.onSurfaceVariant,
                animationSpec = NeriMotion.smooth(),
                label = "seg_fg"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(height - 6.dp)
                    .clip(CircleShape)
                    .background(bg, CircleShape)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Clean 筛选 chip：选中 primary 淡底 + primary 文字，未选中 onSurface 6% 底 + onSurfaceVariant */
@Composable
fun NeriChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) colors.primary.copy(alpha = 0.14f) else colors.onSurface.copy(alpha = 0.06f),
        animationSpec = NeriMotion.smooth(),
        label = "chip_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.onSurfaceVariant,
        animationSpec = NeriMotion.smooth(),
        label = "chip_fg"
    )
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(bg, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1
        )
    }
}

/** Clean 开关：开 = primary 轨道 / onPrimary 拇指；关 = onSurface 12% 轨道 / surface 拇指 */
@Composable
fun NeriSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.onPrimary,
            checkedTrackColor = colors.primary,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = colors.surfaceDim,
            uncheckedTrackColor = colors.onSurface.copy(alpha = 0.12f),
            uncheckedBorderColor = Color.Transparent,
            disabledCheckedTrackColor = colors.primary.copy(alpha = 0.4f),
            disabledUncheckedTrackColor = colors.onSurface.copy(alpha = 0.08f),
        )
    )
}

/** Clean 分组卡片：22dp 圆角、surfaceContainerLow 底、6% 发丝描边 */
@Composable
fun NeriGroupCard(
    modifier: Modifier = Modifier,
    contentPadding: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val tokens = LocalNeriDesign.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(tokens.groupShape)
            .background(colors.surfaceContainerLow, tokens.groupShape)
            .border(0.5.dp, colors.onSurface.copy(alpha = tokens.hairlineAlpha + 0.02f), tokens.groupShape)
            .then(if (contentPadding) Modifier.padding(vertical = 4.dp) else Modifier),
        content = content
    )
}

/** 设置分组内的发丝分隔线（左侧缩进避开图标） */
@Composable
fun NeriGroupDivider(modifier: Modifier = Modifier, startIndent: Dp = 52.dp) {
    val colors = MaterialTheme.colorScheme
    HorizontalDivider(
        modifier = modifier.padding(start = startIndent, end = 16.dp),
        thickness = 0.5.dp,
        color = colors.onSurface.copy(alpha = 0.06f)
    )
}

/**
 * Settings 行：primary 图标 + 标题（+ 副标题）+ 右侧 value / switch / chevron，整行可点击。
 */
@Composable
fun NeriSettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    trailingText: String? = null,
    showChevron: Boolean = onClick != null && trailingText == null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick)
                else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 13.dp)
            .alpha(if (enabled) 1f else 0.45f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(iconTint.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailingText != null) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.padding(start = 2.dp).size(20.dp)
            )
        }
    }
}

/** Clean 卡片容器（20dp 圆角，surfaceContainerLow 底 + 6% 发丝边） */
@Composable
fun NeriCard(
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = LocalNeriDesign.current.cardShape,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val base = modifier
        .clip(shape)
        .background(color, shape)
        .border(0.5.dp, colors.onSurface.copy(alpha = 0.06f), shape)
    Box(
        modifier = if (onClick != null) base.clickable(onClick = onClick) else base,
        content = content
    )
}

/** 判断当前是否暗色（用于玻璃按钮等需要区分明暗的色调） */
@Composable
fun isNeriDark(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f