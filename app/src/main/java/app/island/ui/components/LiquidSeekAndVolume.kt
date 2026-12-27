package app.island.ui.components

import android.graphics.RuntimeShader
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeMute
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import app.island.glass.LiquidGlassShaders
import app.island.glass.LocalGyroLight
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import app.island.motion.ScalarSpring
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Анимация №8: Перемотка (SeekBar) —
 * - Бегунок при касании раздувается в чистую стеклянную линзу (`Backdrop` + `rememberCombinedBackdrop`),
 * - Дорожка под линзой физически увеличивается (`scale` внутри `rememberBackdrop`),
 * - Капля вытягивается по скорости пальца с сохранением объёма (`scaleX * scaleY == 1`),
 * - Цифры времени (`01:24`) перекатываются поразрядно на пружинах `Snappy`.
 */
@Composable
fun LiquidSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    backdrop: Backdrop,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val timeScale = LocalMotionTimeScale.current
    val gyro = LocalGyroLight.current
    val view = LocalView.current
    val safeDuration = durationMs.coerceAtLeast(1L)

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf((positionMs.toFloat() / safeDuration).coerceIn(0f, 1f)) }

    val progressSpring = remember { Animatable(scrubFraction) }
    val pressInflate = remember { Animatable(0f) } // 0 = компактная капля, 1 = раздутая линза
    val velocityStretch = remember { Animatable(0f) } // >0 горизонтальное вытягивание по скорости

    LaunchedEffect(positionMs, durationMs, isScrubbing, timeScale) {
        if (!isScrubbing) {
            val target = (positionMs.toFloat() / safeDuration).coerceIn(0f, 1f)
            scrubFraction = target
            progressSpring.animateTo(target, Motion.snappyFloat(timeScale))
        }
    }

    val trackBackdrop = rememberLayerBackdrop()
    val combinedThumbBackdrop = rememberCombinedBackdrop(
        backdrop,
        rememberBackdrop(trackBackdrop) { drawTrack ->
            val p = pressInflate.value.coerceIn(0f, 1.3f)
            // Дорожка прямо под линзой увеличивается до 1.65x!
            val magX = lerp(1.05f, 1.48f, p.coerceIn(0f, 1f))
            val magY = lerp(1.15f, 1.85f, p.coerceIn(0f, 1f))
            scale(magX, magY) {
                drawTrack()
            }
        }
    )

    val displayedMs = ((if (isScrubbing) scrubFraction else progressSpring.value) * safeDuration).toLong()

    Column(modifier = modifier.fillMaxWidth()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            val trackWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)

            // Дорожка (регистрируется как источник trackBackdrop для увеличения внутри линзы!)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .layerBackdrop(trackBackdrop),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((6f + pressInflate.value * 3.5f).dp)
                        .clip(Capsule())
                        .background(Color.White.copy(alpha = 0.18f))
                )
                Box(
                    modifier = Modifier
                        .height((6f + pressInflate.value * 3.5f).dp)
                        .clip(Capsule())
                        .background(
                            Brush.horizontalGradient(
                                listOf(accentColor.copy(alpha = 0.85f), Color.White.copy(alpha = 0.95f))
                            )
                        )
                        .layout { measurable, cs ->
                            val frac = progressSpring.value.coerceIn(0f, 1f)
                            val w = (cs.maxWidth * frac).fastRoundToInt().coerceAtLeast(0)
                            val placeable = measurable.measure(cs.copy(minWidth = w, maxWidth = w))
                            layout(w, placeable.height) {
                                placeable.place(0, 0)
                            }
                        }
                )
            }

            // Полноширинная зона перехватываемого жеста перемотки
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(safeDuration, timeScale) {
                        val tracker = VelocityTracker()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            tracker.resetTracking()
                            isScrubbing = true
                            val initialFrac = (down.position.x / trackWidthPx).coerceIn(0f, 1f)
                            scrubFraction = initialFrac
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

                            scope.launch { progressSpring.animateTo(initialFrac, Motion.pressFloat(timeScale)) }
                            scope.launch { pressInflate.animateTo(1f, Motion.bouncyFloat(timeScale), initialVelocity = 3.2f) }

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                tracker.addPosition(change.uptimeMillis, change.position)
                                val frac = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                                scrubFraction = frac
                                val vx = tracker.calculateVelocity().x
                                val stretch = (abs(vx) * 0.00014f).coerceIn(0f, 0.28f)
                                scope.launch {
                                    progressSpring.snapTo(frac)
                                    velocityStretch.snapTo(stretch)
                                }
                                if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                    break
                                }
                            }

                            val releaseVx = tracker.calculateVelocity().x
                            isScrubbing = false
                            onSeek((scrubFraction * safeDuration).toLong())
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY_RELEASE)
                            scope.launch {
                                pressInflate.animateTo(0f, Motion.bouncyFloat(timeScale), initialVelocity = -2.2f)
                            }
                            scope.launch {
                                velocityStretch.animateTo(
                                    0f,
                                    Motion.bouncyFloat(timeScale),
                                    initialVelocity = -(releaseVx * 0.0004f).coerceIn(-3f, 3f)
                                )
                            }
                        }
                    }
            )

            // Бегунок-линза: раздувается, гнёт и увеличивает дорожку под собой, вытягивается по скорости
            val thumbW = 42.dp
            val thumbH = 26.dp
            val thumbWPx = with(LocalDensity.current) { thumbW.toPx() }
            Box(
                modifier = Modifier
                    .size(thumbW, thumbH)
                    .graphicsLayer {
                        val frac = progressSpring.value.coerceIn(0f, 1f)
                        translationX = (frac * trackWidthPx - thumbWPx * 0.5f)
                            .coerceIn(-thumbWPx * 0.2f, trackWidthPx - thumbWPx * 0.8f)
                    }
                    .drawBackdrop(
                        backdrop = combinedThumbBackdrop,
                        shape = { Capsule() },
                        effects = {
                            vibrancy()
                            val p = pressInflate.value.coerceIn(0f, 1.3f)
                            blur((1.1f * (1f - p * 0.7f)).coerceIn(0.2f, 2f).dp.toPx())
                            lens(
                                refractionHeight = (7f + 8f * p).dp.toPx(),
                                refractionAmount = (14f + 16f * p).dp.toPx(),
                                depthEffect = true,
                                chromaticAberration = true
                            )
                        },
                        highlight = {
                            Highlight(
                                width = 0.9.dp,
                                blurRadius = 0.4.dp,
                                alpha = 0.92f,
                                style = HighlightStyle.Default(
                                    color = Color.White.copy(alpha = 0.85f),
                                    blendMode = BlendMode.Plus,
                                    angle = gyro.lightAngleDeg,
                                    falloff = 1.1f
                                )
                            )
                        },
                        shadow = {
                            Shadow(
                                radius = (10f + pressInflate.value * 10f).dp,
                                offset = DpOffset((gyro.tiltX * 3f).dp, 4.dp),
                                color = Color.Black.copy(alpha = 0.28f)
                            )
                        },
                        innerShadow = {
                            InnerShadow(
                                radius = 4.dp,
                                color = Color.Black.copy(alpha = 0.14f)
                            )
                        },
                        layerBlock = {
                            val p = pressInflate.value
                            val baseScale = 0.72f + 0.54f * p // при драге раздувается в 1.26x линзу!
                            val vStretch = velocityStretch.value
                            scaleX = baseScale * Motion.volumePreservingScaleX(vStretch, maxDeform = 0.28f)
                            scaleY = baseScale * Motion.volumePreservingScaleY(vStretch, maxDeform = 0.28f)
                        }
                    )
            )
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RollingTimeDigits(
                timeMs = displayedMs,
                color = Color.White.copy(alpha = 0.92f)
            )
            RollingTimeDigits(
                timeMs = safeDuration,
                color = Color.White.copy(alpha = 0.58f)
            )
        }
    }
}

