package app.island.ui.components

import android.graphics.RuntimeShader
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.island.glass.LiquidGlassShaders
import app.island.glass.LocalGyroLight
import app.island.glass.glassRoundedShape
import app.island.glass.liquidGlass
import app.island.glass.liquidTouchInteraction
import app.island.glass.rememberLiquidTouchState
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@Immutable
data class LiquidMenuItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val accent: Color = Color.White,
    val onClick: () -> Unit
)

/**
 * Анимация №11: Стеклянное меню —
 * - Капля меню вырастает из кнопки-источника и отрывается через тонкую AGSL `smin`-перемычку,
 * - Пункты меню появляются по очереди (stagger 30 мс, overlapping action по дугам),
 * - Закрытие происходит точным обратным движением: пункты втягиваются, перемычка вновь смыкается,
 *   и капля сливается обратно в кнопку.
 */
@Composable
fun LiquidDropMenu(
    expanded: Boolean,
    items: List<LiquidMenuItem>,
    backdrop: Backdrop,
    accentColor: Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    menuWidth: Dp = 230.dp,
    anchorAlignment: Alignment.Horizontal = Alignment.End
) {
    val timeScale = LocalMotionTimeScale.current
    val gyro = LocalGyroLight.current

    val openProgress = remember { Animatable(if (expanded) 1f else 0f) }
    val bridgeShader = remember { RuntimeShader(LiquidGlassShaders.SmoothMinMetaballStandaloneAgsl) }
    val bridgeBrush = remember(bridgeShader) { ShaderBrush(bridgeShader) }

    LaunchedEffect(expanded, timeScale) {
        if (expanded) {
            openProgress.animateTo(1f, Motion.bouncyFloat(timeScale), initialVelocity = 1.8f)
        } else {
            openProgress.animateTo(0f, Motion.snappyFloat(timeScale), initialVelocity = -1.6f)
        }
    }

    val p = openProgress.value
    if (p <= 0.01f && !expanded) return

    val anchorPivotX = when (anchorAlignment) {
        Alignment.Start -> 0.15f
        Alignment.CenterHorizontally -> 0.5f
        else -> 0.85f
    }

    Column(
        modifier = modifier.width(menuWidth),
        horizontalAlignment = anchorAlignment
    ) {
        // Тонкая AGSL smooth-min перемычка между кнопкой-источником и оторвавшейся каплей меню
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .graphicsLayer {
                    alpha = (p * 1.4f).coerceIn(0f, 1f)
                }
        ) {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val ax = w * anchorPivotX
            // При p ~ 0.2..0.7 перемычка тянется тонкой жидкой нитью и отрывается на p > 0.78
            val neckPhase = (1f - abs(p - 0.45f) * 2.1f).coerceIn(0f, 1f)
            val topR = 13f * (0.4f + 0.6f * neckPhase)
            val midR = 9f * neckPhase
            val botR = 16f * p.coerceIn(0f, 1f)

            bridgeShader.setFloatUniform("size", w, h)
            bridgeShader.setFloatUniform("d0", ax, 2f, topR, 1.1f)
            bridgeShader.setFloatUniform("d1", ax, h * (0.42f + p * 0.14f), midR, 1.4f + (1f - neckPhase))
            bridgeShader.setFloatUniform("d2", ax, h - 1f, botR, 0.8f)
            bridgeShader.setFloatUniform("d3", 0f, 0f, 0f, 1f)
            bridgeShader.setFloatUniform("d4", 0f, 0f, 0f, 1f)
            bridgeShader.setFloatUniform("d5", 0f, 0f, 0f, 1f)
            bridgeShader.setFloatUniform("d6", 0f, 0f, 0f, 1f)
            bridgeShader.setFloatUniform("d7", 0f, 0f, 0f, 1f)
            bridgeShader.setFloatUniform("smoothK", 22f * neckPhase + 4f)
            bridgeShader.setFloatUniform("gyroTilt", gyro.tiltX, gyro.tiltY)
            bridgeShader.setFloatUniform("tintColor", accentColor.red, accentColor.green, accentColor.blue, 1f)
            bridgeShader.setFloatUniform("accentColor", 1f, 1f, 1f, 1f)
            bridgeShader.setFloatUniform("time", p * 4f)
            drawRect(brush = bridgeBrush)
        }

        // Тело капли меню — растёт из точки отрыва и упруго возвращается туда же
        val menuShape = remember { glassRoundedShape(24.dp) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val v = openProgress.value
                    val clamped = v.coerceAtLeast(0.001f)
                    val stretchY = Motion.volumePreservingScaleY(-(1f - clamped).coerceIn(-0.2f, 0.25f) * 0.55f)
                    val stretchX = Motion.volumePreservingScaleX(-(1f - clamped).coerceIn(-0.2f, 0.25f) * 0.55f)
                    scaleX = (0.18f + 0.82f * clamped) * stretchX
                    scaleY = (0.12f + 0.88f * clamped) * stretchY
                    translationY = -(1f - clamped) * 28f
                    transformOrigin = TransformOrigin(anchorPivotX, 0f)
                    alpha = (clamped * 1.4f).coerceIn(0f, 1f)
                }
                .liquidGlass(
                    backdrop = backdrop,
                    shape = { menuShape },
                    refractionHeight = 14.dp,
                    refractionAmount = 26.dp,
                    blurRadius = 1.4.dp,
                    shadowRadius = 24.dp,
                    shadowAlpha = 0.34f
                )
                .padding(vertical = 8.dp, horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items.forEachIndexed { index, item ->
                LiquidDropMenuRow(
                    item = item,
                    index = index,
                    total = items.size,
                    expanded = expanded,
                    backdrop = backdrop,
                    onSelect = {
                        item.onClick()
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
private fun LiquidDropMenuRow(
    item: LiquidMenuItem,
    index: Int,
    total: Int,
    expanded: Boolean,
    backdrop: Backdrop,
    onSelect: () -> Unit
) {
    val timeScale = LocalMotionTimeScale.current
    val itemProgress = remember { Animatable(if (expanded) 1f else 0f) }
    val touch = rememberLiquidTouchState()

    LaunchedEffect(expanded, timeScale) {
        if (expanded) {
            delay(Motion.staggerDelayMs(index, timeScale))
            itemProgress.animateTo(1f, Motion.snappyFloat(timeScale), initialVelocity = 2.0f)
        } else {
            // При закрытии нижние пункты уходят первыми (обратный каскад)
            val revIndex = (total - 1 - index).coerceAtLeast(0)
            delay(Motion.staggerDelayMs(revIndex, timeScale) / 2)
            itemProgress.animateTo(0f, Motion.snappyFloat(timeScale))
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val t = itemProgress.value
                val arc = Motion.arcPoint(Offset(14f, -18f), Offset.Zero, -12f, t)
                translationX = arc.x
                translationY = arc.y
                alpha = (t * 1.25f).coerceIn(0f, 1f)
                val s = (0.85f + 0.15f * t).coerceAtLeast(0.01f)
                scaleX = s
                scaleY = s
            }
            .liquidTouchInteraction(touchState = touch, onClick = onSelect)
            .liquidGlass(
                backdrop = backdrop,
                shape = { Capsule() },
                touchState = touch,
                refractionHeight = 8.dp,
                refractionAmount = 14.dp,
                blurRadius = 0.6.dp,
                shadowRadius = 6.dp,
                shadowAlpha = 0.08f
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            tint = item.accent,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = item.label,
            color = Color.White.copy(alpha = 0.94f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

enum class LiquidSheetDetent(val fraction: Float) {
    COLLAPSED(0f),
    HALF(0.52f),
    EXPANDED(0.88f)
}

/**
 * Анимация №12: Стеклянные шторки (Очередь / Настройки Острова / Эквалайзер) —
 * - Полностью тянутся и перехватываются пальцем на любом кадре,
 * - Упруго выгибаются (volume-preserving squash & stretch + наклон) пропорционально скорости пальца,
 * - Rubber-band при перетягивании выше максимума,
 * - Передача скорости пальца из VelocityTracker в пружины на точках остановки (Collapsed / Half / Expanded).
 */
@Composable
fun LiquidBottomSheet(
    detent: LiquidSheetDetent,
    onDetentChange: (LiquidSheetDetent) -> Unit,
    backdrop: Backdrop,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val timeScale = LocalMotionTimeScale.current
    val view = LocalView.current

    val sheetFraction = remember { Animatable(detent.fraction) }
    val velocityBow = remember { Animatable(0f) } // упругий выгиб корпуса по скорости драга

    LaunchedEffect(detent, timeScale) {
        sheetFraction.animateTo(detent.fraction, Motion.fluidFloat(timeScale))
    }

    if (sheetFraction.value <= 0.008f && detent == LiquidSheetDetent.COLLAPSED) return

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val fullHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val density = LocalDensity.current

        // Затемнение фона под шторкой, привязанное строго к прогрессу пружины
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = (sheetFraction.value * 0.58f).coerceIn(0f, 0.58f)
                }
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures { onDetentChange(LiquidSheetDetent.COLLAPSED) }
                }
        )

        val sheetShape = remember { glassRoundedShape(32.dp) }
        val maxSheetHeightDp = with(density) { (fullHeightPx * 0.90f).toDp() }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(maxSheetHeightDp)
                .graphicsLayer {
                    val frac = sheetFraction.value
                    val clampedTop = if (frac > LiquidSheetDetent.EXPANDED.fraction) {
                        val excess = (frac - LiquidSheetDetent.EXPANDED.fraction) * fullHeightPx
                        LiquidSheetDetent.EXPANDED.fraction + Motion.rubberBand(excess, 150f) / fullHeightPx
                    } else frac
                    val visiblePx = (clampedTop * fullHeightPx).coerceAtLeast(0f)
                    val sheetPx = fullHeightPx * 0.90f
                    translationY = (sheetPx - visiblePx).coerceAtLeast(-42f)

                    // Выгиб корпуса шторки по скорости движения пальца с сохранением объёма
                    val bow = velocityBow.value.coerceIn(-0.12f, 0.12f)
                    scaleY = Motion.volumePreservingScaleY(-bow, maxDeform = 0.14f)
                    scaleX = Motion.volumePreservingScaleX(-bow, maxDeform = 0.14f)
                    rotationX = (bow * 24f).coerceIn(-4.5f, 4.5f)
                    cameraDistance = 18f * density.density
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .liquidGlass(
                    backdrop = backdrop,
                    shape = { sheetShape },
                    refractionHeight = 16.dp,
                    refractionAmount = 30.dp,
                    blurRadius = 1.6.dp,
                    shadowRadius = 28.dp,
                    shadowAlpha = 0.42f
                )
                .pointerInput(timeScale) {
                    val tracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            tracker.resetTracking()
                            scope.launch {
                                sheetFraction.stop()
                                velocityBow.stop()
                            }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val deltaFrac = -dragAmount / fullHeightPx
                            val vy = tracker.calculateVelocity().y
                            val bowTarget = (-vy * 0.000045f).coerceIn(-0.11f, 0.11f)
                            scope.launch {
                                sheetFraction.snapTo((sheetFraction.value + deltaFrac).coerceIn(-0.08f, 1.18f))
                                velocityBow.snapTo(bowTarget)
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                sheetFraction.animateTo(detent.fraction, Motion.fluidFloat(timeScale))
                                velocityBow.animateTo(0f, Motion.bouncyFloat(timeScale))
                            }
                        },
                        onDragEnd = {
                            val vy = tracker.calculateVelocity().y // px/sec (вниз > 0, вверх < 0)
                            val fracVelocity = -vy / fullHeightPx
                            // Прогнозируемая точка остановки с учётом импульса пальца
                            val projected = sheetFraction.value + fracVelocity * 0.16f
                            val nextDetent = when {
                                projected < 0.24f -> LiquidSheetDetent.COLLAPSED
                                projected < 0.70f -> LiquidSheetDetent.HALF
                                else -> LiquidSheetDetent.EXPANDED
                            }
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onDetentChange(nextDetent)
                            scope.launch {
                                sheetFraction.animateTo(
                                    targetValue = nextDetent.fraction,
                                    animationSpec = if (nextDetent == LiquidSheetDetent.COLLAPSED) {
                                        Motion.heavyFloat(timeScale)
                                    } else {
                                        Motion.bouncyFloat(timeScale)
                                    },
                                    initialVelocity = fracVelocity
                                )
                            }
                            scope.launch {
                                velocityBow.animateTo(0f, Motion.bouncyFloat(timeScale))
                            }
                        }
                    )
                }
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            // Стеклянный язычок-ручка шторки
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(44.dp)
                    .height(5.dp)
                    .clip(Capsule())
                    .background(Color.White.copy(alpha = 0.42f))
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (detent == LiquidSheetDetent.EXPANDED) "Свернуть" else "Развернуть",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    modifier = Modifier.pointerInput(detent) {
                        detectTapGestures {
                            onDetentChange(
                                if (detent == LiquidSheetDetent.EXPANDED) LiquidSheetDetent.HALF
                                else LiquidSheetDetent.EXPANDED
                            )
                        }
                    }
                )
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}
