package com.bilimusic.ui.components

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 全局「已下载」歌曲 id 集合（CompositionLocal），供歌单、搜索等任意列表显示下载小勾 ✓。
 * 仅包含手动下载（source != CACHE），不包含自动缓存。
 */
val LocalDownloadedSongIds = staticCompositionLocalOf { emptySet<String>() }

/**
 * 全局「已缓存」歌曲 id 集合（CompositionLocal），显示 "本地" 标签。
 * 仅包含自动缓存（source = CACHE），不包含手动下载。
 */
val LocalCachedSongIds = staticCompositionLocalOf { emptySet<String>() }
