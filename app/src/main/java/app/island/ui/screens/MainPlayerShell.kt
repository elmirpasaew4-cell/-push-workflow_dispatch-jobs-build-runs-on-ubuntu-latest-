package app.island.ui.screens

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import app.island.glass.LocalGyroLight
import app.island.glass.glassRoundedShape
import app.island.glass.liquidGlass
import app.island.glass.rememberLiquidTouchState
import app.island.media.LiquidPlayerController
import app.island.media.Track
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import app.island.ui.components.ArtworkCardVisual
import app.island.ui.components.FluidAlbumBackground
import app.island.ui.components.InteractiveArtworkDeck
import app.island.ui.components.LetterSpringText
import app.island.ui.components.LiquidBottomSheet
import app.island.ui.components.LiquidDropMenu
import app.island.ui.components.LiquidEmptyErrorCard
import app.island.ui.components.LiquidEqualizerPanel
import app.island.ui.components.LiquidGlassButton
import app.island.ui.components.LiquidHeartButton
import app.island.ui.components.LiquidLongPressDropletRow
import app.island.ui.components.LiquidMenuItem
import app.island.ui.components.LiquidMorphSearchBar
import app.island.ui.components.LiquidOrbitLoader
import app.island.ui.components.LiquidPlaylist
import app.island.ui.components.LiquidRepeatButton
import app.island.ui.components.LiquidSeekBar
import app.island.ui.components.LiquidSheetDetent
import app.island.ui.components.LiquidShuffleButton
import app.island.ui.components.LiquidSplashChoreography
import app.island.ui.components.LiquidTabBar
import app.island.ui.components.LiquidTabItem
import app.island.ui.components.LiquidVolumeCapsule
import app.island.ui.components.MorphingPlayPauseButton
import app.island.ui.components.StaggeredLiquidEntrance
import app.island.ui.components.StaggeredSearchResultCard
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.launch
import kotlin.math.abs

private enum class ActiveSheetType {
    NONE,
    QUEUE,
    EQUALIZER
}

/**
 * Главная оболочка плеера Island Liquid Glass:
 * объединяет живой басовый AGSL-фон (№21) + Backdrop-слой, капельный запуск (№1),
 * SharedTransitionLayout + интерактивный перехватываемый морфинг Мини-плеер ↔ Полный экран (№10),
 * все 21+ анимаций в реальной работе и доступ к экрану-тестеру.
 */
