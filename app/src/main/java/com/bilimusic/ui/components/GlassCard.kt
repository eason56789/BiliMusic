package com.bilimusic.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 毛玻璃卡片（来自 nextgen 引导页），Expressive 化：
 * 更圆润的 extraLarge 形状 + expressive spring 进出场。
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(24.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(
            animationSpec = spring(
                dampingRatio = 0.8f,
                stiffness = 380f
            )
        ) + slideInVertically(
            animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
            initialOffsetY = { it / 8 }
        ),
        exit = fadeOut(
            animationSpec = spring(
                dampingRatio = 1f,
                stiffness = 1000f
            )
        )
    ) {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.25f)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content
            )
        }
    }
}
