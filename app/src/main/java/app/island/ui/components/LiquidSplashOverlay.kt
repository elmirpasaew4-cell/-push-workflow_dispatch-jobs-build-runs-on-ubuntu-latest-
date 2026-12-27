package app.island.ui.components

import android.graphics.RuntimeShader
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import app.island.glass.LiquidGlassShaders
import app.island.glass.LocalGyroLight
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Анимация №1: Запуск приложения — 5 стеклянных капель слетаются по дугам,
 * сливаются в центре через AGSL smooth min (smin), набухают (anticipation),
 * затем раскрываются и передают эстафету интерфейсу со stagger 30 мс.
 */
@Composable
fun LiquidSplashChoreography(
    triggerKey: Int,
    accentColor: Color,
    secondaryColor: Color,
    onRevealUi: () -> Unit,
    modifier: Modifier = Modifier
) {
    val gyro = LocalGyroLight.current
    val timeScale = LocalMotionTimeScale.current

    // Фазы: gather (0->1 слетаются), mergeSwell (0->1 слияние + anticipation), unfold (0->1 раскрытие в UI)
    val gather = remember { Animatable(0f) }
    val mergeSwell = remember { Animatable(0f) }
    val unfold = remember { Animatable(0f) }

    val shader = remember { RuntimeShader(LiquidGlassShaders.SmoothMinMetaballStandaloneAgsl) }
    val brush = remember(shader) { ShaderBrush(shader) }
    var elapsed by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(triggerKey, timeScale) {
        gather.snapTo(0f)
        mergeSwell.snapTo(0f)
        unfold.snapTo(0f)

        // 1. Капли слетаются по дугам (Fluid 260/0.82)
        val gatherJob = launch {
            gather.animateTo(1f, Motion.fluidFloat(timeScale))
        }
        delay(Motion.staggerDelayMs(8, timeScale))
        // 2. Слияние + упругое набухание в центре (Bouncy 300/0.55)
        launch {
            mergeSwell.animateTo(1f, Motion.bouncyFloat(timeScale), initialVelocity = 2.4f)
        }
        gatherJob.join()
        delay(Motion.staggerDelayMs(3, timeScale))
        // 3. Раскрытие в интерфейс с отдачей и каскадом 30 мс
        onRevealUi()
        unfold.animateTo(1f, Motion.fluidFloat(timeScale), initialVelocity = 1.6f)
    }

    LaunchedEffect(triggerKey, timeScale) {
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (lastNs == 0L) lastNs = now
                elapsed += ((now - lastNs) / 1e9f).coerceIn(0f, 0.05f) * timeScale
                lastNs = now
            }
        }
    }

    if (unfold.value < 0.995f) {
        Canvas(
            modifier = modifier
                .fillMaxSize()
                .graphicsLayer {
                    val u = unfold.value
                    alpha = (1f - u * 1.15f).coerceIn(0f, 1f)
                    val s = 1f + u * 0.45f
                    scaleX = s
                    scaleY = s
                }
        ) {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val cx = w * 0.5f
            val cy = h * 0.46f
            val g = gather.value
            val sw = mergeSwell.value
            val u = unfold.value

            // 5 стартовых точек по периметру, слетающихся по квадратичным дугам в центр
            val starts = arrayOf(
                Offset(w * 0.14f, h * 0.18f),
                Offset(w * 0.86f, h * 0.22f),
                Offset(w * 0.12f, h * 0.78f),
                Offset(w * 0.88f, h * 0.74f),
                Offset(w * 0.50f, h * 0.12f)
            )
            val targets = arrayOf(
                Offset(w * 0.50f, h * 0.16f), // шапка
                Offset(w * 0.50f, h * 0.42f), // обложка
                Offset(w * 0.30f, h * 0.68f), // таймлайн
                Offset(w * 0.70f, h * 0.68f), // кнопки
                Offset(w * 0.50f, h * 0.86f)  // мини-плеер/док
            )
            val arcLifts = floatArrayOf(110f, -120f, -95f, 105f, 75f)
            val baseRadii = floatArrayOf(36f, 42f, 34f, 38f, 30f)

            val center = Offset(cx, cy)
            val coords = Array(6) { floatArrayOf(0f, 0f, 0f, 1f) }
            for (i in 0 until 5) {
                val pIn = Motion.arcPoint(starts[i], center, arcLifts[i], g)
                val pOut = Motion.arcPoint(center, targets[i], -arcLifts[i] * 0.65f, u)
                val px = if (u > 0.01f) pOut.x else pIn.x
                val py = if (u > 0.01f) pOut.y else pIn.y
                val rad = baseRadii[i] * (0.75f + 0.5f * g) * (1f + sw * 0.24f) * (1f - u * 0.32f)
                val stretch = 1f + (1f - g) * 0.35f + u * 0.3f
                coords[i] = floatArrayOf(px, py, rad.coerceAtLeast(1f), stretch)
            }
            // Центральное ядро слияния
            val coreR = (22f + sw * 52f) * (1f - u * 0.85f)
            coords[5] = floatArrayOf(cx, cy, coreR.coerceAtLeast(0.5f), 1f - sw * 0.08f)

            shader.setFloatUniform("size", w, h)
            shader.setFloatUniform("d0", coords[0][0], coords[0][1], coords[0][2], coords[0][3])
            shader.setFloatUniform("d1", coords[1][0], coords[1][1], coords[1][2], coords[1][3])
            shader.setFloatUniform("d2", coords[2][0], coords[2][1], coords[2][2], coords[2][3])
            shader.setFloatUniform("d3", coords[3][0], coords[3][1], coords[3][2], coords[3][3])
            shader.setFloatUniform("d4", coords[4][0], coords[4][1], coords[4][2], coords[4][3])
            shader.setFloatUniform("d5", coords[5][0], coords[5][1], coords[5][2], coords[5][3])
            shader.setFloatUniform("d6", 0f, 0f, 0f, 1f)
            shader.setFloatUniform("d7", 0f, 0f, 0f, 1f)
            shader.setFloatUniform("smoothK", 54f * (1f - u * 0.55f) + 14f)
            shader.setFloatUniform("gyroTilt", gyro.tiltX, gyro.tiltY)
            shader.setFloatUniform("tintColor", accentColor.red, accentColor.green, accentColor.blue, 1f)
            shader.setFloatUniform("accentColor", secondaryColor.red, secondaryColor.green, secondaryColor.blue, 1f)
            shader.setFloatUniform("time", elapsed)
            drawRect(brush = brush)
        }
    }
}

