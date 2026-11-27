package com.bilimusic.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.bilimusic.ui.theme.StarAccentSpace
import com.bilimusic.ui.theme.StarDeepSpace
import com.bilimusic.ui.theme.StarMidSpace
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

private data class Star(
    val x: Float,
    val y: Float,
    val radius: Float,
    val baseAlpha: Float,
    val twinklePhase: Float
)

private data class Meteor(
    val delay: Float,      // phase offset in the global cycle (0..1)
    val duration: Float,   // fraction of the cycle this meteor is visible
    val startX: Float,     // normalized start x (may start off-screen)
    val startY: Float,     // normalized start y
    val velocityX: Float,  // normalized movement over its full visible duration
    val velocityY: Float,
    val length: Float,     // tail length as a fraction of screen width
    val thickness: Float   // head radius in dp-ish units
)

/** Generates a coherent meteor shower sweeping from top-right down-left. */
private fun generateMeteors(count: Int, seed: Int = 7): List<Meteor> {
    val rng = Random(seed)
    return List(count) {
        Meteor(
            delay = rng.nextFloat(),
            duration = 0.16f + rng.nextFloat() * 0.12f,
            startX = 1f + rng.nextFloat() * 0.25f,
            startY = rng.nextFloat() * 0.55f,
            velocityX = -(0.45f + rng.nextFloat() * 0.3f),
            velocityY = 0.3f + rng.nextFloat() * 0.2f,
            length = 0.09f + rng.nextFloat() * 0.06f,
            thickness = 1.0f + rng.nextFloat() * 1.5f
        )
    }
}

@Composable
fun StarryBackground(
    starCount: Int = 150,
    meteorCount: Int = 6,
    modifier: Modifier = Modifier
) {
    val stars = remember {
        val rng = Random(42) // fixed seed for consistency
        List(starCount) {
            Star(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                radius = rng.nextFloat() * 2.5f + 0.5f,
                baseAlpha = rng.nextFloat() * 0.7f + 0.3f,
                twinklePhase = rng.nextFloat() * 2f * Math.PI.toFloat()
            )
        }
    }
    val meteors = remember { generateMeteors(meteorCount) }

    val infiniteTransition = rememberInfiniteTransition(label = "star_twinkle")

    val globalPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "global_twinkle_phase"
    )

    val meteorCycle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "meteor_cycle"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        // Deep space background layers (flat colors, no gradients)
        drawRect(StarDeepSpace)
        drawRect(StarMidSpace.copy(alpha = 0.3f))
        drawRect(StarAccentSpace.copy(alpha = 0.15f))

        // Twinkling stars
        stars.forEach { star ->
            val individualPhase = (globalPhase + star.twinklePhase) % 1f
            val alpha = star.baseAlpha * (0.5f + 0.5f * individualPhase)
            drawCircle(
                color = Color.White.copy(alpha = alpha.coerceIn(0f, 1f)),
                radius = star.radius,
                center = Offset(star.x * size.width, star.y * size.height)
            )
            if (star.radius > 2f && alpha > 0.7f) {
                drawCircle(
                    color = Color.White.copy(alpha = alpha * 0.15f),
                    radius = star.radius * 3f,
                    center = Offset(star.x * size.width, star.y * size.height)
                )
            }
        }

        // Meteor shower — each meteor streaks from top-right down to the left.
        meteors.forEach { meteor ->
            val cycleT = (meteorCycle + meteor.delay) % 1f
            if (cycleT >= meteor.duration) return@forEach
            val progress = cycleT / meteor.duration // 0..1 across its visible arc

            val headX = (meteor.startX + meteor.velocityX * progress) * size.width
            val headY = (meteor.startY + meteor.velocityY * progress) * size.height

            val speed = sqrt(meteor.velocityX * meteor.velocityX + meteor.velocityY * meteor.velocityY)
            if (speed == 0f) return@forEach
            val dirX = meteor.velocityX / speed
            val dirY = meteor.velocityY / speed
            val tailLengthPx = meteor.length * size.width

            // Tail: stepped alpha falloff (flat-color steps, not a gradient).
            val steps = 10
            for (i in steps downTo 1) {
                val f = i.toFloat() / steps
                val alpha = (1f - f).pow(2f) * 0.85f
                if (alpha <= 0.02f) continue
                drawCircle(
                    color = Color.White.copy(alpha = alpha),
                    radius = meteor.thickness * (0.4f + 0.6f * (1f - f)),
                    center = Offset(
                        headX - dirX * tailLengthPx * f,
                        headY - dirY * tailLengthPx * f
                    )
                )
            }
            // Bright head
            drawCircle(
                color = Color.White,
                radius = meteor.thickness * 1.3f,
                center = Offset(headX, headY)
            )
        }
    }
}
