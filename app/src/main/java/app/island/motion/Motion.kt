package app.island.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Единый пружинный физический движок приложения.
 * Никаких tween, линейных переходов, LinearEasing или простых fade/slide.
 * Все пресеты точно соответствуют спецификации stiffness / dampingRatio.
 */
object Motion {
    // Пресеты жёсткости и демпфирования (stiffness / dampingRatio)
    const val PRESS_STIFFNESS = 900f
    const val PRESS_DAMPING = 0.6f

    const val SNAPPY_STIFFNESS = 500f
    const val SNAPPY_DAMPING = 0.75f

    const val FLUID_STIFFNESS = 260f
    const val FLUID_DAMPING = 0.82f

    const val BOUNCY_STIFFNESS = 300f
    const val BOUNCY_DAMPING = 0.55f

    const val HEAVY_STIFFNESS = 160f
    const val HEAVY_DAMPING = 0.9f

    /** Базовый шаг каскадного появления (stagger) = 30 мс. */
    const val StaggerStepMs: Long = 30L

    /**
     * Масштабирование частоты пружины для режима замедления в тестере:
     * частота ω = sqrt(k), поэтому k' = k * timeScale^2 сохраняет точный dampingRatio и число колебаний.
     */
    private fun scaledStiffness(stiffness: Float, timeScale: Float): Float {
        val clamped = timeScale.coerceIn(0.15f, 2f)
        return stiffness * clamped * clamped
    }

    fun <T> press(
        visibilityThreshold: T? = null,
        timeScale: Float = 1f
    ): SpringSpec<T> = spring(
        dampingRatio = PRESS_DAMPING,
        stiffness = scaledStiffness(PRESS_STIFFNESS, timeScale),
        visibilityThreshold = visibilityThreshold
    )

    fun <T> snappy(
        visibilityThreshold: T? = null,
        timeScale: Float = 1f
    ): SpringSpec<T> = spring(
        dampingRatio = SNAPPY_DAMPING,
        stiffness = scaledStiffness(SNAPPY_STIFFNESS, timeScale),
        visibilityThreshold = visibilityThreshold
    )

    fun <T> fluid(
        visibilityThreshold: T? = null,
        timeScale: Float = 1f
    ): SpringSpec<T> = spring(
        dampingRatio = FLUID_DAMPING,
        stiffness = scaledStiffness(FLUID_STIFFNESS, timeScale),
        visibilityThreshold = visibilityThreshold
    )

    fun <T> bouncy(
        visibilityThreshold: T? = null,
        timeScale: Float = 1f
    ): SpringSpec<T> = spring(
        dampingRatio = BOUNCY_DAMPING,
        stiffness = scaledStiffness(BOUNCY_STIFFNESS, timeScale),
        visibilityThreshold = visibilityThreshold
    )

    fun <T> heavy(
        visibilityThreshold: T? = null,
        timeScale: Float = 1f
    ): SpringSpec<T> = spring(
        dampingRatio = HEAVY_DAMPING,
        stiffness = scaledStiffness(HEAVY_STIFFNESS, timeScale),
        visibilityThreshold = visibilityThreshold
    )

    // Удобные специализации для Float (с порогом 0.0005f для 120 FPS плавности)
    fun pressFloat(timeScale: Float = 1f): SpringSpec<Float> = press(0.0005f, timeScale)
    fun snappyFloat(timeScale: Float = 1f): SpringSpec<Float> = snappy(0.0005f, timeScale)
    fun fluidFloat(timeScale: Float = 1f): SpringSpec<Float> = fluid(0.0005f, timeScale)
    fun bouncyFloat(timeScale: Float = 1f): SpringSpec<Float> = bouncy(0.0005f, timeScale)
    fun heavyFloat(timeScale: Float = 1f): SpringSpec<Float> = heavy(0.0005f, timeScale)

    // Специализации для геометрических типов
    fun fluidRect(timeScale: Float = 1f): SpringSpec<Rect> = fluid(timeScale = timeScale)
    fun snappyOffset(timeScale: Float = 1f): SpringSpec<Offset> = snappy(timeScale = timeScale)
    fun fluidOffset(timeScale: Float = 1f): SpringSpec<Offset> = fluid(timeScale = timeScale)
    fun bouncyOffset(timeScale: Float = 1f): SpringSpec<Offset> = bouncy(timeScale = timeScale)
    fun fluidIntOffset(timeScale: Float = 1f): SpringSpec<IntOffset> = fluid(timeScale = timeScale)
    fun fluidIntSize(timeScale: Float = 1f): SpringSpec<IntSize> = fluid(timeScale = timeScale)
    fun heavyColor(timeScale: Float = 1f): SpringSpec<Color> = heavy(timeScale = timeScale)
    fun fluidDp(timeScale: Float = 1f): SpringSpec<Dp> = fluid(timeScale = timeScale)

    /**
     * Squash & Stretch с точным сохранением объёма (площади): scaleX * scaleY == 1f.
     * При deform > 0 — растяжение по X и сжатие по Y; при deform < 0 — наоборот.
     */
    fun volumePreservingScaleX(deform: Float, maxDeform: Float = 0.24f): Float {
        val d = deform.coerceIn(-maxDeform, maxDeform)
        return (1f + d).coerceAtLeast(0.5f)
    }

    fun volumePreservingScaleY(deform: Float, maxDeform: Float = 0.24f): Float {
        return 1f / volumePreservingScaleX(deform, maxDeform)
    }