@Composable
fun MainPlayerShell(
    controller: LiquidPlayerController,
    onRequestPermissions: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    var motionTimeScale by remember { mutableFloatStateOf(1f) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Плейлист, 1 = Остров, 2 = Тестер
    var isFullPlayer by remember { mutableStateOf(false) }
    var searchExpanded by remember { mutableStateOf(false) }
    var topMenuExpanded by remember { mutableStateOf(false) }
    var playerMenuExpanded by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf(ActiveSheetType.NONE) }
    var sheetDetent by remember { mutableStateOf(LiquidSheetDetent.COLLAPSED) }

    var splashKey by remember { mutableIntStateOf(1) }
    var uiRevealed by remember { mutableStateOf(false) }
    var errorWobbleKey by remember { mutableIntStateOf(0) }

    // Непрерывный прогресс жеста для №10 (Мини-плеер ↔ Полный экран): 0 = мини, 1 = полный экран
    val expandProgress = remember { Animatable(0f) }

    val currentTrack = controller.currentTrack
    val palette = currentTrack?.palette ?: Track.DefaultPalette
    val accent = palette.getOrElse(0) { Color(0xFF38BDF8) }
    val secondary = palette.getOrElse(2) { Color(0xFFF472B6) }

    CompositionLocalProvider(LocalMotionTimeScale provides motionTimeScale) {
        val screenBackdrop = rememberLayerBackdrop()

        LaunchedEffect(isFullPlayer, motionTimeScale) {
            expandProgress.animateTo(
                if (isFullPlayer) 1f else 0f,
                Motion.fluidFloat(motionTimeScale)
            )
        }

        Box(modifier = Modifier.fillMaxSize()) {
            // Слой-источник Backdrop: текучий басовый фон (№21) + тонкие оптические полосы для богатой рефракции
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(screenBackdrop)
            ) {
                FluidAlbumBackground(
                    palette = palette,
                    bassEnergyProvider = { controller.bassEnergy },
                    beatPulseProvider = { controller.beatPulse }
                )
                // Деликатные световые нити на фоне, чтобы линза Backdrop красиво их преломляла
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = size.height / 7f
                    for (i in 1..6) {
                        val y = step * i
                        drawLine(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    accent.copy(alpha = 0.14f),
                                    secondary.copy(alpha = 0.12f),
                                    Color.Transparent
                                )
                            ),
                            start = Offset(0f, y),
                            end = Offset(size.width, y + 36f),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }
            }

            // Главная область с SharedTransitionLayout (№10: Мини-плеер ↔ Полный экран)
            SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                val p = expandProgress.value.coerceIn(0f, 1f)

                // Задний экран (Библиотека / Остров / Тестер): уходит в глубину при раскрытии полного плеера!
                val bgCorner = (p * 34f).dp
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val depthScale = lerp(1f, 0.91f, p)
                            scaleX = depthScale
                            scaleY = depthScale
                            translationY = -p * 18f
                            alpha = lerp(1f, 0.52f, p)
                            clip = p > 0.01f
                            shape = glassRoundedShape(bgCorner)
                        }
                        .statusBarsPadding()
                ) {
                    // Верхняя шапка с каскадным появлением (№1 stagger 30 мс)
                    StaggeredLiquidEntrance(visible = uiRevealed, index = 0, arcSide = -1f) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (!searchExpanded) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = when (selectedTab) {
                                            0 -> "Island Player"
                                            1 -> "Системный Остров"
                                            else -> "Лаборатория (21+)"
                                        },
                                        color = Color.White,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = when (selectedTab) {
                                            0 -> "${controller.tracks.size} треков • Media3 Liquid Glass"
                                            1 -> "Accessibility Overlay & DSP"
                                            else -> "Отдельный тест каждой анимации"
                                        },
                                        color = Color.White.copy(alpha = 0.62f),
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            if (selectedTab == 0) {
                                Box(
                                    modifier = Modifier.weight(if (searchExpanded) 1f else 0.30f),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    LiquidMorphSearchBar(
                                        expanded = searchExpanded,
                                        query = controller.searchQuery,
                                        onQueryChange = { controller.searchQuery = it },
                                        onExpandedChange = { searchExpanded = it },
                                        backdrop = screenBackdrop,
                                        accentColor = accent
                                    )
                                }
                            }

                            LiquidGlassButton(
                                backdrop = screenBackdrop,
                                onClick = { topMenuExpanded = !topMenuExpanded },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Меню",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }

                    // Контент выбранной вкладки
                    StaggeredLiquidEntrance(
                        visible = uiRevealed,
                        index = 2,
                        arcSide = 1f,
                        modifier = Modifier.weight(1f)
                    ) {
                        when (selectedTab) {
                            0 -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 16.dp)
                                ) {
                                    when {
                                        controller.isLoading -> {
                                            Column(
                                                modifier = Modifier.align(Alignment.Center),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                LiquidOrbitLoader(
                                                    accentColor = accent,
                                                    secondaryColor = secondary,
                                                    size = 124.dp
                                                )
                                                Text(
                                                    text = "Синтез и подготовка медиатеки…",
                                                    color = Color.White.copy(alpha = 0.72f),
                                                    fontSize = 13.sp
                                                )
                                            }
                                        }

                                        controller.errorMessage != null -> {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .align(Alignment.Center)
                                            ) {
                                                LiquidEmptyErrorCard(
                                                    title = "Ошибка воспроизведения",
                                                    subtitle = controller.errorMessage ?: "",
                                                    actionLabel = "Восстановить",
                                                    onAction = { controller.clearErrorAndReload() },
                                                    wobbleTriggerKey = errorWobbleKey,
                                                    backdrop = screenBackdrop,
                                                    accentColor = accent
                                                )
                                            }
                                        }

                                        searchExpanded && controller.searchQuery.isNotBlank() -> {
                                            val matches = controller.filteredTracks
                                            if (matches.isEmpty()) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .align(Alignment.Center)
                                                ) {
                                                    LiquidEmptyErrorCard(
                                                        title = "Ничего не найдено",
                                                        subtitle = "По запросу «${controller.searchQuery}» треков нет. Попробуйте другой запрос.",
                                                        actionLabel = "Сбросить поиск",
                                                        onAction = {
                                                            controller.searchQuery = ""
                                                            searchExpanded = false
                                                        },
                                                        wobbleTriggerKey = controller.searchQuery.length,
                                                        backdrop = screenBackdrop,
                                                        accentColor = accent
                                                    )
                                                }
                                            } else {
                                                LazyColumn(
                                                    contentPadding = PaddingValues(bottom = 180.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    itemsIndexed(matches, key = { _, t -> t.id }) { idx, track ->
                                                        StaggeredSearchResultCard(
                                                            track = track,
                                                            index = idx,
                                                            backdrop = screenBackdrop,
                                                            accentColor = accent,
                                                            onClick = {
                                                                controller.playTrackById(track.id)
                                                                searchExpanded = false
                                                                controller.searchQuery = ""
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        else -> {
                                            LiquidPlaylist(
                                                tracks = controller.tracks,
                                                selectedTrackId = currentTrack?.id,
                                                likedIds = controller.likedIds,
                                                backdrop = screenBackdrop,
                                                accentColor = accent,
                                                onSelectTrack = { controller.playTrackById(it.id) },
                                                onToggleLike = { controller.toggleLike(it.id) },
                                                onQueueNext = { controller.queueNext(it.id) },
                                                onRemoveTrack = { controller.removeTrack(it.id) },
                                                onMoveTrack = { from, to -> controller.moveTrack(from, to) }
                                            )
                                        }
                                    }
                                }
                            }

                            1 -> IslandSystemScreen(
                                controller = controller,
                                backdrop = screenBackdrop,
                                accentColor = accent,
                                secondaryColor = secondary,
                                onRequestPermissions = onRequestPermissions
                            )

                            else -> AnimationTesterScreen(
                                controller = controller,
                                backdrop = screenBackdrop,
                                accentColor = accent,
                                secondaryColor = secondary,
                                timeScale = motionTimeScale,
                                onTimeScaleChange = { motionTimeScale = it },
                                onReplayAppSplash = {
                                    uiRevealed = false
                                    splashKey++
                                }
                            )
                        }
                    }
                }

                // №11 Выпадающее стеклянное меню верхней шапки с AGSL smin-перемычкой
                if (topMenuExpanded) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(30f)
                            .pointerInput(Unit) {
                                detectTapGestures { topMenuExpanded = false }
                            }
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 58.dp, end = 16.dp)
                        .zIndex(31f)
                ) {
                    LiquidDropMenu(
                        expanded = topMenuExpanded,
                        backdrop = screenBackdrop,
                        accentColor = accent,
                        onDismiss = { topMenuExpanded = false },
                        items = listOf(
                            LiquidMenuItem("scan", "Сканировать музыку", Icons.Rounded.FolderOpen, accent) {
                                onRequestPermissions()
                                controller.rescanDeviceAudio()
                            },
                            LiquidMenuItem("eq", "Жидкий эквалайзер", Icons.Rounded.GraphicEq, secondary) {
                                activeSheet = ActiveSheetType.EQUALIZER
                                sheetDetent = LiquidSheetDetent.HALF
                            },
                            LiquidMenuItem("island", "Настройки Острова", Icons.Rounded.AccessibilityNew, Color(0xFF34D399)) {
                                selectedTab = 1
                            },
                            LiquidMenuItem("splash", "Повторить запуск (№1)", Icons.Rounded.AutoAwesome, Color(0xFFFBBF24)) {
                                uiRevealed = false
                                splashKey++
                            },
                            LiquidMenuItem("err", "Тест экрана ошибки (№20)", Icons.Rounded.ErrorOutline, Color(0xFFFF6B6B)) {
                                selectedTab = 0
                                errorWobbleKey++
                                controller.triggerSimulatedError()
                            }
                        )
                    )
                }

                // Нижняя стеклянная панель вкладок (№17) — уезжает вниз, когда раскрыт полный экран плеера
                StaggeredLiquidEntrance(
                    visible = uiRevealed,
                    index = 4,
                    arcSide = 0f,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .graphicsLayer {
                            translationY = p * 220f
                            alpha = (1f - p * 1.4f).coerceIn(0f, 1f)
                        }
                        .zIndex(10f)
                ) {
                    LiquidTabBar(
                        tabs = remember {
                            listOf(
                                LiquidTabItem("Медиатека", Icons.Rounded.LibraryMusic),
                                LiquidTabItem("Остров", Icons.Rounded.AccessibilityNew),
                                LiquidTabItem("Тестер 21+", Icons.Rounded.Science)
                            )
                        },
                        selectedIndex = selectedTab,
                        onSelect = { selectedTab = it },
                        backdrop = screenBackdrop,
                        accentColor = accent
                    )
                }

                // №10: Мини-плеер ↔ Полный экран (SharedTransitionLayout + перехватываемый жест с передачей скорости)
                if (currentTrack != null) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(20f)
                    ) {
                        val screenH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                        AnimatedContent(
                            targetState = isFullPlayer,
                            transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                            label = "MiniToFullPlayerMorph"
                        ) { full ->
                            if (!full) {
                                // Компактный стеклянный мини-плеер над доком вкладок
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .navigationBarsPadding()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 78.dp),
                                    contentAlignment = Alignment.BottomCenter
                                ) {
                                    StaggeredLiquidEntrance(visible = uiRevealed, index = 3, arcSide = -1f) {
                                        MiniPlayerLiquidBar(
                                            track = currentTrack,
                                            isPlaying = controller.isPlaying,
                                            progress = (controller.positionMs.toFloat() / controller.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f),
                                            backdrop = screenBackdrop,
                                            accentColor = accent,
                                            sharedScope = this@SharedTransitionLayout,
                                            animatedVisibilityScope = this@AnimatedContent,
                                            expandProgress = expandProgress,
                                            screenHeightPx = screenH,
                                            onExpand = { isFullPlayer = true },
                                            onTogglePlay = controller::togglePlayPause,
                                            onNext = controller::nextTrack
                                        )
                                    }
                                }
                            } else {
                                // Полноэкранный жидкий плеер
                                FullScreenLiquidPlayer(
                                    controller = controller,
                                    track = currentTrack,
                                    backdrop = screenBackdrop,
                                    accentColor = accent,
                                    secondaryColor = secondary,
                                    sharedScope = this@SharedTransitionLayout,
                                    animatedVisibilityScope = this@AnimatedContent,
                                    expandProgress = expandProgress,
                                    screenHeightPx = screenH,
                                    menuExpanded = playerMenuExpanded,
                                    onMenuExpandedChange = { playerMenuExpanded = it },
                                    onCollapse = { isFullPlayer = false },
                                    onOpenQueue = {
                                        activeSheet = ActiveSheetType.QUEUE
                                        sheetDetent = LiquidSheetDetent.HALF
                                    },
                                    onOpenEqualizer = {
                                        activeSheet = ActiveSheetType.EQUALIZER
                                        sheetDetent = LiquidSheetDetent.HALF
                                    },
                                    onOpenIsland = {
                                        isFullPlayer = false
                                        selectedTab = 1
                                    },
                                    onReplaySplash = {
                                        isFullPlayer = false
                                        uiRevealed = false
                                        splashKey++
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // №12 Стеклянные шторки (Очередь и Эквалайзер) поверх плеера
            if (activeSheet != ActiveSheetType.NONE) {
                LiquidBottomSheet(
                    detent = sheetDetent,
                    onDetentChange = { next ->
                        sheetDetent = next
                        if (next == LiquidSheetDetent.COLLAPSED) {
                            activeSheet = ActiveSheetType.NONE
                        }
                    },
                    backdrop = screenBackdrop,
                    title = if (activeSheet == ActiveSheetType.QUEUE) "Очередь воспроизведения" else "Жидкий эквалайзер",
                    modifier = Modifier.zIndex(40f)
                ) {
                    if (activeSheet == ActiveSheetType.QUEUE) {
                        LiquidPlaylist(
                            tracks = controller.tracks,
                            selectedTrackId = currentTrack?.id,
                            likedIds = controller.likedIds,
                            backdrop = screenBackdrop,
                            accentColor = accent,
                            onSelectTrack = { controller.playTrackById(it.id) },
                            onToggleLike = { controller.toggleLike(it.id) },
                            onQueueNext = { controller.queueNext(it.id) },
                            onRemoveTrack = { controller.removeTrack(it.id) },
                            onMoveTrack = { f, t -> controller.moveTrack(f, t) },
                            contentPadding = PaddingValues(bottom = 48.dp)
                        )
                    } else {
                        LiquidEqualizerPanel(
                            bands = controller.eqBands,
                            activePreset = controller.activeEqPreset,
                            onBandChange = controller::updateEqBand,
                            onSelectPreset = controller::applyEqPreset,
                            backdrop = screenBackdrop,
                            accentColor = accent,
                            secondaryColor = secondary
                        )
                    }
                }
            }

            // №1: Капельная хореография запуска поверх экрана
            LiquidSplashChoreography(
                triggerKey = splashKey,
                accentColor = accent,
                secondaryColor = secondary,
                onRevealUi = { uiRevealed = true },
                modifier = Modifier.zIndex(50f)
            )
        }
    }
}

