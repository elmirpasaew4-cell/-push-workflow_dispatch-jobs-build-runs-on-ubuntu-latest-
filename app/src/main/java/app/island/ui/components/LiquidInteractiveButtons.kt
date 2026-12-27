package app.island.ui.components

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import app.island.glass.LiquidGlassShaders
import app.island.glass.LiquidTouchState
import app.island.glass.LocalGyroLight
import app.island.glass.liquidGlass
import app.island.glass.liquidTouchInteraction
import app.island.glass.rememberLiquidTouchState
import app.island.media.RepeatModeState
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import app.island.motion.springLaunch
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Базовая стеклянная кнопка с анимациями №2 (касание 0.92 + вмятина + волна + блик)
 * и №3 (отпускание с упругими колебаниями и тактильной вибрацией).
 */
@Composable
fun LiquidGlassButton(
    backdrop: Backdrop,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    touchState: LiquidTouchState = rememberLiquidTouchState(),
    onLongPress: (() -> Unit)? = null,
    onLongPressChange: ((Boolean) -> Unit)? = null,
    refractionHeight: Dp = 12.dp,
    refractionAmount: Dp = 24.dp,
    tint: Color = Color.Transparent,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .liquidTouchInteraction(
                touchState = touchState,
                onClick = onClick,
                onLongPress = onLongPress,
                onLongPressChange = onLongPressChange
            )
            .liquidGlass(
                backdrop = backdrop,
                shape = { Capsule() },
                touchState = touchState,
                refractionHeight = refractionHeight,
                refractionAmount = refractionAmount,
                tint = tint
            ),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Анимация №4: Группа капель с физикой долгого нажатия —
 * при долгом нажатии выбранная капля набухает (1.13x + усиление линзы),
 * а все соседние капли физически отодвигаются в стороны на пружинах `Snappy`.
 */
@Composable
fun LiquidLongPressDropletRow(
    itemCount: Int,
    backdrop: Backdrop,
    externalPressedIndex: Int = -1,
    modifier: Modifier = Modifier,
    spacing: Dp = 14.dp,
    itemContent: @Composable (index: Int, isSwollen: Boolean, onLongPressChange: (Boolean) -> Unit) -> Unit
) {
    val timeScale = LocalMotionTimeScale.current
    var internalSwollen by remember { mutableIntStateOf(-1) }
    val activeSwollen = if (externalPressedIndex >= 0) externalPressedIndex else internalSwollen

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until itemCount) {
            val offsetSpring = remember(i) { Animatable(0f) }
            val neighborScale = remember(i) { Animatable(1f) }
            LaunchedEffect(activeSwollen, timeScale) {
                val targetShift = when {
                    activeSwollen < 0 -> 0f
                    i < activeSwollen -> -24f / (activeSwollen - i).coerceAtLeast(1)
                    i > activeSwollen -> 24f / (i - activeSwollen).coerceAtLeast(1)
                    else -> 0f
                }
                val targetScale = if (activeSwollen >= 0 && i != activeSwollen) 0.94f else 1f
                launch { offsetSpring.animateTo(targetShift, Motion.snappyFloat(timeScale)) }
                launch { neighborScale.animateTo(targetScale, Motion.fluidFloat(timeScale)) }
            }
            Box(
                modifier = Modifier.graphicsLayer {
                    translationX = offsetSpring.value
                    scaleX = neighborScale.value
                    scaleY = neighborScale.value
                }
            ) {
                itemContent(i, activeSwollen == i) { swollen ->
                    internalSwollen = if (swollen) i else if (internalSwollen == i) -1 else internalSwollen
                }
            }
        }
    }
}

/**
 * Анимация №5: Play / Pause — настоящий морфинг контура через `androidx.graphics.shapes.Morph`
 * + объёмно-сохраняющее сжатие (anticipation) и расправление самой стеклянной кнопки.
 * Без аллокаций Path/Matrix/Paint в кадре.
 */
