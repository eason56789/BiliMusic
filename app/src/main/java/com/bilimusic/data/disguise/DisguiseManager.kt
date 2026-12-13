package com.bilimusic.data.disguise

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.bilimusic.data.preferences.AppPreferences
import kotlinx.coroutines.flow.first

/**
 * 伪装图标预设 ID。
 * DEFAULT = 恢复应用自带主图标；其余对应 Manifest 里的 activity-alias。
 */
object DisguiseIds {
    const val DEFAULT = ""
    const val CALCULATOR = "calculator"
    const val NOTEBOOK = "notebook"
    const val WEATHER = "weather"

    val ALL: List<String> = listOf(CALCULATOR, NOTEBOOK, WEATHER)

    internal fun componentName(context: Context, id: String): ComponentName? {
        val cls = when (id) {
            CALCULATOR -> "DisguiseCalculator"
            NOTEBOOK -> "DisguiseNotebook"
            WEATHER -> "DisguiseWeather"
            else -> return null
        }
        return ComponentName(context.packageName, "${context.packageName}.$cls")
    }
}

/**
 * 在「主 Activity 与各 alias」之间互斥切换 launcher 图标。
 *
 * 关键顺序：先启用目标组件，再禁用其它组件。若先禁用主 Activity 而 alias 尚未启用，
 * 桌面会直接丢失应用图标，所以这里严格按「先开后关」执行。
 */
class DisguiseManager(private val context: Context) {

    private val pm = context.packageManager
    private val prefs = AppPreferences(context)

    suspend fun applyDisguise(alias: String) {
        val main = ComponentName(
            context.packageName,
            "${context.packageName}.MainActivity"
        )
        val target = if (alias == DisguiseIds.DEFAULT) {
            main
        } else {
            DisguiseIds.componentName(context, alias) ?: main
        }

        pm.setComponentEnabledSetting(
            target,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )

        DisguiseIds.ALL.forEach { id ->
            val comp = DisguiseIds.componentName(context, id) ?: return@forEach
            val state = if (comp == target) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            pm.setComponentEnabledSetting(comp, state, PackageManager.DONT_KILL_APP)
        }

        // 切到伪装图标时再禁用主 Activity；恢复默认时保留主 Activity 启用状态。
        if (alias != DisguiseIds.DEFAULT) {
            pm.setComponentEnabledSetting(
                main,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }

        prefs.setDisguiseAlias(alias)
    }

    /** 启动恢复：按持久化选择重新对齐组件状态（MainActivity 被禁用时由 alias 进入）。 */
    suspend fun restoreOnStartup() {
        val saved = prefs.disguiseAlias.first()
        if (saved != DisguiseIds.DEFAULT) applyDisguise(saved)
    }

    suspend fun currentAlias(): String = prefs.disguiseAlias.first()
}
