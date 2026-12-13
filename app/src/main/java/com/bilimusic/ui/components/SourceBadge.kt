package com.bilimusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bilimusic.data.model.MusicSource

/**
 * 音源徽章：半透明品牌色底 + 品牌色字（对齐桌面端 `lib/sourceBadge.ts`）。
 *
 * 用于榜单 / 收藏 / 歌单等列表行的来源标识，深浅主题通用。
 */
@Composable
fun SourceBadge(source: MusicSource, modifier: Modifier = Modifier) {
    val bg = when (source) {
        MusicSource.NETEASE -> Color(0xFFC9314B).copy(alpha = 0.12f)
        MusicSource.BILIBILI -> Color(0xFF0F6CBD).copy(alpha = 0.12f)
        MusicSource.LOCAL -> Color(0xFF13A10E).copy(alpha = 0.12f)
        MusicSource.QQMUSIC -> Color(0xFF31C27C).copy(alpha = 0.14f)
        MusicSource.KUGOU -> Color(0xFF2CA9E1).copy(alpha = 0.14f)
        MusicSource.QISHUI -> Color(0xFF22C8B5).copy(alpha = 0.14f)
    }
    val fg = when (source) {
        MusicSource.NETEASE -> Color(0xFFC9314B)
        MusicSource.BILIBILI -> Color(0xFF0F6CBD)
        MusicSource.LOCAL -> Color(0xFF13A10E)
        MusicSource.QQMUSIC -> Color(0xFF31C27C)
        MusicSource.KUGOU -> Color(0xFF2CA9E1)
        MusicSource.QISHUI -> Color(0xFF22C8B5)
    }
    Text(
        text = source.label,
        style = MaterialTheme.typography.labelSmall,
        color = fg,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}
