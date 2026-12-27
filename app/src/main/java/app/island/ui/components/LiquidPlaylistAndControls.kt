package app.island.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.island.glass.LocalGyroLight
import app.island.glass.glassRoundedShape
import app.island.glass.liquidGlass
import app.island.glass.liquidTouchInteraction
import app.island.glass.rememberLiquidTouchState
import app.island.media.Track
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import app.island.motion.ScalarSpring
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Анимации №13 и №14: Жидкий плейлист —
 * - №13 Инерция прокрутки: строки вытягиваются (`scaleY`) и наклоняются в 3D (`rotationX`)
 *   пропорционально скорости скролла; стеклянная линза выделения физически перетекает
 *   на выбранный трек с отставанием хвоста (lead/trail stretch).
 * - №14 Свайп строки (rubber-band быстрые действия: Лайк / В очередь / Удалить)
 *   и перетаскивание треков: при удержании строка поднимается (1.05x + усиление линзы),
 *   а остальные строки упруго расступаются на пружинах `Snappy`.
 */
@Composable
fun LiquidPlaylist(
    tracks: List<Track>,
    selectedTrackId: String?,
    likedIds: Set<String>,
    backdrop: Backdrop,
    accentColor: Color,
    onSelectTrack: (Track) -> Unit,
    onToggleLike: (Track) -> Unit,
    onQueueNext: (Track) -> Unit,
    onRemoveTrack: (Track) -> Unit,
    onMoveTrack: (fromIndex: Int, toIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(bottom = 180.dp)
) {
    val timeScale = LocalMotionTimeScale.current
    val view = LocalView.current
    val density = LocalDensity.current
    val rowHeightPx = with(density) { 78.dp.toPx() }

    // №13: Непрерывный датчик скорости прокрутки на пружине (60–120 FPS без рекомпозиций)
    val scrollVelSpring = remember { ScalarSpring(0f, Motion.FLUID_STIFFNESS, Motion.FLUID_DAMPING) }
    LaunchedEffect(listState, timeScale) {
        var prevIndex = listState.firstVisibleItemIndex
        var prevOffset = listState.firstVisibleItemScrollOffset
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (lastNs == 0L) lastNs = now
                val dt = ((now - lastNs) / 1e9f).coerceIn(0.002f, 0.05f)
                lastNs = now
                val idx = listState.firstVisibleItemIndex
                val off = listState.firstVisibleItemScrollOffset
                val deltaPx = ((idx - prevIndex) * rowHeightPx) + (off - prevOffset)
                prevIndex = idx
                prevOffset = off
                val instVel = (deltaPx / dt).coerceIn(-4500f, 4500f)
                scrollVelSpring.target = instVel
                scrollVelSpring.step(dt, timeScale)
            }
        }
    }

    // №13: Перетекающая стеклянная линза на выбранную строку (передний и задний край с разной жёсткостью)
    val selectedRowY = remember { mutableFloatStateOf(-1f) }
    val lensTop = remember { Animatable(0f) }
    val lensBottom = remember { Animatable(rowHeightPx) }
    var lensInitialized by remember { mutableStateOf(false) }

    LaunchedEffect(selectedRowY.floatValue, timeScale) {
        val y = selectedRowY.floatValue
        if (y >= 0f) {
            if (!lensInitialized) {
                lensTop.snapTo(y)
                lensBottom.snapTo(y + rowHeightPx - 10f)
                lensInitialized = true
            } else {
                val movingDown = y > lensTop.value
                val topSpec = if (movingDown) Motion.fluidFloat(timeScale) else Motion.snappyFloat(timeScale)
                val botSpec = if (movingDown) Motion.snappyFloat(timeScale) else Motion.fluidFloat(timeScale)
                launch { lensTop.animateTo(y, topSpec) }
                launch { lensBottom.animateTo(y + rowHeightPx - 10f, botSpec) }
            }
        }
    }

    // №14: Состояние перетаскивания трека (drag-to-reorder)
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }

    Box(modifier = modifier.fillMaxSize()) {
        // Перетекающая линза активного трека (отрисовывается под строкой, но поверх фона!)
        if (lensInitialized && selectedRowY.floatValue >= 0f && draggingIndex < 0) {
            val shape = remember { glassRoundedShape(22.dp) }
            val topVal = lensTop.value
            val botVal = lensBottom.value
            val hPx = (botVal - topVal).coerceAtLeast(48f)
            val hDp = with(density) { hPx.toDp() }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(hDp)
                    .graphicsLayer {
                        translationY = topVal
                        // Лёгкое сужение по X при вертикальном перетекании (сохранение объёма)
                        val stretch = ((hPx / (rowHeightPx - 10f)) - 1f).coerceIn(-0.18f, 0.28f)
                        scaleX = Motion.volumePreservingScaleX(-stretch * 0.35f)
                    }
                    .liquidGlass(
                        backdrop = backdrop,
                        shape = { shape },
                        refractionHeight = 14.dp,
                        refractionAmount = 28.dp,
                        blurRadius = 1.0.dp,
                        tint = accentColor.copy(alpha = 0.14f),
                        shadowRadius = 16.dp,
                        shadowAlpha = 0.22f
                    )
            )
        }

        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                val isSelected = track.id == selectedTrackId
                val isDragging = draggingIndex == index

                // Вычисляем, на сколько соседние строки расступаются при перетаскивании
                val targetIndex = if (draggingIndex >= 0) {
                    (draggingIndex + (dragDeltaY / rowHeightPx).roundToInt()).coerceIn(0, tracks.lastIndex)
                } else -1

                val partOffsetPx = when {
                    draggingIndex < 0 || isDragging -> 0f
                    draggingIndex < index && index <= targetIndex -> -rowHeightPx
                    draggingIndex > index && index >= targetIndex -> rowHeightPx
                    else -> 0f
                }

                LiquidTrackRow(
                    track = track,
                    isSelected = isSelected,
                    isLiked = track.id in likedIds,
                    isDragging = isDragging,
                    dragOffsetY = if (isDragging) dragDeltaY else 0f,
                    partOffsetTargetY = partOffsetPx,
                    scrollVelocityProvider = { scrollVelSpring.value },
                    backdrop = backdrop,
                    accentColor = accentColor,
                    onPositionedY = { y ->
                        if (isSelected) selectedRowY.floatValue = y
                    },
                    onSelect = { onSelectTrack(track) },
                    onToggleLike = { onToggleLike(track) },
                    onQueueNext = { onQueueNext(track) },
                    onRemove = { onRemoveTrack(track) },
                    onStartDrag = {
                        draggingIndex = index
                        dragDeltaY = 0f
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    },
                    onDragBy = { dy ->
                        dragDeltaY += dy
                    },
                    onEndDrag = {
                        if (draggingIndex >= 0) {
                            val from = draggingIndex
                            val to = (from + (dragDeltaY / rowHeightPx).roundToInt()).coerceIn(0, tracks.lastIndex)
                            draggingIndex = -1
                            dragDeltaY = 0f
                            if (from != to) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                onMoveTrack(from, to)
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun LiquidTrackRow(
    track: Track,
    isSelected: Boolean,
    isLiked: Boolean,
    isDragging: Boolean,
    dragOffsetY: Float,
    partOffsetTargetY: Float,
    scrollVelocityProvider: () -> Float,
    backdrop: Backdrop,
    accentColor: Color,
    onPositionedY: (Float) -> Unit,
    onSelect: () -> Unit,
    onToggleLike: () -> Unit,
    onQueueNext: () -> Unit,
    onRemove: () -> Unit,
    onStartDrag: () -> Unit,
    onDragBy: (Float) -> Unit,
    onEndDrag: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val timeScale = LocalMotionTimeScale.current
    val view = LocalView.current

    val swipeX = remember { Animatable(0f) }
    val partOffset = remember { Animatable(0f) }
    val liftProgress = remember { Animatable(0f) }
    val touch = rememberLiquidTouchState()

    LaunchedEffect(partOffsetTargetY, timeScale) {
        partOffset.animateTo(partOffsetTargetY, Motion.snappyFloat(timeScale))
    }
    LaunchedEffect(isDragging, timeScale) {
        liftProgress.animateTo(
            if (isDragging) 1f else 0f,
            if (isDragging) Motion.bouncyFloat(timeScale) else Motion.snappyFloat(timeScale)
        )
    }

    val rowShape = remember { glassRoundedShape(20.dp) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(70.dp)
            .zIndex(if (isDragging) 20f else if (isSelected) 2f else 0f)
            .onGloballyPositioned { coords ->
                onPositionedY(coords.positionInParent().y)
            }
            .graphicsLayer {
                // №13: вытягивание и 3D-наклон строк по скорости скролла
                val vel = scrollVelocityProvider()
                val tiltX = (vel * 0.0032f).coerceIn(-11f, 11f)
                val stretchY = (abs(vel) * 0.000035f).coerceIn(0f, 0.10f)
                val lift = liftProgress.value

                translationY = partOffset.value + dragOffsetY
                val baseScale = 1f + lift * 0.055f
                scaleX = baseScale * Motion.volumePreservingScaleX(-stretchY * 0.5f)
                scaleY = baseScale * Motion.volumePreservingScaleY(-stretchY * 0.5f)
                rotationX = tiltX * (1f - lift)
                cameraDistance = 16f * density
            }
    ) {
        // Фоновые быстрые действия, открываемые свайпом строки (№14)
        if (abs(swipeX.value) > 4f) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Свайп вправо -> Лайк / Далее
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.graphicsLayer {
                        val p = (swipeX.value / 110f).coerceIn(0f, 1.2f)
                        alpha = p.coerceIn(0f, 1f)
                        scaleX = 0.7f + 0.35f * p
                        scaleY = 0.7f + 0.35f * p
                    }
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = null,
                        tint = Color(0xFFFF3B6B),
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = if (isLiked) "Убрать лайк" else "В любимые",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Свайп влево -> В очередь / Удалить
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.graphicsLayer {
                        val p = (-swipeX.value / 110f).coerceIn(0f, 1.2f)
                        alpha = p.coerceIn(0f, 1f)
                        scaleX = 0.7f + 0.35f * p
                        scaleY = 0.7f + 0.35f * p
                    }
                ) {
                    Text(
                        text = if (swipeX.value < -190f) "Удалить" else "Следующим",
                        color = if (swipeX.value < -190f) Color(0xFFFF6B6B) else accentColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = if (swipeX.value < -190f) Icons.Rounded.DeleteOutline else Icons.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = if (swipeX.value < -190f) Color(0xFFFF6B6B) else accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Сама стеклянная строка трека
        Row(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val sx = swipeX.value
                    translationX = Motion.rubberBand(sx, 260f, 0.72f)
                    rotationZ = (sx * 0.009f).coerceIn(-3f, 3f)
                }
                .pointerInput(track.id, timeScale) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            tracker.resetTracking()
                            scope.launch { swipeX.stop() }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            scope.launch { swipeX.snapTo(swipeX.value + dragAmount) }
                        },
                        onDragCancel = {
                            scope.launch { swipeX.animateTo(0f, Motion.bouncyFloat(timeScale)) }
                        },
                        onDragEnd = {
                            val vx = tracker.calculateVelocity().x
                            val x = swipeX.value
                            when {
                                x > 110f -> {
                                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                    onToggleLike()
                                }
                                x < -190f -> {
                                    view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                                    onRemove()
                                }
                                x < -105f -> {
                                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                    onQueueNext()
                                }
                            }
                            scope.launch {
                                swipeX.animateTo(0f, Motion.bouncyFloat(timeScale), initialVelocity = vx * 0.35f)
                            }
                        }
                    )
                }
                .liquidTouchInteraction(touchState = touch, onClick = onSelect)
                .liquidGlass(
                    backdrop = backdrop,
                    shape = { rowShape },
                    touchState = touch,
                    refractionHeight = (10f + liftProgress.value * 8f).dp,
                    refractionAmount = (18f + liftProgress.value * 14f).dp,
                    blurRadius = 1.0.dp,
                    tint = if (isSelected) accentColor.copy(alpha = 0.08f) else Color.Transparent,
                    shadowRadius = (10f + liftProgress.value * 18f).dp,
                    shadowAlpha = 0.14f + liftProgress.value * 0.26f
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Мини-обложка
            val artShape = remember { glassRoundedShape(12.dp) }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(artShape)
                    .background(Brush.linearGradient(track.palette.ifEmpty { Track.DefaultPalette }))
            ) {
                track.artwork?.let { bmp ->
                    val img = remember(bmp) { bmp.asImageBitmap() }
                    Image(
                        bitmap = img,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = if (isSelected) accentColor else Color.White,
                    fontSize = 15.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${track.artist} • ${formatShortDuration(track.durationMs)}",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isLiked) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = Color(0xFFFF3B6B),
                    modifier = Modifier.size(16.dp)
                )
            }

            // Ручка перетаскивания трека (№14 long-press lift & reorder)
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .pointerInput(track.id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { onStartDrag() },
                            onDrag = { change, amount ->
                                change.consume()
                                onDragBy(amount.y)
                            },
                            onDragEnd = { onEndDrag() },
                            onDragCancel = { onEndDrag() }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = "Перетащить трек",
                    tint = Color.White.copy(alpha = if (isDragging) 1f else 0.55f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

private fun formatShortDuration(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(s / 60L, s % 60L)
}

/**
 * Анимация №17 (часть 1): Переключатель (LiquidSwitch) —
 * капля-бегунок тянется в сторону переключения (передний край опережает задний),
 * перетекает с сохранением объёма и догоняет себя с упругим отскоком `Bouncy`.
 */
@Composable
fun LiquidSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    backdrop: Backdrop,
    accentColor: Color = Color(0xFF34D399),
    modifier: Modifier = Modifier
) {
    val timeScale = LocalMotionTimeScale.current
    val gyro = LocalGyroLight.current
    val view = LocalView.current

    // Две независимые пружины для переднего и заднего края капли!
    val leftEdge = remember { Animatable(if (checked) 1f else 0f) }
    val rightEdge = remember { Animatable(if (checked) 1f else 0f) }

    LaunchedEffect(checked, timeScale) {
        val target = if (checked) 1f else 0f
        if (checked) {
            // Движение вправо: правый край убегает быстро (Press/Snappy), левый догоняет (Fluid/Bouncy)
            launch { rightEdge.animateTo(target, Motion.pressFloat(timeScale)) }
            launch { leftEdge.animateTo(target, Motion.bouncyFloat(timeScale)) }
        } else {
            // Движение влево: левый край убегает первым, правый догоняет!
            launch { leftEdge.animateTo(target, Motion.pressFloat(timeScale)) }
            launch { rightEdge.animateTo(target, Motion.bouncyFloat(timeScale)) }
        }
    }

    val trackW = 66.dp
    val trackH = 32.dp
    val thumbMinW = 28.dp
    val density = LocalDensity.current

    Box(
        modifier = modifier
            .size(trackW, trackH)
            .clip(Capsule())
            .background(
                if (checked) accentColor.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.16f)
            )
            .pointerInput(checked) {
                detectTapGestures {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onCheckedChange(!checked)
                }
            }
            .padding(2.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        val travelPx = with(density) { (trackW - thumbMinW - 4.dp).toPx() }
        val minWPx = with(density) { thumbMinW.toPx() }
        val startPx = leftEdge.value.coerceIn(-0.08f, 1.08f) * travelPx
        val endPx = rightEdge.value.coerceIn(-0.08f, 1.08f) * travelPx + minWPx
        val stretchPx = abs(endPx - startPx).coerceAtLeast(minWPx)
        val stretchRatio = (stretchPx / minWPx).coerceIn(0.85f, 1.7f)
        val curWDp = with(density) { stretchPx.toDp() }

        Box(
            modifier = Modifier
                .width(curWDp)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = minOf(startPx, endPx - minWPx)
                    // Сохранение объёма: когда капля вытянута в перетекании, она чуть тоньше по высоте
                    scaleY = (1f / kotlin.math.sqrt(stretchRatio)).coerceIn(0.74f, 1.12f)
                }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { Capsule() },
                    effects = {
                        vibrancy()
                        blur(0.7.dp.toPx())
                        lens(
                            refractionHeight = 7.dp.toPx(),
                            refractionAmount = 14.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    },
                    highlight = {
                        Highlight(
                            width = 0.85.dp,
                            blurRadius = 0.4.dp,
                            alpha = 0.95f,
                            style = HighlightStyle.Default(
                                color = Color.White.copy(alpha = 0.9f),
                                blendMode = BlendMode.Plus,
                                angle = gyro.lightAngleDeg
                            )
                        )
                    },
                    shadow = { Shadow(radius = 8.dp, color = Color.Black.copy(alpha = 0.22f)) },
                    innerShadow = { InnerShadow(radius = 3.dp, color = Color.Black.copy(alpha = 0.12f)) }
                )
        )
    }
}

@Immutable
data class LiquidTabItem(
    val title: String,
    val icon: ImageVector
)

/**
 * Анимация №17 (часть 2): Вкладки (LiquidTabBar) —
 * стеклянная капля-линза вытягивается вперёд по направлению выбора (leading/trailing dual springs),
 * перетекает через вкладки, догоняет себя с отскоком и увеличивает активную иконку/подпись.
 */
@Composable
fun LiquidTabBar(
    tabs: List<LiquidTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val timeScale = LocalMotionTimeScale.current
    val gyro = LocalGyroLight.current
    val view = LocalView.current

    val lead = remember { Animatable(selectedIndex.toFloat()) }
    val trail = remember { Animatable(selectedIndex.toFloat()) }

    LaunchedEffect(selectedIndex, timeScale) {
        val target = selectedIndex.toFloat()
        val movingRight = target > lead.value
        if (movingRight) {
            launch { lead.animateTo(target, Motion.snappyFloat(timeScale), initialVelocity = 2.2f) }
            launch { trail.animateTo(target, Motion.fluidFloat(timeScale)) }
        } else {
            launch { trail.animateTo(target, Motion.snappyFloat(timeScale), initialVelocity = -2.2f) }
            launch { lead.animateTo(target, Motion.fluidFloat(timeScale)) }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .liquidGlass(
                backdrop = backdrop,
                shape = { Capsule() },
                refractionHeight = 12.dp,
                refractionAmount = 22.dp,
                blurRadius = 1.4.dp,
                shadowRadius = 20.dp,
                shadowAlpha = 0.30f
            )
            .padding(5.dp)
    ) {
        val count = tabs.size.coerceAtLeast(1)
        val cellW = constraints.maxWidth.toFloat() / count
        val density = LocalDensity.current

        val minIdx = minOf(lead.value, trail.value)
        val maxIdx = maxOf(lead.value, trail.value)
        val indicatorLeftPx = minIdx * cellW
        val indicatorWidthPx = ((maxIdx - minIdx) + 1f) * cellW
        val stretchFactor = (indicatorWidthPx / cellW).coerceIn(1f, 2.2f)

        // Перетекающая стеклянная капля-индикатор
        Box(
            modifier = Modifier
                .width(with(density) { indicatorWidthPx.coerceAtLeast(1f).toDp() })
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = indicatorLeftPx
                    // Сохранение объёма при растяжении капли между вкладками
                    scaleY = (1f / kotlin.math.sqrt(stretchFactor * 0.65f + 0.35f)).coerceIn(0.82f, 1.05f)
                }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { Capsule() },
                    effects = {
                        vibrancy()
                        blur(0.6.dp.toPx())
                        lens(
                            refractionHeight = 10.dp.toPx(),
                            refractionAmount = 22.dp.toPx(),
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
                                angle = gyro.lightAngleDeg
                            )
                        )
                    },
                    shadow = { Shadow(radius = 10.dp, color = Color.Black.copy(alpha = 0.22f)) },
                    onDrawSurface = {
                        drawRect(accentColor.copy(alpha = 0.16f))
                    }
                )
        )

        Row(modifier = Modifier.fillMaxSize()) {
            tabs.forEachIndexed { idx, tab ->
                val active = idx == selectedIndex
                val tabScale = remember(idx) { Animatable(if (active) 1.06f else 1f) }
                LaunchedEffect(active, timeScale) {
                    tabScale.animateTo(if (active) 1.08f else 0.96f, Motion.bouncyFloat(timeScale))
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(idx) {
                            detectTapGestures {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onSelect(idx)
                            }
                        }
                        .graphicsLayer {
                            scaleX = tabScale.value
                            scaleY = tabScale.value
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.title,
                        tint = if (active) Color.White else Color.White.copy(alpha = 0.58f),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = tab.title,
                        color = if (active) Color.White else Color.White.copy(alpha = 0.58f),
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Анимация №18: Поиск —
 * круглая стеклянная кнопка поиска расплывается из своей точки в широкую капсулу поля ввода
 * (с anticipation + squash-stretch), а результаты всплывают по очереди (stagger 30 мс по дугам).
 */
@Composable
fun LiquidMorphSearchBar(
    expanded: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
    backdrop: Backdrop,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val timeScale = LocalMotionTimeScale.current
    val morph = remember { Animatable(if (expanded) 1f else 0f) }
    val squash = remember { Animatable(0f) }
    val touch = rememberLiquidTouchState()

    LaunchedEffect(expanded, timeScale) {
        launch {
            squash.animateTo(if (expanded) -0.10f else 0.10f, Motion.pressFloat(timeScale))
            squash.animateTo(0f, Motion.bouncyFloat(timeScale))
        }
        launch {
            morph.animateTo(
                if (expanded) 1f else 0f,
                if (expanded) Motion.snappyFloat(timeScale) else Motion.fluidFloat(timeScale),
                initialVelocity = if (expanded) 1.6f else -1.4f
            )
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd
    ) {
        val fullW = maxWidth
        val minW = 48.dp
        val p = morph.value.coerceIn(0f, 1f)
        val curW = minW + (fullW - minW) * p

        Row(
            modifier = Modifier
                .width(curW)
                .height(48.dp)
                .liquidTouchInteraction(
                    touchState = touch,
                    onClick = if (!expanded) ({ onExpandedChange(true) }) else null
                )
                .liquidGlass(
                    backdrop = backdrop,
                    shape = { Capsule() },
                    touchState = touch,
                    refractionHeight = 11.dp,
                    refractionAmount = 22.dp,
                    blurRadius = 1.2.dp,
                    extraLayerBlock = {
                        val sq = squash.value
                        scaleX *= Motion.volumePreservingScaleX(sq)
                        scaleY *= Motion.volumePreservingScaleY(sq)
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    }
                )
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Поиск",
                tint = if (expanded) accentColor else Color.White,
                modifier = Modifier.size(20.dp)
            )
            if (p > 0.25f) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer { alpha = ((p - 0.25f) / 0.75f).coerceIn(0f, 1f) }
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Поиск трека или артиста…",
                            color = Color.White.copy(alpha = 0.45f),
                            fontSize = 14.sp,
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(accentColor),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Закрыть поиск",
                    tint = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier
                        .size(20.dp)
                        .pointerInput(Unit) {
                            detectTapGestures {
                                onQueryChange("")
                                onExpandedChange(false)
                            }
                        }
                )
            }
        }
    }
}

/**
 * Элемент результата поиска со всплытием по дуге и stagger 30 мс (часть №18).
 */
@Composable
fun StaggeredSearchResultCard(
    track: Track,
    index: Int,
    backdrop: Backdrop,
    accentColor: Color,
    onClick: () -> Unit
) {
    val timeScale = LocalMotionTimeScale.current
    val appear = remember(track.id) { Animatable(0f) }
    val touch = rememberLiquidTouchState()

    LaunchedEffect(track.id, timeScale) {
        delay(Motion.staggerDelayMs(index.coerceAtMost(10), timeScale))
        appear.animateTo(1f, Motion.snappyFloat(timeScale), initialVelocity = 2.0f)
    }

    val shape = remember { glassRoundedShape(18.dp) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = appear.value
                val arc = Motion.arcPoint(Offset(18f, 34f), Offset.Zero, -18f, p)
                translationX = arc.x
                translationY = arc.y
                val s = (0.82f + 0.18f * p).coerceAtLeast(0.01f)
                scaleX = s
                scaleY = s
                alpha = (p * 1.25f).coerceIn(0f, 1f)
            }
            .liquidTouchInteraction(touchState = touch, onClick = onClick)
            .liquidGlass(
                backdrop = backdrop,
                shape = { shape },
                touchState = touch,
                refractionHeight = 10.dp,
                refractionAmount = 18.dp,
                blurRadius = 1.0.dp
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(glassRoundedShape(10.dp))
                .background(Brush.linearGradient(track.palette.ifEmpty { Track.DefaultPalette }))
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(track.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(track.artist, color = Color.White.copy(alpha = 0.62f), fontSize = 12.sp, maxLines = 1)
        }
        Text(
            text = formatShortDuration(track.durationMs),
            color = accentColor.copy(alpha = 0.9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