@Composable
fun MorphingPlayPauseButton(
    isPlaying: Boolean,
    onToggle: () -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    size: Dp = 74.dp,
    accentColor: Color = Color(0xFF38BDF8),
    touchState: LiquidTouchState = rememberLiquidTouchState()
) {
    val scope = rememberCoroutineScope()
    val timeScale = LocalMotionTimeScale.current
    val morphProgress = remember { Animatable(if (isPlaying) 1f else 0f) }
    val buttonSqueeze = remember { Animatable(0f) } // volume-preserving squash & stretch
    val iconRotation = remember { Animatable(if (isPlaying) 90f else 0f) }

    // Полигоны для graphics-shapes: верхняя и нижняя/левая и правая половинки треугольника Play -> две полоски Pause
    val leftMorph = remember {
        val playHalf = RoundedPolygon(
            vertices = floatArrayOf(
                -0.42f, -0.58f,
                0.08f, -0.29f,
                0.08f, 0.29f,
                -0.42f, 0.58f
            ),
            rounding = CornerRounding(0.11f, 0.4f)
        )
        val pauseLeft = RoundedPolygon(
            vertices = floatArrayOf(
                -0.48f, -0.52f,
                -0.14f, -0.52f,
                -0.14f, 0.52f,
                -0.48f, 0.52f
            ),
            rounding = CornerRounding(0.14f, 0.6f)
        )
        Morph(playHalf, pauseLeft)
    }

    val rightMorph = remember {
        val playTip = RoundedPolygon(
            vertices = floatArrayOf(
                0.03f, -0.31f,
                0.56f, 0.00f,
                0.56f, 0.001f,
                0.03f, 0.31f
            ),
            rounding = CornerRounding(0.10f, 0.4f)
        )
        val pauseRight = RoundedPolygon(
            vertices = floatArrayOf(
                0.14f, -0.52f,
                0.48f, -0.52f,
                0.48f, 0.52f,
                0.14f, 0.52f
            ),
            rounding = CornerRounding(0.14f, 0.6f)
        )
        Morph(playTip, pauseRight)
    }

    // Предаллоцированные объекты — 0 аллокаций на кадр
    val pathLeft = remember { Path() }
    val pathRight = remember { Path() }
    val matrix = remember { Matrix() }
    val iconPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.White.toArgb()
        }
    }

    LaunchedEffect(isPlaying, timeScale) {
        val target = if (isPlaying) 1f else 0f
        // Anticipation-сжатие кнопки с сохранением объёма перед расправлением
        launch {
            buttonSqueeze.animateTo(0.15f, Motion.pressFloat(timeScale), initialVelocity = 3.2f)
            buttonSqueeze.animateTo(0f, Motion.bouncyFloat(timeScale), initialVelocity = -2.6f)
        }
        launch {
            morphProgress.animateTo(target, Motion.bouncyFloat(timeScale), initialVelocity = if (isPlaying) 1.5f else -1.5f)
        }
        launch {
            iconRotation.animateTo(if (isPlaying) 0f else 0f, Motion.snappyFloat(timeScale), initialVelocity = if (isPlaying) 180f else -180f)
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .liquidTouchInteraction(
                touchState = touchState,
                onClick = {
                    scope.springLaunch(buttonSqueeze, 0.16f, Motion.pressFloat(timeScale))
                    onToggle()
                }
            )
            .liquidGlass(
                backdrop = backdrop,
                shape = { Capsule() },
                touchState = touchState,
                refractionHeight = 16.dp,
                refractionAmount = 32.dp,
                tint = accentColor.copy(alpha = 0.10f),
                extraLayerBlock = {
                    val sq = buttonSqueeze.value
                    scaleX *= Motion.volumePreservingScaleX(sq)
                    scaleY *= Motion.volumePreservingScaleY(sq)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val p = morphProgress.value.coerceIn(0f, 1f)
            val cx = this.size.width * 0.5f
            val cy = this.size.height * 0.5f
            val iconScale = this.size.minDimension * 0.31f

            matrix.reset()
            matrix.postRotate(iconRotation.value * 0.12f)
            matrix.postScale(iconScale, iconScale)
            matrix.postTranslate(cx + (1f - p) * iconScale * 0.08f, cy)

            pathLeft.rewind()
            leftMorph.toPath(p, pathLeft)
            pathLeft.transform(matrix)

            pathRight.rewind()
            rightMorph.toPath(p, pathRight)
            pathRight.transform(matrix)

            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawPath(pathLeft, iconPaint)
                canvas.nativeCanvas.drawPath(pathRight, iconPaint)
            }
        }
    }
}

/**
 * Анимация №15: Лайк — сердце морфится через `graphics-shapes` (`Morph`) со squash & stretch,
 * выбрасывает 7 стеклянных микро-капелек по дугам через AGSL `smin` и упруго втягивает обратно.
 */
