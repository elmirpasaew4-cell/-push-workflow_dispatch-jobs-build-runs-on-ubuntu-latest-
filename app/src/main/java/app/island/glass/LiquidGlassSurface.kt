package app.island.glass

import android.graphics.RenderEffect
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import app.island.motion.springLaunch
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.effect
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.kyant.shapes.RoundedRectangularShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Интерактивное состояние касания / вмятины / волны / долгого нажатия для любого стеклянного элемента.
 * Реализует анимации №2 (касание: 0.92, вмятина, усиление преломления, волна, блик за пальцем),
 * №3 (отпускание: отскок с 1–2 колебаниями + squash/stretch + вибрация)
 * и №4 (долгое нажатие: набухание капли + отталкивание соседей).
 */
@Stable
class LiquidTouchState(
    private val scope: CoroutineScope,
    private val timeScaleProvider: () -> Float
) {
    val scale = Animatable(1f)
    val squashDeform = Animatable(0f) // >0 растяжение по X и сжатие по Y (scaleX * scaleY == 1)
    val dent = Animatable(0f)         // глубина AGSL-вмятины под пальцем 0..1
    val rippleProgress = Animatable(1f)
    val rippleAmp = Animatable(0f)
    val swell = Animatable(0f)        // набухание при долгом нажатии 0..1

    var touchPos by mutableStateOf(Offset.Zero)
    var rippleOrigin by mutableStateOf(Offset.Zero)
    var componentSize by mutableStateOf(Size.Zero)
    var isPressed by mutableStateOf(false)
        private set
    var isLongPressed by mutableStateOf(false)
        private set

    private var rippleJob: Job? = null

    fun onPressDown(position: Offset) {
        isPressed = true
        isLongPressed = false
        touchPos = position
        rippleOrigin = position
        val ts = timeScaleProvider()
        // №2: масштаб 0.92 с пресетом press (900/0.6)
        scope.springLaunch(scale, 0.92f, Motion.pressFloat(ts))
        // Лёгкое сжатие по вертикали с сохранением объёма
        scope.springLaunch(squashDeform, 0.045f, Motion.pressFloat(ts))
        // Вмятина под пальцем + усиление преломления
        scope.springLaunch(dent, 1f, Motion.pressFloat(ts))
        // Капиллярная волна от точки касания
        rippleJob?.cancel()
        rippleJob = scope.launch {
            rippleProgress.snapTo(0.01f)
            rippleAmp.snapTo(1f)
            launch { rippleProgress.animateTo(1f, Motion.fluidFloat(ts)) }
            launch { rippleAmp.animateTo(0f, Motion.heavyFloat(ts)) }
        }
    }

    fun onMove(position: Offset) {
        val dx = position.x - touchPos.x
        val dy = position.y - touchPos.y
        touchPos = position
        // Динамический наклон объёма при движении пальца
        val dragDeform = ((abs(dx) - abs(dy)) * 0.0025f).coerceIn(-0.08f, 0.08f)
        scope.launch {
            squashDeform.snapTo((squashDeform.value + dragDeform).coerceIn(-0.1f, 0.1f))
        }
    }

    fun onLongPressStart() {
        if (!isPressed) return
        isLongPressed = true
        val ts = timeScaleProvider()
        // №4: капля набухает до 1.13 с упругой отдачей
        scope.springLaunch(swell, 1f, Motion.bouncyFloat(ts))
        scope.springLaunch(scale, 1.13f, Motion.bouncyFloat(ts), anticipationKick = 1.4f)
        scope.springLaunch(squashDeform, -0.055f, Motion.snappyFloat(ts))
    }

    fun onRelease(cancelled: Boolean = false) {
        val wasLong = isLongPressed
        isPressed = false
        isLongPressed = false
        val ts = timeScaleProvider()
        // №3: отскок с 1–2 затухающими колебаниями (preset bouncy 300/0.55) + импульс скорости
        val releaseBoost = if (cancelled) 0.5f else if (wasLong) -2.2f else 2.6f
        scope.springLaunch(scale, 1f, Motion.bouncyFloat(ts), injectedVelocity = releaseBoost)
        scope.springLaunch(squashDeform, 0f, Motion.bouncyFloat(ts), injectedVelocity = -1.8f)
        scope.springLaunch(dent, 0f, Motion.snappyFloat(ts))
        scope.springLaunch(swell, 0f, Motion.bouncyFloat(ts))
    }

    /** Программный триггер для экрана-тестера. */
    fun triggerTestTap(origin: Offset = Offset(componentSize.width * 0.38f, componentSize.height * 0.42f)) {
        scope.launch {
            onPressDown(origin)
            delay((190 / timeScaleProvider().coerceIn(0.2f, 2f)).toLong())
            onRelease(cancelled = false)
        }
    }

    fun triggerTestLongPress(origin: Offset = Offset(componentSize.width * 0.5f, componentSize.height * 0.5f)) {
        scope.launch {
            onPressDown(origin)
            delay((260 / timeScaleProvider().coerceIn(0.2f, 2f)).toLong())
            onLongPressStart()
            delay((680 / timeScaleProvider().coerceIn(0.2f, 2f)).toLong())
            onRelease(cancelled = false)
        }
    }
}