@Composable
private fun MiniPlayerLiquidBar(
    track: Track,
    isPlaying: Boolean,
    progress: Float,
    backdrop: Backdrop,
    accentColor: Color,
    sharedScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    expandProgress: Animatable<Float, *>,
    screenHeightPx: Float,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val timeScale = LocalMotionTimeScale.current
    val view = LocalView.current
    val touch = rememberLiquidTouchState()

    val containerShape = remember { glassRoundedShape(26.dp) }

    with(sharedScope) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "player_glass_container"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    enter = EnterTransition.None,
                    exit = ExitTransition.None,
                    boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                )
                .graphicsLayer {
                    val p = expandProgress.value.coerceIn(0f, 1f)
                    translationY = -p * screenHeightPx * 0.28f
                    val s = 1f + p * 0.06f
                    scaleX = s
                    scaleY = s
                }
                .pointerInput(timeScale) {
                    val tracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            tracker.resetTracking()
                            scope.launch { expandProgress.stop() }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val delta = -dragAmount / (screenHeightPx * 0.55f)
                            scope.launch {
                                expandProgress.snapTo((expandProgress.value + delta).coerceIn(0f, 1f))
                            }
                        },
                        onDragCancel = {
                            scope.launch { expandProgress.animateTo(0f, Motion.fluidFloat(timeScale)) }
                        },
                        onDragEnd = {
                            val vy = tracker.calculateVelocity().y
                            val normVel = -vy / (screenHeightPx * 0.55f)
                            if (expandProgress.value > 0.22f || normVel > 1.1f) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onExpand()
                            } else {
                                scope.launch {
                                    expandProgress.animateTo(0f, Motion.bouncyFloat(timeScale), initialVelocity = normVel)
                                }
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onExpand()
                    }
                }
                .liquidGlass(
                    backdrop = backdrop,
                    shape = { containerShape },
                    touchState = touch,
                    refractionHeight = 12.dp,
                    refractionAmount = 24.dp,
                    blurRadius = 1.3.dp,
                    shadowRadius = 22.dp,
                    shadowAlpha = 0.32f
                )
                .clip(containerShape)
        ) {
            // Тонкая светящаяся полоска прогресса внизу мини-плеера
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(progress.coerceIn(0.01f, 1f))
                    .height(2.5.dp)
                    .background(
                        Brush.horizontalGradient(listOf(accentColor, Color.White.copy(alpha = 0.9f)))
                    )
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ArtworkCardVisual(
                    track = track,
                    backdrop = backdrop,
                    cornerRadius = 14.dp,
                    modifier = Modifier
                        .size(46.dp)
                        .sharedElement(
                            sharedContentState = rememberSharedContentState(key = "player_artwork"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                        )
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .sharedBounds(
                            sharedContentState = rememberSharedContentState(key = "player_titles"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            enter = EnterTransition.None,
                            exit = ExitTransition.None,
                            boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                        )
                ) {
                    Text(
                        text = track.title,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                MorphingPlayPauseButton(
                    isPlaying = isPlaying,
                    onToggle = onTogglePlay,
                    backdrop = backdrop,
                    size = 44.dp,
                    accentColor = accentColor,
                    modifier = Modifier.sharedElement(
                        sharedContentState = rememberSharedContentState(key = "player_play_btn"),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                    )
                )

                LiquidGlassButton(
                    backdrop = backdrop,
                    onClick = onNext,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Следующий",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FullScreenLiquidPlayer(
    controller: LiquidPlayerController,
    track: Track,
    backdrop: Backdrop,
    accentColor: Color,
    secondaryColor: Color,
    sharedScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    expandProgress: Animatable<Float, *>,
    screenHeightPx: Float,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onCollapse: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenIsland: () -> Unit,
    onReplaySplash: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val timeScale = LocalMotionTimeScale.current
    val view = LocalView.current

    val p = expandProgress.value.coerceIn(0f, 1f)
    val dynamicCorner = lerp(34f, 0f, p).dp
    val containerShape = glassRoundedShape(dynamicCorner)

    with(sharedScope) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "player_glass_container"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    enter = EnterTransition.None,
                    exit = ExitTransition.None,
                    boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                )
                .graphicsLayer {
                    val dragDown = (1f - p).coerceAtLeast(0f)
                    translationY = dragDown * screenHeightPx * 0.42f
                    val s = lerp(0.92f, 1f, p)
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    clip = dynamicCorner > 0.5.dp
                    shape = containerShape
                }
                .liquidGlass(
                    backdrop = backdrop,
                    shape = { containerShape },
                    refractionHeight = 14.dp,
                    refractionAmount = 20.dp,
                    blurRadius = 1.6.dp,
                    shadowRadius = 24.dp,
                    shadowAlpha = 0.36f
                )
                .pointerInput(timeScale) {
                    val tracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            tracker.resetTracking()
                            scope.launch { expandProgress.stop() }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val delta = -dragAmount / (screenHeightPx * 0.65f)
                            scope.launch {
                                expandProgress.snapTo((expandProgress.value + delta).coerceIn(0f, 1.08f))
                            }
                        },
                        onDragCancel = {
                            scope.launch { expandProgress.animateTo(1f, Motion.fluidFloat(timeScale)) }
                        },
                        onDragEnd = {
                            val vy = tracker.calculateVelocity().y
                            val normVel = -vy / (screenHeightPx * 0.65f)
                            if (expandProgress.value < 0.72f || vy > 1100f) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onCollapse()
                            } else {
                                scope.launch {
                                    expandProgress.animateTo(1f, Motion.bouncyFloat(timeScale), initialVelocity = normVel)
                                }
                            }
                        }
                    )
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 22.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Верхняя панель полного плеера
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiquidGlassButton(
                        backdrop = backdrop,
                        onClick = onCollapse,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Свернуть", tint = Color.White, modifier = Modifier.size(24.dp))
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (track.isLocalDeviceFile) "ПАМЯТЬ УСТРОЙСТВА" else "LIQUID STUDIO SYNTH",
                            color = accentColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        )
                        Text(
                            text = track.album,
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }

                    LiquidGlassButton(
                        backdrop = backdrop,
                        onClick = { onMenuExpandedChange(!menuExpanded) },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.MoreVert, "Меню", tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                }

                // №6 + №7: 3D-обложка с жестом смены трека, дыханием и глубиной паузы
                InteractiveArtworkDeck(
                    track = track,
                    isPlaying = controller.isPlaying,
                    bassEnergyProvider = { controller.bassEnergy },
                    backdrop = backdrop,
                    onSwipeNext = controller::nextTrack,
                    onSwipePrevious = controller::previousTrack,
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .sharedElement(
                            sharedContentState = rememberSharedContentState(key = "player_artwork"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                        )
                )

                // №6 (побуквенный текст) + №15 (сердце с морфингом и smin-каплями)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .sharedBounds(
                            sharedContentState = rememberSharedContentState(key = "player_titles"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            enter = EnterTransition.None,
                            exit = ExitTransition.None,
                            boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        LetterSpringText(
                            text = track.title,
                            direction = controller.trackChangeDirection,
                            style = TextStyle(fontSize = 23.sp, fontWeight = FontWeight.ExtraBold),
                            color = Color.White,
                            maxChars = 22
                        )
                        Spacer(Modifier.height(2.dp))
                        LetterSpringText(
                            text = track.artist,
                            direction = controller.trackChangeDirection,
                            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            color = Color.White.copy(alpha = 0.72f),
                            maxChars = 28
                        )
                    }

                    LiquidHeartButton(
                        isLiked = controller.isLiked(track.id),
                        onToggle = { controller.toggleLike(track.id) },
                        backdrop = backdrop,
                        size = 52.dp
                    )
                }

                // №8: Линза-перемотка с увеличенной дорожкой под ней и перекатывающимися цифрами
                LiquidSeekBar(
                    positionMs = controller.positionMs,
                    durationMs = controller.durationMs,
                    onSeek = controller::seekTo,
                    backdrop = backdrop,
                    accentColor = accentColor
                )

                // №4 (долгое нажатие раздвигает соседей) + №5 (Play/Pause морф) + №16 (Shuffle/Repeat)
                LiquidLongPressDropletRow(
                    itemCount = 5,
                    backdrop = backdrop,
                    spacing = 12.dp
                ) { idx, _, onLongChange ->
                    when (idx) {
                        0 -> LiquidShuffleButton(
                            enabled = controller.shuffleEnabled,
                            onToggle = controller::toggleShuffle,
                            backdrop = backdrop,
                            accentColor = accentColor,
                            size = 46.dp
                        )

                        1 -> LiquidGlassButton(
                            backdrop = backdrop,
                            onClick = controller::previousTrack,
                            onLongPressChange = onLongChange,
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, "Назад", tint = Color.White, modifier = Modifier.size(28.dp))
                        }

                        2 -> MorphingPlayPauseButton(
                            isPlaying = controller.isPlaying,
                            onToggle = controller::togglePlayPause,
                            backdrop = backdrop,
                            size = 74.dp,
                            accentColor = accentColor,
                            modifier = Modifier.sharedElement(
                                sharedContentState = rememberSharedContentState(key = "player_play_btn"),
                                animatedVisibilityScope = animatedVisibilityScope,
                                boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                            )
                        )

                        3 -> LiquidGlassButton(
                            backdrop = backdrop,
                            onClick = controller::nextTrack,
                            onLongPressChange = onLongChange,
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(Icons.Rounded.SkipNext, "Вперёд", tint = Color.White, modifier = Modifier.size(28.dp))
                        }

                        else -> LiquidRepeatButton(
                            mode = controller.repeatMode,
                            onCycle = controller::cycleRepeatMode,
                            backdrop = backdrop,
                            accentColor = accentColor,
                            size = 46.dp
                        )
                    }
                }

                // №9: Капсула громкости с живой AGSL-волной и растяжением краёв
                LiquidVolumeCapsule(
                    volume = controller.volumeFraction,
                    onVolumeChange = controller::setVolume,
                    backdrop = backdrop,
                    accentColor = accentColor,
                    secondaryColor = secondaryColor
                )

                // Нижние быстрые капсулы шторок (№12)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LiquidGlassButton(
                        backdrop = backdrop,
                        onClick = onOpenQueue,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.QueueMusic, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Text("Очередь", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    LiquidGlassButton(
                        backdrop = backdrop,
                        onClick = onOpenEqualizer,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.GraphicEq, null, tint = accentColor, modifier = Modifier.size(18.dp))
                            Text("Эквалайзер", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    LiquidGlassButton(
                        backdrop = backdrop,
                        onClick = onOpenIsland,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.AccessibilityNew, null, tint = Color(0xFF34D399), modifier = Modifier.size(18.dp))
                            Text("Остров", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // №11 Меню внутри полного плеера
            if (menuExpanded) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures { onMenuExpandedChange(false) } }
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 56.dp, end = 20.dp)
            ) {
                LiquidDropMenu(
                    expanded = menuExpanded,
                    backdrop = backdrop,
                    accentColor = accentColor,
                    onDismiss = { onMenuExpandedChange(false) },
                    items = listOf(
                        LiquidMenuItem("q", "Открыть шторку очереди", Icons.Rounded.QueueMusic, accentColor, onOpenQueue),
                        LiquidMenuItem("eq", "Жидкий эквалайзер", Icons.Rounded.GraphicEq, secondaryColor, onOpenEqualizer),
                        LiquidMenuItem("isl", "Системный Остров", Icons.Rounded.AccessibilityNew, Color(0xFF34D399), onOpenIsland),
                        LiquidMenuItem("rep", "Повторить запуск капель", Icons.Rounded.Replay, Color(0xFFFBBF24), onReplaySplash)
                    )
                )
            }
        }
    }
}
