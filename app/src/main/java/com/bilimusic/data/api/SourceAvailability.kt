package com.bilimusic.data.api

import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.preferences.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 音源可用性快照。
 *
 * [SourceRegistry] 的分发方法都是非 suspend 的（UI 直接按 source 取 provider），
 * 而音源开关存在 DataStore 里（Flow，只能异步读），所以这里用一个常驻协程把开关
 * 收敛成内存快照 [isEnabled]，注册表/榜单仓库只查快照，不做阻塞读。
 *
 * 关闭某音源后：搜索不再分发、取流/歌词/高潮点直接返回 null、榜单目录不再出现该源。
 */
@Singleton
class SourceAvailability @Inject constructor(
    prefs: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    var disabled: Set<MusicSource> = emptySet()
        private set

    init {
        scope.launch {
            combine(
                prefs.sourceQqEnabled,
                prefs.sourceKugouEnabled
            ) { qq, kugou ->
                buildSet {
                    if (!qq) add(MusicSource.QQMUSIC)
                    if (!kugou) add(MusicSource.KUGOU)
                }
            }.collect { disabled = it }
        }
    }

    fun isEnabled(source: MusicSource): Boolean = source !in disabled
}
