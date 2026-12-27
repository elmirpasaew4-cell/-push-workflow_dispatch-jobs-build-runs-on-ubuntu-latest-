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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.island.glass.LiquidGlassShaders
import app.island.glass.LocalGyroLight
import app.island.glass.glassRoundedShape
import app.island.glass.liquidGlass
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import app.island.motion.ScalarSpring
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Анимация №19: Загрузка — 4 стеклянные капли вращаются по орбитам,
 * периодически сближаются (дыхание радиуса на пружине), сливаются в общую линзу
 * через AGSL smooth min (smin) и снова делятся с тонкой перемычкой.
 */
@Composable
fun LiquidOrbitLoader(
    accentColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 112.dp
) {
    val timeScale = LocalMotionTimeScale.current
    val gyro = LocalGyroLight.current

    val shader = remember { RuntimeShader(LiquidGlassShaders.SmoothMinMetaballStandaloneAgsl) }
    val brush = remember(shader) { ShaderBrush(shader) }
    val orbitRadiusSpring = remember { ScalarSpring(1f, Motion.FLUID_STIFFNESS, 0.58f) }
    var elapsed by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(timeScale) {
        var lastNs = 0L
        var cycleTimer = 0f
        var mergedPhase = false
        while (isActive) {
            withFrameNanos { now ->
                if (lastNs == 0L) lastNs = now
                val dt = ((now - lastNs) / 1e9f).coerceIn(0.001f, 0.05f)
                lastNs = now
                val scaledDt = dt * timeScale.coerceIn(0.15f, 2f)
                elapsed += scaledDt
                cycleTimer += scaledDt
                if (cycleTimer > 0.92f) {
                    cycleTimer = 0f
                    mergedPhase = !mergedPhase
                    orbitRadiusSpring.target = if (mergedPhase) 0.14f else 1.0f
                    orbitRadiusSpring.impulse(if (mergedPhase) -2.4f else 3.2f)
                }
                orbitRadiusSpring.step(dt, timeScale)
            }
        }
    }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width.coerceAtLeast(1f)
        val h = this.size.height.coerceAtLeast(1f)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val baseOrbit = this.size.minDimension * 0.28f * orbitRadiusSpring.value.coerceAtLeast(0f)
        val dropR = this.size.minDimension * (0.145f + (1f - orbitRadiusSpring.value.coerceIn(0f, 1f)) * 0.045f)

        shader.setFloatUniform("size", w, h)
        for (k in 0 until 4) {
            val angle = elapsed * 2.15f + k * (PI.toFloat() * 0.5f)
            val wobble = 1f + 0.14f * sin(elapsed * 3.4f + k * 1.7f)
            val px = cx + cos(angle) * baseOrbit * wobble
            val py = cy + sin(angle) * baseOrbit / wobble
            shader.setFloatUniform("d$k", px, py, dropR, 1f + abs(sin(angle)) * 0.12f)
        }
        // Центральное ядро усиливает сливание
        val centerR = this.size.minDimension * (0.09f + (1f - orbitRadiusSpring.value.coerceIn(0f, 1f)) * 0.11f)
        shader.setFloatUniform("d4", cx, cy, centerR, 1f)
        shader.setFloatUniform("d5", 0f, 0f, 0f, 1f)
        shader.setFloatUniform("d6", 0f, 0f, 0f, 1f)
        shader.setFloatUniform("d7", 0f, 0f, 0f, 1f)
        shader.setFloatUniform("smoothK", this.size.minDimension * 0.24f)
        shader.setFloatUniform("gyroTilt", gyro.tiltX, gyro.tiltY)
        shader.setFloatUniform("tintColor", accentColor.red, accentColor.green, accentColor.blue, 1f)
        shader.setFloatUniform("accentColor", secondaryColor.red, secondaryColor.green, secondaryColor.blue, 1f)
        shader.setFloatUniform("time", elapsed)
        drawRect(brush = brush)
    }
}

/**
 * Анимация №20: Ошибки и пустые экраны —
 * - Карточка совершает упругое горизонтальное покачивание (Bouncy 300/0.55 с импульсом скорости),
 * - Сверху из стеклянного ободка надувается капля, вытягивается через тонкую AGSL `smin`-перемычку,
 *   отрывается и стекает вниз с упругим всплеском внизу.
 */
