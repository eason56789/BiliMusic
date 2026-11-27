package com.bilimusic.ui.screens.player

internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}
internal fun formatDuration(millis: Long): String {
    val totalSeconds = millis / 1000
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
    else String.format("%02d:%02d", m, s)
}
// 歌词偏移格式化：+0.5s / -1.0s
internal fun formatOffset(offsetMs: Int): String {
    if (offsetMs == 0) return "0s"
    val sec = offsetMs / 1000f
    return if (offsetMs > 0) "+${String.format("%.1fs", sec)}" else String.format("%.1fs", sec)
}

/** 数字格式化：1.2万 / 3.4亿（播放量、点赞量用） */
internal fun formatCount(n: Long): String = when {
    n >= 100_000_000 -> String.format("%.1f亿", n / 100_000_000.0)
    n >= 10_000 -> String.format("%.1f万", n / 10_000.0)
    else -> n.toString()
}