@Composable
fun rememberLiquidTouchState(): LiquidTouchState {
    val scope = rememberCoroutineScope()
    val timeScale = LocalMotionTimeScale.current
    val timeScaleRef = remember { floatArrayOf(timeScale) }
    timeScaleRef[0] = timeScale
    return remember(scope) {
        LiquidTouchState(scope = scope, timeScaleProvider = { timeScaleRef[0] })
    }
}

/**
 * Вешает прерываемую обработку касания, удержания и тактильного отклика на любой элемент.
 */
fun Modifier.liquidTouchInteraction(
    touchState: LiquidTouchState,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    onLongPressChange: ((Boolean) -> Unit)? = null,
    enableHaptics: Boolean = true
): Modifier = composed {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val timeScale = LocalMotionTimeScale.current

    this
        .onSizeChanged { size ->
            touchState.componentSize = size.toSize()
            if (touchState.touchPos == Offset.Zero) {
                touchState.touchPos = Offset(size.width * 0.5f, size.height * 0.5f)
            }
        }
        .pointerInput(onClick, onLongPress, onLongPressChange, enableHaptics, timeScale) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                touchState.onPressDown(down.position)
                if (enableHaptics) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }

                var longTriggered = false
                val longJob = if (onLongPress != null || onLongPressChange != null) {
                    scope.launch {
                        delay(340L)
                        if (touchState.isPressed) {
                            longTriggered = true
                            touchState.onLongPressStart()
                            onLongPressChange?.invoke(true)
                            onLongPress?.invoke()
                            if (enableHaptics) {
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            }
                        }
                    }
                } else null

                var pointerUp = false
                var movedTooFar = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    touchState.onMove(change.position)
                    val delta = change.position - down.position
                    if (delta.getDistance() > viewConfiguration.touchSlop * 2.2f) {
                        movedTooFar = true
                        longJob?.cancel()
                    }
                    if (change.changedToUpIgnoreConsumed()) {
                        pointerUp = true
                        break
                    }
                    if (!change.pressed) {
                        break
                    }
                }

                longJob?.cancel()
                if (longTriggered) {
                    onLongPressChange?.invoke(false)
                }
                touchState.onRelease(cancelled = !pointerUp || movedTooFar)
                if (pointerUp && !movedTooFar && !longTriggered) {
                    if (enableHaptics) {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY_RELEASE)
                    }
                    onClick?.invoke()
                }
            }
        }
}

