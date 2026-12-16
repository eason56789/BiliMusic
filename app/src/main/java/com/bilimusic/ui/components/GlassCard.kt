package com.bilimusic.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import com.bilimusic.ui.theme.neri.NeriMotion

/**
 * Neri Clean 毛玻璃卡片（升级自旧 Expressive Card）：
 * 20dp 卡片圆角 + 半透明 surfaceContainerHigh 底 + 8% 发丝描边 + smooth spring 进出场。
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(24.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = LocalNeriDesign.current
    val shape = tokens.cardShape
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = NeriMotion.smooth()) + slideInVertically(
            animationSpec = NeriMotion.smooth(),
            initialOffsetY = { it / 8 }
        ),
        exit = fadeOut(animationSpec = spring(dampingRatio = 1f, stiffness = 1000f))
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f), shape)
                .border(0.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), shape)
                .padding(contentPadding),
            content = content
        )
    }
}