@Composable
fun LiquidEmptyErrorCard(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    wobbleTriggerKey: Int,
    backdrop: Backdrop,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val timeScale = LocalMotionTimeScale.current
    val gyro = LocalGyroLight.current

    val wobbleX = remember { Animatable(0f) }
    val dropShader = remember { RuntimeShader(LiquidGlassShaders.SmoothMinMetaballStandaloneAgsl) }
    val dropBrush = remember(dropShader) { ShaderBrush(dropShader) }

    // Физика стекающей капли на пружине + гравитационном ускорении
    val dropY = remember { Animatable(0f) }
    val dropSwell = remember { Animatable(0f) }
    val splashSquash = remember { Animatable(0f) }
    var elapsed by remember { mutableFloatStateOf(0f) }

    // Упругое покачивание карточки при ошибке / триггере
    LaunchedEffect(wobbleTriggerKey, timeScale) {
        wobbleX.snapTo(0f)
        wobbleX.animateTo(0f, Motion.bouncyFloat(timeScale), initialVelocity = 640f)
    }

    // Непрерывный цикл надувания, отрыва через smin и стекания капли
    LaunchedEffect(wobbleTriggerKey, timeScale) {
        while (isActive) {
            dropY.snapTo(0f)
            dropSwell.snapTo(0f)
            splashSquash.snapTo(0f)
            // 1. Надувание капли у верхнего ободка
            dropSwell.animateTo(1f, Motion.heavyFloat(timeScale))
            // 2. Падение и отрыв через smin-перемычку
            dropY.animateTo(1f, Motion.fluidFloat(timeScale), initialVelocity = 0.8f)
            // 3. Упругий всплеск внизу
            splashSquash.animateTo(1f, Motion.bouncyFloat(timeScale), initialVelocity = 3.8f)
            delay(Motion.staggerDelayMs(12, timeScale))
        }
    }

    LaunchedEffect(timeScale) {
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (lastNs == 0L) lastNs = now
                elapsed += ((now - lastNs) / 1e9f).coerceIn(0f, 0.05f) * timeScale
                lastNs = now
            }
        }
    }

    val cardShape = remember { glassRoundedShape(28.dp) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val wx = wobbleX.value
                translationX = wx
                rotationZ = (wx * 0.08f).coerceIn(-6f, 6f)
            }
            .liquidGlass(
                backdrop = backdrop,
                shape = { cardShape },
                refractionHeight = 14.dp,
                refractionAmount = 26.dp,
                blurRadius = 1.4.dp,
                shadowRadius = 22.dp
            )
            .padding(20.dp)
    ) {
        // AGSL стекающая капля на переднем плане справа сверху
        Canvas(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .width(64.dp)
                .height(140.dp)
        ) {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val cx = w * 0.55f
            val sw = dropSwell.value.coerceIn(0f, 1.2f)
            val yFrac = dropY.value.coerceIn(0f, 1.1f)
            val sp = splashSquash.value.coerceIn(0f, 1.2f)

            val topAnchorR = 16f * (0.4f + 0.6f * sw * (1f - yFrac * 0.45f))
            val fallY = 12f + yFrac * (h - 32f)
            val dropR = (13f * sw * (1f - sp * 0.45f)).coerceAtLeast(1f)
            val stretch = 1f + (if (yFrac in 0.05f..0.85f) 0.52f else 0f) - sp * 0.35f

            dropShader.setFloatUniform("size", w, h)
            dropShader.setFloatUniform("d0", cx, 6f, topAnchorR, 0.7f)
            dropShader.setFloatUniform("d1", cx, fallY, dropR, stretch.coerceAtLeast(0.45f))
            // Мелкие брызги при приземлении внизу
            val spR = (8f * sp * (1f - sp * 0.5f)).coerceAtLeast(0f)
            dropShader.setFloatUniform("d2", cx - sp * 18f, h - 14f - sp * 8f, spR, 0.9f)
            dropShader.setFloatUniform("d3", cx + sp * 16f, h - 14f - sp * 6f, spR * 0.85f, 0.9f)
            dropShader.setFloatUniform("d4", 0f, 0f, 0f, 1f)
            dropShader.setFloatUniform("d5", 0f, 0f, 0f, 1f)
            dropShader.setFloatUniform("d6", 0f, 0f, 0f, 1f)
            dropShader.setFloatUniform("d7", 0f, 0f, 0f, 1f)
            dropShader.setFloatUniform("smoothK", 26f * (1f - yFrac * 0.65f) + 6f)
            dropShader.setFloatUniform("gyroTilt", gyro.tiltX, gyro.tiltY)
            dropShader.setFloatUniform("tintColor", accentColor.red, accentColor.green, accentColor.blue, 1f)
            dropShader.setFloatUniform("accentColor", 1f, 0.55f, 0.72f, 1f)
            dropShader.setFloatUniform("time", elapsed)
            drawRect(brush = dropBrush)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 36.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(6.dp))
            LiquidGlassButton(
                backdrop = backdrop,
                onClick = onAction,
                tint = accentColor.copy(alpha = 0.16f),
                modifier = Modifier.height(42.dp)
            ) {
                Text(
                    text = actionLabel,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        }
    }
}

/**
 * Бонус (№23, элемент вне списка из 21 пункта того же уровня):
 * Жидкий 5-полосный эквалайзер с реальным `android.media.audiofx.Equalizer`:
 * - Каждый столбец — стеклянная капсула с AGSL-жидкостью и волной,
 * - Перетягивание одного ползунка создаёт волновое overlapping-action влияние на соседние полосы,
 * - На краях ±12 дБ капсулы растягиваются по rubber-band,
 * - Пресеты перетекают по полосам волной со stagger 30 мс.
 */