/**
 * Контейнер каскадного пружинного появления элементов интерфейса (stagger 30 мс, движение по дуге + squash/stretch).
 * Никакого простого fade/slide!
 */
@Composable
fun StaggeredLiquidEntrance(
    visible: Boolean,
    index: Int,
    arcSide: Float = 1f,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val timeScale = LocalMotionTimeScale.current
    val progress = remember { Animatable(if (visible) 1f else 0f) }

    LaunchedEffect(visible, timeScale) {
        if (visible) {
            delay(Motion.staggerDelayMs(index, timeScale))
            progress.animateTo(1f, Motion.fluidFloat(timeScale), initialVelocity = 1.2f)
        } else {
            progress.animateTo(0f, Motion.snappyFloat(timeScale))
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            val inv = (1f - p).coerceAtLeast(0f)
            val arc = Motion.arcPoint(
                start = Offset(arcSide * 26f, 44f),
                end = Offset.Zero,
                arcLift = arcSide * 28f,
                t = p
            )
            translationX = arc.x
            translationY = arc.y
            val baseScale = (0.72f + 0.28f * p).coerceAtLeast(0.01f)
            val deform = inv * 0.14f
            scaleX = baseScale * Motion.volumePreservingScaleX(-deform)
            scaleY = baseScale * Motion.volumePreservingScaleY(-deform)
            alpha = (p * 1.25f).coerceIn(0f, 1f)
        }
    ) {
        content()
    }
}
