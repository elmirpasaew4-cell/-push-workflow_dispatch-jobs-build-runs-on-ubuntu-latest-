package app.island.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.island.glass.LocalGyroLight
import app.island.glass.glassRoundedShape
import app.island.glass.liquidGlass
import app.island.media.Track
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/**
 * Анимации №6 и №7:
 * - №6 Смена трека: обложка следует за пальцем по дуге, наклоняется в 3D (rotationY / rotationX),
 *   улетает с реальной скоростью пальца (VelocityTracker -> initialVelocity), а новая обложка
 *   выплывает из глубины с упругим пружинным возвратом.
 * - №7 Дыхание и глубина: на паузе обложка мягко отъезжает вглубь (scale 0.84, лёгкий наклон назад),
 *   а при воспроизведении мягко «дышит» пружинным ритмом + микро-импульсом от баса.
 */
@Composable
fun InteractiveArtworkDeck(
    track: Track?,
    isPlaying: Boolean,
    bassEnergyProvider: () -> Float,
    backdrop: Backdrop,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 30.dp
) {
    val scope = rememberCoroutineScope()
    val timeScale = LocalMotionTimeScale.current
    val gyro = LocalGyroLight.current

    // Перехватываемые пружины жеста и глубины
    val dragX = remember { Animatable(0f) }
    val dragY = remember { Animatable(0f) }
    val depthEnter = remember { Animatable(1f) }      // 0 = из глубины, 1 = на переднем плане
    val pauseDepth = remember { Animatable(if (isPlaying) 1f else 0f) } // 0 = пауза (в глубине), 1 = играет
    var breathePhase by remember { mutableFloatStateOf(0f) }

    // Предыдущая обложка для плавного улёта при смене трека
    var departingTrack by remember { mutableStateOf<Track?>(null) }
    val departingX = remember { Animatable(0f) }
    val departingAlpha = remember { Animatable(0f) }
    var lastTrackId by remember { mutableStateOf(track?.id) }
    var lastSwipeVelocity by remember { mutableFloatStateOf(0f) }

    // №7: Отъезд вглубь на паузе (Heavy 160/0.9)
    LaunchedEffect(isPlaying, timeScale) {
        pauseDepth.animateTo(if (isPlaying) 1f else 0f, Motion.heavyFloat(timeScale))
    }

    // №7: Мягкое дыхание при воспроизведении (120 FPS, только через FloatState в graphicsLayer)
    LaunchedEffect(isPlaying, timeScale) {
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (lastNs == 0L) lastNs = now
                val dt = ((now - lastNs) / 1e9f).coerceIn(0f, 0.05f)
                lastNs = now
                if (isPlaying) {
                    breathePhase += dt * 2.15f * timeScale.coerceIn(0.15f, 2f)
                }
            }
        }
    }

    // №6: Реакция на смену трека — новая обложка выплывает из глубины
    LaunchedEffect(track?.id, timeScale) {
        if (track != null && lastTrackId != null && track.id != lastTrackId) {
            depthEnter.snapTo(0.18f)
            launch { depthEnter.animateTo(1f, Motion.fluidFloat(timeScale), initialVelocity = 1.6f) }
        }
        lastTrackId = track?.id
    }

    val shape = remember(cornerRadius) { glassRoundedShape(cornerRadius) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .pointerInput(track?.id, timeScale) {
                val tracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        tracker.resetTracking()
                        scope.launch {
                            dragX.stop()
                            dragY.stop()
                        }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        scope.launch {
                            val nextX = dragX.value + dragAmount
                            dragX.snapTo(nextX)
                            // Дугообразный подъём при ведении пальцем
                            val arcY = -abs(nextX) * 0.14f
                            dragY.snapTo(arcY)
                        }
                    },
                    onDragCancel = {
                        scope.launch { dragX.animateTo(0f, Motion.bouncyFloat(timeScale)) }
                        scope.launch { dragY.animateTo(0f, Motion.bouncyFloat(timeScale)) }
                    },
                    onDragEnd = {
                        val vx = tracker.calculateVelocity().x
                        val threshold = size.width * 0.24f
                        val shouldSwitch = abs(dragX.value) > threshold || abs(vx) > 950f
                        if (shouldSwitch && track != null) {
                            val dir = if (dragX.value + vx * 0.08f < 0f) -1f else 1f
                            departingTrack = track
                            lastSwipeVelocity = vx
                            val startX = dragX.value
                            scope.launch {
                                departingX.snapTo(startX)
                                departingAlpha.snapTo(1f)
                                launch {
                                    // Улёт старой обложки с реальной скоростью пальца!
                                    departingX.animateTo(
                                        targetValue = dir * size.width * 1.45f,
                                        animationSpec = Motion.fluidFloat(timeScale),
                                        initialVelocity = vx
                                    )
                                    departingTrack = null
                                }
                                launch {
                                    departingAlpha.animateTo(0f, Motion.snappyFloat(timeScale))
                                }
                            }
                            scope.launch {
                                dragX.snapTo(0f)
                                dragY.snapTo(0f)
                            }
                            if (dir < 0f) onSwipeNext() else onSwipePrevious()
                        } else {
                            // Не дотянули — упругий возврат с передачей скорости пальца
                            scope.launch {
                                dragX.animateTo(0f, Motion.bouncyFloat(timeScale), initialVelocity = vx)
                            }
                            scope.launch {
                                dragY.animateTo(0f, Motion.bouncyFloat(timeScale))
                            }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // Улетающая старая обложка (сохраняет скорость пальца + 3D наклон)
        departingTrack?.let { old ->
            ArtworkCardVisual(
                track = old,
                backdrop = backdrop,
                cornerRadius = cornerRadius,
                modifier = Modifier
                    .fillMaxSize(0.88f)
                    .graphicsLayer {
                        val x = departingX.value
                        translationX = x
                        translationY = -abs(x) * 0.12f
                        rotationY = (x / 22f).coerceIn(-34f, 34f)
                        rotationZ = (x / 55f).coerceIn(-12f, 12f)
                        cameraDistance = 16f * density
                        alpha = departingAlpha.value.coerceIn(0f, 1f)
                    }
            )
        }

        // Активная обложка (3D наклон за пальцем + гироскопом, выплывание из глубины, дыхание и глубина паузы)
        if (track != null) {
            ArtworkCardVisual(
                track = track,
                backdrop = backdrop,
                cornerRadius = cornerRadius,
                modifier = Modifier
                    .fillMaxSize(0.90f)
                    .graphicsLayer {
                        val dx = dragX.value
                        val dy = dragY.value
                        val enter = depthEnter.value
                        val playDepth = pauseDepth.value

                        // Базовый масштаб: глубина при появлении * глубина паузы (0.85..1.0) * дыхание + бас
                        val breathe = if (playDepth > 0.05f) {
                            sin(breathePhase) * 0.022f * playDepth + bassEnergyProvider() * 0.028f * playDepth
                        } else 0f
                        val enterScale = 0.72f + 0.28f * enter
                        val pauseScale = 0.85f + 0.15f * playDepth
                        val finalScale = (enterScale * pauseScale + breathe).coerceAtLeast(0.4f)

                        scaleX = finalScale
                        scaleY = finalScale
                        translationX = dx
                        translationY = dy + (1f - enter) * 48f + (1f - playDepth) * 14f

                        // 3D-наклон при драге + деликатный живой гироскоп + наклон паузы
                        rotationY = (dx / 20f).coerceIn(-30f, 30f) + gyro.tiltX * 6.5f
                        rotationX = (-dy / 28f).coerceIn(-12f, 12f) - gyro.tiltY * 5.5f + (1f - playDepth) * 5f
                        rotationZ = (dx / 65f).coerceIn(-10f, 10f)
                        cameraDistance = 16f * density
                        alpha = (enter * 1.15f).coerceIn(0f, 1f)
                        this.shape = shape
                    }
            )
        }
    }
}

@Composable
fun ArtworkCardVisual(
    track: Track,
    backdrop: Backdrop,
    cornerRadius: Dp = 28.dp,
    modifier: Modifier = Modifier
) {
    val shape = remember(cornerRadius) { glassRoundedShape(cornerRadius) }
    Box(
        modifier = modifier
            .liquidGlass(
                backdrop = backdrop,
                shape = { shape },
                refractionHeight = 14.dp,
                refractionAmount = 22.dp,
                blurRadius = 0.8.dp,
                shadowRadius = 26.dp,
                shadowAlpha = 0.36f
            )
            .clip(shape)
    ) {
        val bmp = track.artwork
        if (bmp != null) {
            val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = track.palette.ifEmpty { Track.DefaultPalette }
                        )
                    )
            )
        }
    }
}