@Composable
fun LiquidHeartButton(
    isLiked: Boolean,
    onToggle: () -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    touchState: LiquidTouchState = rememberLiquidTouchState()
) {
    val timeScale = LocalMotionTimeScale.current
    val gyro = LocalGyroLight.current
    val view = LocalView.current

    val fillProgress = remember { Animatable(if (isLiked) 1f else 0f) }
    val burstProgress = remember { Animatable(0f) } // 0 -> 1 (выброс капелек) -> 0 (втягивание обратно)
    val heartSquash = remember { Animatable(0f) }

    // Morph: мягкая ромбо-капля -> контур сердца через RoundedPolygon
    val heartMorph = remember {
        val idlePoly = RoundedPolygon(
            vertices = floatArrayOf(
                0f, -0.45f,
                0.55f, -0.58f,
                0.78f, -0.10f,
                0f, 0.72f,
                -0.78f, -0.10f,
                -0.55f, -0.58f
            ),
            rounding = CornerRounding(0.28f, 0.6f)
        )
        val fullHeart = RoundedPolygon(
            vertices = floatArrayOf(
                0f, -0.32f,
                0.62f, -0.78f,
                0.96f, -0.12f,
                0f, 0.88f,
                -0.96f, -0.12f,
                -0.62f, -0.78f
            ),
            rounding = CornerRounding(0.32f, 0.8f)
        )
        Morph(idlePoly, fullHeart)
    }

    val reusePath = remember { Path() }
    val reuseMatrix = remember { Matrix() }
    val fillPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    val strokePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }

    val dropShader = remember { RuntimeShader(LiquidGlassShaders.SmoothMinMetaballStandaloneAgsl) }
    val dropBrush = remember(dropShader) { ShaderBrush(dropShader) }

    LaunchedEffect(isLiked, timeScale) {
        if (isLiked) {
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            launch { fillProgress.animateTo(1f, Motion.bouncyFloat(timeScale), initialVelocity = 3.5f) }
            launch {
                heartSquash.animateTo(-0.20f, Motion.pressFloat(timeScale))
                heartSquash.animateTo(0f, Motion.bouncyFloat(timeScale), initialVelocity = 2.8f)
            }
            launch {
                // Выброс капелек по дугам и последующее упругое втягивание обратно в сердце!
                burstProgress.snapTo(0f)
                burstProgress.animateTo(1f, Motion.snappyFloat(timeScale), initialVelocity = 5.5f)
                delay(Motion.staggerDelayMs(2, timeScale))
                burstProgress.animateTo(0f, Motion.bouncyFloat(timeScale), initialVelocity = -2.2f)
            }
        } else {
            launch { fillProgress.animateTo(0f, Motion.snappyFloat(timeScale)) }
            launch { burstProgress.animateTo(0f, Motion.snappyFloat(timeScale)) }
            launch {
                heartSquash.animateTo(0.14f, Motion.pressFloat(timeScale))
                heartSquash.animateTo(0f, Motion.bouncyFloat(timeScale))
            }
        }
    }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        // Слой AGSL smin стеклянных капелек, вылетающих за пределы кнопки и втягивающихся обратно
        Canvas(
            modifier = Modifier
                .size(size * 2.15f)
                .graphicsLayer { clip = false }
        ) {
            val b = burstProgress.value
            if (b > 0.015f) {
                val w = this.size.width.coerceAtLeast(1f)
                val h = this.size.height.coerceAtLeast(1f)
                val cx = w * 0.5f
                val cy = h * 0.5f
                val orbit = this.size.minDimension * 0.42f * b

                dropShader.setFloatUniform("size", w, h)
                // Центральное ядро + 7 разлетающихся по дугам капель
                dropShader.setFloatUniform("d0", cx, cy, 18f * (1f - b * 0.35f), 1f)
                for (k in 0 until 7) {
                    val baseAngle = (k * (2.0 * PI / 7.0) - PI / 2.0 + b * 0.38).toFloat()
                    val dist = orbit * (0.76f + 0.28f * sin(k * 1.9f))
                    val px = cx + cos(baseAngle) * dist
                    val py = cy + sin(baseAngle) * dist - b * (1f - b) * 26f
                    val r = (9.5f + (k % 3) * 3.2f) * sin((b.coerceIn(0f, 1f) * PI).toFloat()).coerceAtLeast(0.15f)
                    dropShader.setFloatUniform("d${k + 1}", px, py, r, 1f + b * 0.25f)
                }
                dropShader.setFloatUniform("smoothK", 24f * (1f - b * 0.5f) + 6f)
                dropShader.setFloatUniform("gyroTilt", gyro.tiltX, gyro.tiltY)
                dropShader.setFloatUniform("tintColor", 1f, 0.28f, 0.52f, 1f)
                dropShader.setFloatUniform("accentColor", 1f, 0.72f, 0.84f, 1f)
                dropShader.setFloatUniform("time", b * 3f)
                drawRect(brush = dropBrush)
            }
        }

        // Сама стеклянная кнопка сердца
        LiquidGlassButton(
            backdrop = backdrop,
            onClick = onToggle,
            touchState = touchState,
            tint = Color(0xFFFF3B6B).copy(alpha = 0.09f * fillProgress.value.coerceIn(0f, 1f)),
            modifier = Modifier.size(size)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = fillProgress.value.coerceIn(0f, 1f)
                val sq = heartSquash.value
                val sBase = this.size.minDimension * (0.24f + 0.04f * p)
                val sx = sBase * Motion.volumePreservingScaleX(sq)
                val sy = sBase * Motion.volumePreservingScaleY(sq)

                reuseMatrix.reset()
                reuseMatrix.postScale(sx, sy)
                reuseMatrix.postTranslate(this.size.width * 0.5f, this.size.height * 0.51f)

                reusePath.rewind()
                heartMorph.toPath(p, reusePath)
                reusePath.transform(reuseMatrix)

                fillPaint.color = Color(0xFFFF3B6B).copy(alpha = p).toArgb()
                strokePaint.color = Color.White.copy(alpha = 0.92f).toArgb()
                strokePaint.strokeWidth = 2.2.dp.toPx()

                drawIntoCanvas { canvas ->
                    if (p > 0.02f) {
                        canvas.nativeCanvas.drawPath(reusePath, fillPaint)
                    }
                    canvas.nativeCanvas.drawPath(reusePath, strokePaint)
                }
            }
        }
    }
}