/**
 * Анимация №8 (цифры): Перекатывающиеся поразрядные цифры времени (MM:SS) на пружинах Snappy.
 */
@Composable
fun RollingTimeDigits(
    timeMs: Long,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
) {
    val totalSec = (timeMs / 1000L).coerceAtLeast(0L)
    val mins = (totalSec / 60L).toInt()
    val secs = (totalSec % 60L).toInt()
    val text = remember(mins, secs) { "%02d:%02d".format(mins, secs) }

    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        text.forEachIndexed { idx, ch ->
            if (ch == ':') {
                Text(text = ":", style = style, color = color)
            } else {
                RollingSingleDigit(
                    digit = ch.digitToInt(),
                    color = color,
                    style = style,
                    keyTag = idx
                )
            }
        }
    }
}

@Composable
private fun RollingSingleDigit(
    digit: Int,
    color: Color,
    style: TextStyle,
    keyTag: Int
) {
    val timeScale = LocalMotionTimeScale.current
    var prevDigit by remember(keyTag) { mutableIntStateOf(digit) }
    val roll = remember(keyTag) { Animatable(1f) }
    var dir by remember(keyTag) { mutableIntStateOf(1) }

    LaunchedEffect(digit, timeScale) {
        if (digit != prevDigit) {
            dir = if (digit > prevDigit || (prevDigit == 9 && digit == 0)) 1 else -1
            roll.snapTo(0f)
            roll.animateTo(1f, Motion.snappyFloat(timeScale), initialVelocity = 2.4f)
            prevDigit = digit
        }
    }

    Box(
        modifier = Modifier
            .width(8.dp)
            .height(16.dp),
        contentAlignment = Alignment.Center
    ) {
        if (roll.value < 0.99f && prevDigit != digit) {
            Text(
                text = prevDigit.toString(),
                style = style,
                color = color,
                modifier = Modifier.graphicsLayer {
                    val t = roll.value
                    translationY = -dir * t * 18f
                    alpha = (1f - t * 1.3f).coerceIn(0f, 1f)
                    scaleY = Motion.volumePreservingScaleY(t * 0.18f)
                    scaleX = Motion.volumePreservingScaleX(t * 0.18f)
                }
            )
        }
        Text(
            text = digit.toString(),
            style = style,
            color = color,
            modifier = Modifier.graphicsLayer {
                val t = roll.value
                val inv = 1f - t
                translationY = dir * inv * 18f
                alpha = (t * 1.35f).coerceIn(0f, 1f)
                scaleY = Motion.volumePreservingScaleY(inv * 0.18f)
                scaleX = Motion.volumePreservingScaleX(inv * 0.18f)
            }
        )
    }
}

