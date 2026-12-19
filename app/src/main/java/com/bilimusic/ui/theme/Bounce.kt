package com.bilimusic.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.IntOffset

/** 平滑无回弹 spring：关闭回弹动画时的页面过渡规格（无过冲、不僵硬） */
fun smoothSpring(): FiniteAnimationSpec<Float> =
    spring(dampingRatio = 1f, stiffness = 380f)

fun smoothSpringIntOffset(): FiniteAnimationSpec<IntOffset> =
    spring(dampingRatio = 1f, stiffness = 380f)

/** 运行时可观察的回弹配置（默认值对齐 MD3 Expressive：bouncy spring） */
object AnimationConfig {
    val dampingRatio = mutableFloatStateOf(1f)
    val stiffness = mutableFloatStateOf(380f)
    val springEnabled = mutableStateOf(false)
}

/** 从当前配置创建回弹 spring，关闭时退回 tween */
fun bounceSpring(): FiniteAnimationSpec<Float> {
    if (!AnimationConfig.springEnabled.value) return tween(300)
    return spring(
        dampingRatio = AnimationConfig.dampingRatio.floatValue.coerceAtLeast(1f),
        stiffness = AnimationConfig.stiffness.floatValue
    )
}

fun bounceGentle(): FiniteAnimationSpec<Float> {
    if (!AnimationConfig.springEnabled.value) return tween(300)
    return spring(
        dampingRatio = AnimationConfig.dampingRatio.floatValue.coerceAtLeast(1f),
        stiffness = AnimationConfig.stiffness.floatValue
    )
}

fun bounceSpringIntOffset(): FiniteAnimationSpec<IntOffset> {
    if (!AnimationConfig.springEnabled.value) return tween(300)
    return spring(
        dampingRatio = AnimationConfig.dampingRatio.floatValue.coerceAtLeast(1f),
        stiffness = AnimationConfig.stiffness.floatValue
    )
}

// ===== Expressive 规格助手（受回弹开关控制）=====
// Material 3 Expressive 的 MotionScheme 自带固定弹性，不感知 App 内的
// AnimationConfig 开关与阻尼/刚度设置；以下助手在开关关闭时退回 tween，
// 保证"关闭回弹动画"对全 App 生效。均在 @Composable 上下文调用。

@Composable
fun <T> expressiveFastSpatial(): FiniteAnimationSpec<T> =
    if (AnimationConfig.springEnabled.value) MaterialTheme.motionScheme.fastSpatialSpec()
    else tween(250)

@Composable
fun <T> expressiveDefaultSpatial(): FiniteAnimationSpec<T> =
    if (AnimationConfig.springEnabled.value) MaterialTheme.motionScheme.defaultSpatialSpec()
    else tween(300)

@Composable
fun <T> expressiveFastEffects(): FiniteAnimationSpec<T> =
    if (AnimationConfig.springEnabled.value) MaterialTheme.motionScheme.fastEffectsSpec()
    else tween(150)

@Composable
fun <T> expressiveDefaultEffects(): FiniteAnimationSpec<T> =
    if (AnimationConfig.springEnabled.value) MaterialTheme.motionScheme.defaultEffectsSpec()
    else tween(200)