/**
 * Анимация №16 (часть 1): Shuffle — две стрелки физически перестраиваются по дугам
 * и прокручиваются вокруг оси при переключении режима.
 */
@Composable
fun LiquidShuffleButton(
    enabled: Boolean,
    onToggle: () -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    accentColor: Color = Color(0xFF38BDF8),
    touchState: LiquidTouchState = rememberLiquidTouchState()
) {
    val timeScale = LocalMotionTimeScale.current
    val crossProgress = remember { Animatable(if (enabled) 1f else 0f) }
    val spinAngle = remember { Animatable(0f) }
    val squash = remember { Animatable(0f) }

    LaunchedEffect(enabled, timeScale) {
        launch {
            crossProgress.animateTo(if (enabled) 1f else 0f, Motion.bouncyFloat(timeScale), initialVelocity = 2.5f)
        }
        launch {
            spinAngle.animateTo(spinAngle.targetValue + 180f, Motion.snappyFloat(timeScale))
        }
        launch {
            squash.animateTo(0.16f, Motion.pressFloat(timeScale))
            squash.animateTo(0f, Motion.bouncyFloat(timeScale))
        }
    }

    val path1 = remember { androidx.compose.ui.graphics.Path() }
    val path2 = remember { androidx.compose.ui.graphics.Path() }
    val tip1 = remember { androidx.compose.ui.graphics.Path() }
    val tip2 = remember { androidx.compose.ui.graphics.Path() }

    LiquidGlassButton(
        backdrop = backdrop,
        onClick = onToggle,
        touchState = touchState,
        tint = accentColor.copy(alpha = 0.14f * crossProgress.value.coerceIn(0f, 1f)),
        modifier = modifier.size(size)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val sq = squash.value
                    scaleX = Motion.volumePreservingScaleX(sq)
                    scaleY = Motion.volumePreservingScaleY(sq)
                }
        ) {
            val w = this.size.width
            val h = this.size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val p = crossProgress.value.coerceIn(0f, 1f)
            val color = if (p > 0.5f) accentColor else Color.White.copy(alpha = 0.85f)
            val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

            rotate(degrees = (spinAngle.value % 360f) * 0.08f, pivot = Offset(cx, cy)) {
                val leftX = w * 0.25f
                val rightX = w * 0.75f
                val topY = h * 0.34f
                val botY = h * 0.66f

                val endY1 = topY + (botY - topY) * p
                val endY2 = botY + (topY - botY) * p

                path1.reset()
                path1.moveTo(leftX, topY)
                path1.cubicTo(cx, topY, cx, endY1, rightX, endY1)

                path2.reset()
                path2.moveTo(leftX, botY)
                path2.cubicTo(cx, botY, cx, endY2, rightX, endY2)

                drawPath(path1, color = color, style = stroke)
                drawPath(path2, color = color, style = stroke)

                val head = 4.5.dp.toPx()
                tip1.reset()
                tip1.moveTo(rightX - head, endY1 - head * 0.75f)
                tip1.lineTo(rightX, endY1)
                tip1.lineTo(rightX - head, endY1 + head * 0.75f)

                tip2.reset()
                tip2.moveTo(rightX - head, endY2 - head * 0.75f)
                tip2.lineTo(rightX, endY2)
                tip2.lineTo(rightX - head, endY2 + head * 0.75f)

                drawPath(tip1, color = color, style = stroke)
                drawPath(tip2, color = color, style = stroke)

                if (p > 0.1f) {
                    drawCircle(
                        color = accentColor.copy(alpha = p),
                        radius = 2.3.dp.toPx() * p,
                        center = Offset(cx, h * 0.84f)
                    )
                }
            }
        }
    }
}