/**
 * Главный модификатор Настоящего Жидкого Стекла поверх `io.github.kyant0:backdrop:1.0.6`.
 * - Рефракция фона у краёв с увеличением, глубиной (`depthEffect = true`) и RGB-дисперсией (`chromaticAberration = true`).
 * - Чистый центр: blur строго <= 2.dp, никакой белой плёнки!
 * - AGSL-вмятина и волна от точки касания, Френель-кромка, живой блик от гироскопа и пальца, тень.
 * - Все динамические параметры читаются в фазе Draw/GraphicsLayer без лишних рекомпозиций.
 */
@Composable
fun Modifier.liquidGlass(
    backdrop: Backdrop,
    shape: () -> Shape = { Capsule() },
    touchState: LiquidTouchState? = null,
    refractionHeight: Dp = 14.dp,
    refractionAmount: Dp = 26.dp,
    blurRadius: Dp = 1.2.dp,
    fresnelIntensity: Float = 0.85f,
    tint: Color = Color.Transparent,
    shadowRadius: Dp = 18.dp,
    shadowAlpha: Float = 0.24f,
    extraLayerBlock: (GraphicsLayerScope.() -> Unit)? = null
): Modifier {
    val gyro = LocalGyroLight.current
    val safeBlurDp = blurRadius.coerceIn(0.dp, 2.dp)

    return this.drawBackdrop(
        backdrop = backdrop,
        shape = shape,
        effects = {
            vibrancy()
            if (safeBlurDp > 0.dp) {
                blur(safeBlurDp.toPx())
            }
            val dentVal = touchState?.dent?.value ?: 0f
            val swellVal = touchState?.swell?.value ?: 0f
            // При касании или набухании преломление линзы заметно усиливается
            val boost = 1f + dentVal * 0.48f + swellVal * 0.35f
            val minDim = size.minDimension.coerceAtLeast(1f)
            val effectiveHeight = (refractionHeight.toPx() * boost).coerceAtMost(minDim * 0.48f)
            val effectiveAmount = (refractionAmount.toPx() * boost).coerceAtMost(minDim * 0.65f)
            lens(
                refractionHeight = effectiveHeight,
                refractionAmount = effectiveAmount,
                depthEffect = true,
                chromaticAberration = true
            )
            // Второй AGSL проход: вмятина под пальцем + волна + Френель + блик от гироскопа
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val rippleAmpVal = touchState?.rippleAmp?.value ?: 0f
                if (dentVal > 0.002f || rippleAmpVal > 0.002f || fresnelIntensity > 0.01f) {
                    val shader = obtainRuntimeShader(
                        "LiquidTouchDent",
                        LiquidGlassShaders.LiquidTouchDentAgsl
                    )
                    val radii = extractCornerRadii(this)
                    val tp = touchState?.touchPos ?: Offset(size.width * 0.5f, size.height * 0.5f)
                    val ro = touchState?.rippleOrigin ?: tp
                    shader.setFloatUniform("size", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                    shader.setFloatUniform("offset", -padding, -padding)
                    shader.setFloatUniform("cornerRadii", radii)
                    shader.setFloatUniform("touchPos", tp.x, tp.y)
                    shader.setFloatUniform("dentStrength", dentVal + swellVal * 0.45f)
                    shader.setFloatUniform("rippleOrigin", ro.x, ro.y)
                    shader.setFloatUniform("rippleProgress", touchState?.rippleProgress?.value ?: 1f)
                    shader.setFloatUniform("rippleAmp", rippleAmpVal)
                    shader.setFloatUniform("gyroTilt", gyro.tiltX, gyro.tiltY)
                    shader.setFloatUniform("fresnelStrength", fresnelIntensity)
                    effect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
                }
            }
        },
        highlight = {
            val dentVal = touchState?.dent?.value ?: 0f
            val swellVal = touchState?.swell?.value ?: 0f
            // Кромка и острый блик вращаются вслед за гироскопом
            Highlight(
                width = (0.85f + dentVal * 0.35f + swellVal * 0.25f).dp,
                blurRadius = 0.45.dp,
                alpha = (0.82f + dentVal * 0.18f).coerceAtMost(1f),
                style = HighlightStyle.Default(
                    color = Color.White.copy(alpha = 0.72f),
                    blendMode = BlendMode.Plus,
                    angle = gyro.lightAngleDeg,
                    falloff = 1.15f
                )
            )
        },
        shadow = {
            val swellVal = touchState?.swell?.value ?: 0f
            val dentVal = touchState?.dent?.value ?: 0f
            val dynRadius = shadowRadius * (1f - dentVal * 0.25f + swellVal * 0.55f)
            Shadow(
                radius = dynRadius.coerceAtLeast(4.dp),
                offset = DpOffset(
                    x = (gyro.tiltX * 5f).dp,
                    y = (5f + gyro.tiltY * 4f + swellVal * 4f - dentVal * 2f).dp
                ),
                color = Color.Black.copy(alpha = (shadowAlpha + swellVal * 0.12f).coerceIn(0f, 0.6f))
            )
        },
        innerShadow = {
            val dentVal = touchState?.dent?.value ?: 0f
            InnerShadow(
                radius = (5f + dentVal * 5f).dp,
                offset = DpOffset((-gyro.tiltX * 2.5f).dp, (1.8f + dentVal * 2f).dp),
                color = Color.Black.copy(alpha = 0.12f + dentVal * 0.12f)
            )
        },
        layerBlock = {
            if (touchState != null) {
                val baseScale = touchState.scale.value
                val deform = touchState.squashDeform.value
                scaleX = baseScale * Motion.volumePreservingScaleX(deform)
                scaleY = baseScale * Motion.volumePreservingScaleY(deform)
                // Сжатие и рост строго к точке касания
                transformOrigin = Motion.originFromTouch(touchState.touchPos, size)
            }
            extraLayerBlock?.invoke(this)
        },
        onDrawSurface = {
            // Только еле заметный цветовой оттенок (если задан) + подвижный блик за пальцем. Никакой белой плёнки!
            if (tint.alpha > 0.001f) {
                drawRect(tint)
            }
            if (touchState != null) {
                val dentVal = touchState.dent.value
                if (dentVal > 0.01f) {
                    val center = touchState.touchPos
                    val radius = (size.minDimension * 0.85f).coerceAtLeast(24f)
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.22f * dentVal),
                                Color.White.copy(alpha = 0.05f * dentVal),
                                Color.Transparent
                            ),
                            center = center,
                            radius = radius
                        ),
                        blendMode = BlendMode.Plus
                    )
                }
            }
        }
    )
}