@Composable
fun LiquidEqualizerPanel(
    bands: List<Float>,
    activePreset: Int,
    onBandChange: (bandIndex: Int, value: Float) -> Unit,
    onSelectPreset: (Int) -> Unit,
    backdrop: Backdrop,
    accentColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    val labels = remember { listOf("60Hz", "230Hz", "910Hz", "3.6k", "14k") }
    val presets = remember { listOf("Liquid", "Sub Bass", "Crystal", "Prism", "Flat") }
    val timeScale = LocalMotionTimeScale.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    val bandSprings = remember { List(5) { idx -> Animatable(bands.getOrElse(idx) { 0.5f }) } }
    val stretchSprings = remember { List(5) { Animatable(0f) } }

    LaunchedEffect(bands.toList(), timeScale) {
        bands.forEachIndexed { i, target ->
            if (i < bandSprings.size) {
                launch {
                    delay(Motion.staggerDelayMs(i, timeScale))
                    bandSprings[i].animateTo(target, Motion.bouncyFloat(timeScale))
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEachIndexed { idx, name ->
                val selected = idx == activePreset
                LiquidGlassButton(
                    backdrop = backdrop,
                    onClick = { onSelectPreset(idx) },
                    tint = if (selected) accentColor.copy(alpha = 0.24f) else Color.Transparent,
                    refractionHeight = 8.dp,
                    refractionAmount = 14.dp,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                ) {
                    Text(
                        text = name,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.68f),
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Bottom
        ) {
            for (i in 0 until 5) {
                val shader = remember(i) { RuntimeShader(LiquidGlassShaders.LiquidVolumeCapsuleAgsl) }
                val brush = remember(shader) { ShaderBrush(shader) }
                var phase by remember(i) { mutableFloatStateOf(i * 0.9f) }

                LaunchedEffect(i, timeScale) {
                    var lastNs = 0L
                    while (isActive) {
                        withFrameNanos { now ->
                            if (lastNs == 0L) lastNs = now
                            phase += ((now - lastNs) / 1e9f).coerceIn(0.001f, 0.05f) * 4.5f * timeScale
                            lastNs = now
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val db = ((bandSprings[i].value - 0.5f) * 24f).toInt()
                    Text(
                        text = if (db > 0) "+${db}" else "$db",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )

                    BoxWithConstraints(
                        modifier = Modifier
                            .width(38.dp)
                            .height(132.dp)
                    ) {
                        val hPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val st = stretchSprings[i].value
                                    scaleY = Motion.volumePreservingScaleY(-abs(st) * 0.14f)
                                    scaleX = Motion.volumePreservingScaleX(-abs(st) * 0.14f)
                                    translationY = -st * 10f
                                    transformOrigin = if (st > 0f) TransformOrigin(0.5f, 1f) else TransformOrigin(0.5f, 0f)
                                }
                                .liquidGlass(
                                    backdrop = backdrop,
                                    shape = { Capsule() },
                                    refractionHeight = 9.dp,
                                    refractionAmount = 16.dp,
                                    blurRadius = 1.0.dp
                                )
                                .clip(Capsule())
                                .pointerInput(i, timeScale) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            change.consume()
                                            val raw = 1f - (change.position.y / hPx)
                                            val clamped = raw.coerceIn(0f, 1f)
                                            val over = when {
                                                raw > 1f -> Motion.rubberBand((raw - 1f) * hPx, 90f) / 90f
                                                raw < 0f -> -Motion.rubberBand(-raw * hPx, 90f) / 90f
                                                else -> 0f
                                            }
                                            onBandChange(i, clamped)
                                            scope.launch {
                                                bandSprings[i].snapTo(clamped)
                                                stretchSprings[i].snapTo(over)
                                                // Волновое overlapping-action влияние на соседей
                                                if (i > 0) {
                                                    val nTarget = (bandSprings[i - 1].value * 0.92f + clamped * 0.08f)
                                                    bandSprings[i - 1].animateTo(nTarget, Motion.fluidFloat(timeScale))
                                                }
                                                if (i < 4) {
                                                    val nTarget = (bandSprings[i + 1].value * 0.92f + clamped * 0.08f)
                                                    bandSprings[i + 1].animateTo(nTarget, Motion.fluidFloat(timeScale))
                                                }
                                            }
                                            if (change.changedToUpIgnoreConsumed() || !change.pressed) break
                                        }
                                        scope.launch {
                                            stretchSprings[i].animateTo(0f, Motion.bouncyFloat(timeScale))
                                        }
                                    }
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                shader.setFloatUniform("size", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                                shader.setFloatUniform("level", bandSprings[i].value.coerceIn(0.05f, 1f))
                                shader.setFloatUniform("wavePhase", phase)
                                shader.setFloatUniform("waveAmp", 0.025f)
                                shader.setFloatUniform("tiltSlope", 0.04f)
                                shader.setFloatUniform("fillColorA", accentColor.red, accentColor.green, accentColor.blue, 1f)
                                shader.setFloatUniform("fillColorB", secondaryColor.red, secondaryColor.green, secondaryColor.blue, 1f)
                                shader.setFloatUniform("isVertical", 1f)
                                drawRect(brush = brush)
                            }
                        }
                    }

                    Text(
                        text = labels[i],
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}