/**
 * Анимация №16 (часть 2): Repeat (OFF -> ALL -> ONE) — круговая стрелка прокручивается на 360°
 * с объёмно-сохраняющим squash & stretch, а в режиме ONE из центра выстреливает значок «1».
 */
@Composable
fun LiquidRepeatButton(
    mode: RepeatModeState,
    onCycle: () -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    accentColor: Color = Color(0xFF38BDF8),
    touchState: LiquidTouchState = rememberLiquidTouchState()
) {
    val timeScale = LocalMotionTimeScale.current
    val rotation = remember { Animatable(0f) }
    val oneBadge = remember { Animatable(if (mode == RepeatModeState.ONE) 1f else 0f) }
    val squash = remember { Animatable(0f) }
    var initialized by remember { mutableStateOf(false) }

    val topHeadPath = remember { androidx.compose.ui.graphics.Path() }
    val botHeadPath = remember { androidx.compose.ui.graphics.Path() }
    val onePath = remember { androidx.compose.ui.graphics.Path() }

    LaunchedEffect(mode, timeScale) {
        if (initialized) {
            launch {
                rotation.animateTo(rotation.targetValue + 360f, Motion.snappyFloat(timeScale), initialVelocity = 420f)
            }
            launch {
                squash.animateTo(-0.16f, Motion.pressFloat(timeScale))
                squash.animateTo(0f, Motion.bouncyFloat(timeScale))
            }
        } else {
            initialized = true
        }
        launch {
            oneBadge.animateTo(
                if (mode == RepeatModeState.ONE) 1f else 0f,
                Motion.bouncyFloat(timeScale),
                initialVelocity = if (mode == RepeatModeState.ONE) 3.5f else -2f
            )
        }
    }

    val active = mode != RepeatModeState.OFF
    LiquidGlassButton(
        backdrop = backdrop,
        onClick = onCycle,
        touchState = touchState,
        tint = if (active) accentColor.copy(alpha = 0.14f) else Color.Transparent,
        modifier = modifier.size(size)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val sq = squash.value
                    scaleX = Motion.volumePreservingScaleX(sq)
                    scaleY = Motion.volumePreservingScaleY(sq)
                }
        ) {
            val cx = this.size.width * 0.5f
            val cy = this.size.height * 0.5f
            val r = this.size.minDimension * 0.24f
            val color = if (active) accentColor else Color.White.copy(alpha = 0.85f)
            val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

            rotate(degrees = rotation.value, pivot = Offset(cx, cy)) {
                drawArc(
                    color = color,
                    startAngle = -145f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = androidx.compose.ui.geometry.Size(r * 2f, r * 2f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = 35f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = androidx.compose.ui.geometry.Size(r * 2f, r * 2f),
                    style = stroke
                )
                val head = 4.2.dp.toPx()
                topHeadPath.reset()
                topHeadPath.moveTo(cx + r - head * 0.9f, cy - head * 1.1f)
                topHeadPath.lineTo(cx + r, cy - head * 0.1f)
                topHeadPath.lineTo(cx + r + head * 0.85f, cy - head * 0.95f)
                drawPath(topHeadPath, color = color, style = stroke)

                botHeadPath.reset()
                botHeadPath.moveTo(cx - r - head * 0.85f, cy + head * 0.95f)
                botHeadPath.lineTo(cx - r, cy + head * 0.1f)
                botHeadPath.lineTo(cx - r + head * 0.9f, cy + head * 1.1f)
                drawPath(botHeadPath, color = color, style = stroke)
            }

            val badge = oneBadge.value.coerceAtLeast(0f)
            if (badge > 0.04f) {
                val hOne = 5.5.dp.toPx() * badge
                val strokeOne = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                onePath.reset()
                onePath.moveTo(cx - 2.dp.toPx() * badge, cy - hOne * 0.45f)
                onePath.lineTo(cx + 0.3.dp.toPx(), cy - hOne)
                onePath.lineTo(cx + 0.3.dp.toPx(), cy + hOne)
                drawPath(
                    onePath,
                    color = Color.White.copy(alpha = badge.coerceIn(0f, 1f)),
                    style = strokeOne
                )
            }
        }
    }
}