private fun extractCornerRadii(scope: BackdropEffectScope): FloatArray {
    val size = scope.size
    val maxR = (size.minDimension * 0.5f).coerceAtLeast(1f)
    return when (val s = scope.shape) {
        is RoundedRectangularShape -> {
            val c = s.corners(size, scope.layoutDirection, scope)
            floatArrayOf(
                c.topLeft.coerceAtMost(maxR),
                c.topRight.coerceAtMost(maxR),
                c.bottomRight.coerceAtMost(maxR),
                c.bottomLeft.coerceAtMost(maxR)
            )
        }
        is CornerBasedShape -> {
            val ltr = scope.layoutDirection == LayoutDirection.Ltr
            val tl = (if (ltr) s.topStart else s.topEnd).toPx(size, scope).coerceAtMost(maxR)
            val tr = (if (ltr) s.topEnd else s.topStart).toPx(size, scope).coerceAtMost(maxR)
            val br = (if (ltr) s.bottomEnd else s.bottomStart).toPx(size, scope).coerceAtMost(maxR)
            val bl = (if (ltr) s.bottomStart else s.bottomEnd).toPx(size, scope).coerceAtMost(maxR)
            floatArrayOf(tl, tr, br, bl)
        }
        else -> floatArrayOf(maxR, maxR, maxR, maxR)
    }
}

/** Удобная форма G2 непрерывного скругления из Kyant Shapes. */
fun glassRoundedShape(radius: Dp): Shape = RoundedRectangle(radius)