    /**
     * Вычисление объёмно-сохраняющей деформации по скорости движения вдоль оси.
     */
    fun velocityStretchFactor(velocityPxPerSec: Float, sensitivity: Float = 0.00012f, maxStretch: Float = 0.22f): Float {
        val raw = (abs(velocityPxPerSec) * sensitivity).coerceIn(0f, maxStretch)
        return 1f + raw
    }

    /**
     * Физическая кривая резинового натяжения (rubber band) при выходе за пределы.
     * Производная в нуле = 1, плавно насыщается к `limit`.
     */
    fun rubberBand(offset: Float, limit: Float, coefficient: Float = 0.55f): Float {
        if (limit <= 0f || offset == 0f) return 0f
        val d = abs(offset)
        val result = (d * limit * coefficient) / (limit + coefficient * d)
        return result * sign(offset)
    }

    /**
     * Движение по квадратичной дуге Безье между start и end с отклонением controlOffset перпендикулярно хорде.
     */
    fun arcPoint(start: Offset, end: Offset, arcLift: Float, t: Float): Offset {
        val u = t.coerceIn(-0.35f, 1.35f)
        val inv = 1f - u
        val dx = end.x - start.x
        val dy = end.y - start.y
        val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
        // Перпендикуляр к хорде
        val nx = -dy / len
        val ny = dx / len
        val cx = (start.x + end.x) * 0.5f + nx * arcLift
        val cy = (start.y + end.y) * 0.5f + ny * arcLift
        val x = inv * inv * start.x + 2f * inv * u * cx + u * u * end.x
        val y = inv * inv * start.y + 2f * inv * u * cy + u * u * end.y
        return Offset(x, y)
    }

    /**
     * Вычисляет TransformOrigin из локальной точки касания, чтобы элемент рос и сжимался точно в точку касания.
     */
    fun originFromTouch(touchPos: Offset, size: Size): TransformOrigin {
        if (size.width <= 1f || size.height <= 1f) return TransformOrigin.Center
        val px = (touchPos.x / size.width).coerceIn(0.05f, 0.95f)
        val py = (touchPos.y / size.height).coerceIn(0.05f, 0.95f)
        return TransformOrigin(px, py)
    }

    /**
     * Сдвиг задержки stagger с учётом замедления времени в тестере.
     */
    fun staggerDelayMs(index: Int, timeScale: Float = 1f): Long {
        val safeScale = timeScale.coerceIn(0.15f, 2f)
        return ((index * StaggerStepMs) / safeScale).toLong()
    }
}

/** Локальный масштаб времени для экрана-тестера (1.0f = реальное время, 0.35f = slow-mo). */
val LocalMotionTimeScale = compositionLocalOf { 1f }

/**
 * Прерываемый запуск пружины с сохранением текущей скорости (или передачей скорости пальца)
 * и опциональным anticipation-импульсом в противоположную сторону.
 */
fun CoroutineScope.springLaunch(
    animatable: Animatable<Float, AnimationVector1D>,
    target: Float,
    spec: SpringSpec<Float>,
    injectedVelocity: Float? = null,
    anticipationKick: Float = 0f
) = launch {
    val baseVelocity = injectedVelocity ?: animatable.velocity
    val dir = sign(target - animatable.value)
    val finalVelocity = baseVelocity - dir * anticipationKick
    animatable.animateTo(
        targetValue = target,
        animationSpec = spec,
        initialVelocity = finalVelocity
    )
}

/**
 * Быстрая непрерывная пружина 2-го порядка для 60–120 FPS циклов `withFrameNanos`
 * (поверхностная волна громкости, орбитальные капли, скролл-наклон, басовый отклик).
 * Без аллокаций в кадре.
 */
@Stable
class ScalarSpring(
    initial: Float = 0f,
    var stiffness: Float = Motion.FLUID_STIFFNESS,
    var dampingRatio: Float = Motion.FLUID_DAMPING
) {
    var value: Float = initial
    var target: Float = initial
    var velocity: Float = 0f

    fun impulse(deltaVelocity: Float) {
        velocity += deltaVelocity
    }

    fun snapTo(v: Float) {
        value = v
        target = v
        velocity = 0f
    }

    fun step(dtSec: Float, timeScale: Float = 1f): Boolean {
        val dt = (dtSec * timeScale.coerceIn(0.15f, 2f)).coerceIn(0.0001f, 0.033f)
        val c = 2f * dampingRatio * sqrt(stiffness)
        // 2 подшага для безусловной стабильности при stiffness = 900 на 60Hz
        val subDt = dt * 0.5f
        repeat(2) {
            val force = stiffness * (target - value) - c * velocity
            velocity += force * subDt
            value += velocity * subDt
        }
        val settled = abs(target - value) < 0.0004f && abs(velocity) < 0.004f
        if (settled) {
            value = target
            velocity = 0f
        }
        return !settled
    }
}

/**
 * Удобная обёртка для прерываемого перехода с произвольным AnimationVector.
 */
fun <T, V : AnimationVector> CoroutineScope.springTo(
    animatable: Animatable<T, V>,
    target: T,
    spec: SpringSpec<T>,
    initialVelocity: T = animatable.velocity
) = launch {
    animatable.animateTo(
        targetValue = target,
        animationSpec = spec,
        initialVelocity = initialVelocity
    )
}