/**
 * Анимация №9: Громкость — стеклянная капсула с AGSL-жидкостью внутри и живой волной на поверхности,
 * реагирующей на скорость пальца и гироскоп; при перетягивании на краях 0% и 100% вся капсула
 * упруго растягивается по rubber-band с сохранением объёма (`scaleX * scaleY == 1`).
 */
@Composable
fun LiquidVolumeCapsule(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    backdrop: Backdrop,
    accentColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier,
    capsuleHeight: Dp = 36.dp
) {
    val scope = rememberCoroutineScope()
    val timeScale = LocalMotionTimeScale.current
    val gyro = LocalGyroLight.current
    val view = LocalView.current

    var isDragging by remember { mutableStateOf(false) }
    val levelSpring = remember { Animatable(volume.coerceIn(0f, 1f)) }
    // Перетягивание на краях 0% (<0) или 100% (>0) для растяжения всей капсулы
    val edgeOverstretch = remember { Animatable(0f) }

    val waveAmpSpring = remember { ScalarSpring(0.012f, Motion.FLUID_STIFFNESS, 0.42f) }
    val waveTiltSpring = remember { ScalarSpring(0f, Motion.SNAPPY_STIFFNESS, 0.6f) }
    var wavePhase by remember { mutableFloatStateOf(0f) }

    val shader = remember { RuntimeShader(LiquidGlassShaders.LiquidVolumeCapsuleAgsl) }
    val fluidBrush = remember(shader) { ShaderBrush(shader) }

    LaunchedEffect(volume, isDragging, timeScale) {
        if (!isDragging) {
            levelSpring.animateTo(volume.coerceIn(0f, 1f), Motion.fluidFloat(timeScale))
        }
    }

    LaunchedEffect(timeScale) {
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (lastNs == 0L) lastNs = now
                val dt = ((now - lastNs) / 1e9f).coerceIn(0.001f, 0.05f)
                lastNs = now
                wavePhase += dt * (4.2f + waveAmpSpring.value * 45f) * timeScale.coerceIn(0.15f, 2f)
                waveAmpSpring.target = if (isDragging) 0.022f else 0.008f
                waveTiltSpring.target = gyro.tiltX * 0.05f
                waveAmpSpring.step(dt, timeScale)
                waveTiltSpring.step(dt, timeScale)
            }
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (levelSpring.value < 0.03f) Icons.AutoMirrored.Rounded.VolumeMute
            else Icons.AutoMirrored.Rounded.VolumeDown,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.72f),
            modifier = Modifier.size(18.dp)
        )

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(capsuleHeight)
        ) {
            val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(timeScale) {
                        val tracker = VelocityTracker()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            tracker.resetTracking()
                            isDragging = true
                            val startFrac = (down.position.x / widthPx).coerceIn(0f, 1f)
                            onVolumeChange(startFrac)
                            scope.launch { levelSpring.animateTo(startFrac, Motion.pressFloat(timeScale)) }
                            waveAmpSpring.impulse(0.25f)
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

                            var hitBoundary = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                tracker.addPosition(change.uptimeMillis, change.position)
                                val raw = change.position.x / widthPx
                                val clamped = raw.coerceIn(0f, 1f)
                                val vx = tracker.calculateVelocity().x

                                // Растяжение капсулы на границах 0% и 100% через rubberBand!
                                val over = when {
                                    raw < 0f -> -Motion.rubberBand(-raw * widthPx, 110f) / 110f
                                    raw > 1f -> Motion.rubberBand((raw - 1f) * widthPx, 110f) / 110f
                                    else -> 0f
                                }
                                if ((raw <= 0f || raw >= 1f) && !hitBoundary) {
                                    hitBoundary = true
                                    view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
                                } else if (raw in 0.04f..0.96f) {
                                    hitBoundary = false
                                }

                                onVolumeChange(clamped)
                                waveAmpSpring.impulse((abs(vx) * 0.00008f).coerceAtMost(0.18f))
                                waveTiltSpring.impulse((vx * 0.00018f).coerceIn(-0.45f, 0.45f))

                                scope.launch {
                                    levelSpring.snapTo(clamped)
                                    edgeOverstretch.snapTo(over)
                                }
                                if (change.changedToUpIgnoreConsumed() || !change.pressed) break
                            }

                            isDragging = false
                            scope.launch {
                                edgeOverstretch.animateTo(0f, Motion.bouncyFloat(timeScale))
                            }
                        }
                    }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { Capsule() },
                        effects = {
                            vibrancy()
                            blur(1.2.dp.toPx())
                            lens(
                                refractionHeight = 11.dp.toPx(),
                                refractionAmount = 22.dp.toPx(),
                                depthEffect = true,
                                chromaticAberration = true
                            )
                        },
                        highlight = {
                            Highlight(
                                width = 0.85.dp,
                                blurRadius = 0.45.dp,
                                alpha = 0.88f,
                                style = HighlightStyle.Default(
                                    color = Color.White.copy(alpha = 0.78f),
                                    blendMode = BlendMode.Plus,
                                    angle = gyro.lightAngleDeg,
                                    falloff = 1.15f
                                )
                            )
                        },
                        shadow = {
                            Shadow(
                                radius = 14.dp,
                                offset = DpOffset((gyro.tiltX * 3f).dp, 4.dp),
                                color = Color.Black.copy(alpha = 0.24f)
                            )
                        },
                        layerBlock = {
                            val over = edgeOverstretch.value
                            val absOver = abs(over)
                            // Капсула растягивается у края с сохранением объёма и точкой опоры на противоположном краю
                            scaleX = Motion.volumePreservingScaleX(absOver * 0.14f, maxDeform = 0.16f)
                            scaleY = Motion.volumePreservingScaleY(absOver * 0.14f, maxDeform = 0.16f)
                            translationX = over * 14f
                            transformOrigin = when {
                                over > 0.005f -> TransformOrigin(0f, 0.5f)
                                over < -0.005f -> TransformOrigin(1f, 0.5f)
                                else -> TransformOrigin.Center
                            }
                        }
                    )
                    .clip(Capsule())
            ) {
                // Слой AGSL-жидкости с волной внутри стеклянной капсулы
                Canvas(modifier = Modifier.fillMaxSize()) {
                    shader.setFloatUniform("size", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                    shader.setFloatUniform("level", levelSpring.value.coerceIn(0f, 1f))
                    shader.setFloatUniform("wavePhase", wavePhase)
                    shader.setFloatUniform("waveAmp", waveAmpSpring.value.coerceIn(0.004f, 0.07f))
                    shader.setFloatUniform("tiltSlope", waveTiltSpring.value.coerceIn(-0.18f, 0.18f))
                    shader.setFloatUniform("fillColorA", accentColor.red, accentColor.green, accentColor.blue, 1f)
                    shader.setFloatUniform("fillColorB", secondaryColor.red, secondaryColor.green, secondaryColor.blue, 1f)
                    shader.setFloatUniform("isVertical", 0f)
                    drawRect(brush = fluidBrush)
                }

                // Процент громкости справа
                Text(
                    text = "${(levelSpring.value * 100).toInt()}%",
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 12.dp)
                )
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(18.dp)
        )
    }
}