/**
 * Анимация №6 (текст): Смена названия трека и артиста ПО БУКВАМ со stagger 30 мс и движением по дугам.
 * Каждая буква пружинит по дуге в направлении смены трека (Snappy 500/0.75).
 */
@Composable
fun LetterSpringText(
    text: String,
    direction: Int,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxChars: Int = 26
) {
    val timeScale = LocalMotionTimeScale.current
    val trimmed = remember(text) {
        if (text.length > maxChars) text.take(maxChars - 1) + "…" else text
    }

    Row(
        modifier = modifier.wrapContentWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        key(trimmed) {
            trimmed.forEachIndexed { index, ch ->
                val p = remember { Animatable(0f) }
                LaunchedEffect(trimmed, index, timeScale) {
                    delay(Motion.staggerDelayMs(index.coerceAtMost(14), timeScale) / 2)
                    p.animateTo(1f, Motion.snappyFloat(timeScale), initialVelocity = 1.8f)
                }
                val dirSign = if (direction >= 0) 1f else -1f
                Text(
                    text = ch.toString(),
                    style = style,
                    color = color,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer {
                        val v = p.value
                        val inv = 1f - v
                        val arc = Motion.arcPoint(
                            start = Offset(dirSign * 22f, 18f),
                            end = Offset.Zero,
                            arcLift = -dirSign * 14f,
                            t = v
                        )
                        translationX = arc.x
                        translationY = arc.y
                        val s = (0.65f + 0.35f * v).coerceAtLeast(0.01f)
                        scaleX = s * Motion.volumePreservingScaleX(inv * 0.14f)
                        scaleY = s * Motion.volumePreservingScaleY(inv * 0.14f)
                        alpha = (v * 1.3f).coerceIn(0f, 1f)
                    }
                )
            }
        }
    }
}
