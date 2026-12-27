package app.island.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.island.glass.LocalGyroLight
import app.island.glass.glassRoundedShape
import app.island.glass.liquidGlass
import app.island.glass.rememberLiquidTouchState
import app.island.media.LiquidPlayerController
import app.island.media.RepeatModeState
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
import app.island.ui.components.LiquidSwitch
import app.island.ui.components.LiquidTabBar
import app.island.ui.components.LiquidTabItem
import app.island.ui.components.LiquidVolumeCapsule
import app.island.ui.components.MorphingPlayPauseButton
import app.island.ui.components.StaggeredSearchResultCard
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Экран-тестер (Шаг 2 из порядка выполнения):
 * Каждую из 21+ анимаций (№1–№21 + №22 Остров + №23 Эквалайзер) можно запустить,
 * потянуть, перехватить и проверить отдельно, с живым FPS, симулятором гироскопа
 * и физическим замедлением времени (1.0x / 0.5x / 0.25x).
 */
@Composable
fun AnimationTesterScreen(
    controller: LiquidPlayerController,
    backdrop: Backdrop,
    accentColor: Color,
    secondaryColor: Color,
    timeScale: Float,
    onTimeScaleChange: (Float) -> Unit,
    onReplayAppSplash: () -> Unit,
    modifier: Modifier = Modifier
) {
    val gyro = LocalGyroLight.current
    val scope = rememberCoroutineScope()

    // Живой счётчик FPS
    var fps by remember { mutableIntStateOf(60) }
    LaunchedEffect(Unit) {
        var frames = 0
        var windowStart = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (windowStart == 0L) windowStart = now
                frames++
                val dtNs = now - windowStart
                if (dtNs >= 500_000_000L) {
                    fps = ((frames * 1_000_000_000L) / dtNs).toInt().coerceIn(1, 240)
                    frames = 0
                    windowStart = now
                }
            }
        }
    }

    // Изолированные состояния для каждой из 23 карточек тестера
    var splashDemoKey by remember { mutableIntStateOf(0) }
    val touchDemoState = rememberLiquidTouchState()
    val releaseDemoState = rememberLiquidTouchState()
    var longPressDemoIdx by remember { mutableIntStateOf(-1) }
    var playMorphDemo by remember { mutableStateOf(false) }
    var trackDeckIdx by remember { mutableIntStateOf(0) }
    var trackDeckDir by remember { mutableIntStateOf(1) }
    var breathePlayingDemo by remember { mutableStateOf(true) }
    var seekPosDemo by remember { mutableStateOf(42_000L) }
    var volumeDemo by remember { mutableFloatStateOf(0.64f) }
    var miniFullDemo by remember { mutableStateOf(false) }
    var menuDemoOpen by remember { mutableStateOf(false) }
    var sheetDemoDetent by remember { mutableStateOf(LiquidSheetDetent.COLLAPSED) }
    val demoPlaylistTracks = remember(controller.tracks.size) {
        mutableStateListOf<app.island.media.Track>().apply {
            addAll(controller.tracks.take(5))
        }
    }
    var demoPlaylistSelected by remember { mutableStateOf(demoPlaylistTracks.firstOrNull()?.id) }
    var demoLiked by remember { mutableStateOf(false) }
    var demoShuffle by remember { mutableStateOf(false) }
    var demoRepeat by remember { mutableStateOf(RepeatModeState.ALL) }
    var demoSwitch by remember { mutableStateOf(true) }
    var demoTab by remember { mutableIntStateOf(0) }
    var demoSearchExpanded by remember { mutableStateOf(false) }
    var demoSearchQuery by remember { mutableStateOf("") }
    var demoErrorWobble by remember { mutableIntStateOf(0) }
    var demoBgBass by remember { mutableFloatStateOf(0.45f) }
    var demoIslandOpen by remember { mutableStateOf(false) }
    val demoEqBands = remember { mutableStateListOf(0.55f, 0.72f, 0.44f, 0.68f, 0.80f) }
    var demoEqPreset by remember { mutableIntStateOf(0) }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 195.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Панель управления лабораторией: FPS + Slow-Mo + Симулятор гироскопа
            item {
                val shape = remember { glassRoundedShape(26.dp) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(
                            backdrop = backdrop,
                            shape = { shape },
                            refractionHeight = 14.dp,
                            refractionAmount = 24.dp,
                            blurRadius = 1.2.dp
                        )
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Лаборатория пружин • 23 теста",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$fps FPS",
                            color = if (fps >= 55) Color(0xFF34D399) else Color(0xFFFBBF24),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    // Переключатель скорости физики (сохраняет dampingRatio!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(1.0f to "1.0x", 0.5f to "0.5x Slow", 0.25f to "0.25x Ultra").forEach { (sc, lbl) ->
                            val active = kotlin.math.abs(timeScale - sc) < 0.02f
                            LiquidGlassButton(
                                backdrop = backdrop,
                                onClick = { onTimeScaleChange(sc) },
                                tint = if (active) accentColor.copy(alpha = 0.24f) else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                            ) {
                                Text(lbl, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    // Интерактивная площадка симуляции гироскопа (покрутите свет по стеклу!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(Capsule())
                                .background(Color.White.copy(alpha = 0.09f))
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { gyro.overrideEnabled = true },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            val nx = ((change.position.x / size.width) * 2f - 1f).coerceIn(-1f, 1f)
                                            val ny = ((change.position.y / size.height) * 2f - 1f).coerceIn(-1f, 1f)
                                            gyro.overrideTiltX = nx
                                            gyro.overrideTiltY = ny
                                        }
                                    )
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = size.width * 0.5f
                                val cy = size.height * 0.5f
                                drawCircle(Color.White.copy(alpha = 0.25f), radius = size.minDimension * 0.44f, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                                val dot = Offset(
                                    cx + gyro.tiltX * size.width * 0.34f,
                                    cy + gyro.tiltY * size.height * 0.34f
                                )
                                drawCircle(accentColor, radius = 7.dp.toPx(), center = dot)
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Симулятор бликов гироскопа",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Тяните точку или наклоняйте телефон (${gyro.lightAngleDeg.toInt()}°). Авто-датчик: ${if (!gyro.overrideEnabled) "ВКЛ" else "РУЧН"}",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 11.sp
                            )
                        }
                        LiquidGlassButton(
                            backdrop = backdrop,
                            onClick = { gyro.overrideEnabled = !gyro.overrideEnabled },
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text(
                                text = if (gyro.overrideEnabled) "Датчик" else "Ручн",
                                color = Color.White,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 10.dp)
                            )
                        }
                    }
                }
            }

            // №1 Запуск
            item {
                TesterCard(
                    number = "№1",
                    title = "Запуск: слияние капель (smin) и раскрытие",
                    preset = "Fluid 260/0.82 • Bouncy 300/0.55 • Stagger 30 мс",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Запустить",
                    onAction = { splashDemoKey++ }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                            .clip(glassRoundedShape(18.dp))
                            .background(Color.Black.copy(alpha = 0.24f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (splashDemoKey > 0) {
                            LiquidSplashChoreography(
                                triggerKey = splashDemoKey,
                                accentColor = accentColor,
                                secondaryColor = secondaryColor,
                                onRevealUi = {}
                            )
                        }
                        LiquidGlassButton(
                            backdrop = backdrop,
                            onClick = onReplayAppSplash,
                            modifier = Modifier.height(38.dp)
                        ) {
                            Text(
                                "Весь экран запуска",
                                color = Color.White,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        }
                    }
                }
            }

            // №2 Касание
            item {
                TesterCard(
                    number = "№2",
                    title = "Касание: 0.92, вмятина AGSL, волна, блик",
                    preset = "Press 900/0.6",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Тест тапа",
                    onAction = { touchDemoState.triggerTestTap() }
                ) {
                    LiquidGlassButton(
                        backdrop = backdrop,
                        onClick = {},
                        touchState = touchDemoState,
                        refractionHeight = 16.dp,
                        refractionAmount = 32.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.TouchApp, null, tint = Color.White)
                            Text("Нажмите и проведите пальцем по стеклу", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // №3 Отпускание
            item {
                TesterCard(
                    number = "№3",
                    title = "Отпускание: 1–2 колебания и вибрация",
                    preset = "Bouncy 300/0.55 • Volume-preserving",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Отскок",
                    onAction = { releaseDemoState.triggerTestTap() }
                ) {
                    LiquidGlassButton(
                        backdrop = backdrop,
                        onClick = {},
                        touchState = releaseDemoState,
                        tint = accentColor.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                    ) {
                        Text("Зажмите и резко отпустите", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // №4 Долгое нажатие
            item {
                TesterCard(
                    number = "№4",
                    title = "Долгое нажатие: набухание и раздвижение соседей",
                    preset = "Bouncy 300/0.55 • Snappy 500/0.75",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Надуть центр",
                    onAction = {
                        scope.launch {
                            longPressDemoIdx = 1
                            delay((780 / timeScale.coerceIn(0.2f, 2f)).toLong())
                            longPressDemoIdx = -1
                        }
                    }
                ) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        LiquidLongPressDropletRow(
                            itemCount = 3,
                            backdrop = backdrop,
                            externalPressedIndex = longPressDemoIdx,
                            spacing = 16.dp
                        ) { idx, isSwollen, onLongChange ->
                            val t = rememberLiquidTouchState()
                            LaunchedEffect(isSwollen) {
                                if (isSwollen) t.onLongPressStart() else if (t.isLongPressed) t.onRelease()
                            }
                            LiquidGlassButton(
                                backdrop = backdrop,
                                onClick = {},
                                touchState = t,
                                onLongPressChange = onLongChange,
                                tint = if (idx == 1) accentColor.copy(alpha = 0.16f) else Color.Transparent,
                                modifier = Modifier.size(62.dp)
                            ) {
                                Text("К${idx + 1}", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // №5 Play / Pause
            item {
                TesterCard(
                    number = "№5",
                    title = "Play / Pause: морфинг graphics-shapes + сжатие",
                    preset = "Press 900/0.6 • Bouncy 300/0.55",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Переключить",
                    onAction = { playMorphDemo = !playMorphDemo }
                ) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        MorphingPlayPauseButton(
                            isPlaying = playMorphDemo,
                            onToggle = { playMorphDemo = !playMorphDemo },
                            backdrop = backdrop,
                            accentColor = accentColor,
                            size = 76.dp
                        )
                    }
                }
            }

            // №6 Смена трека + побуквенный текст
            item {
                val deckTracks = controller.tracks
                val activeDemoTrack = deckTracks.getOrNull(trackDeckIdx % deckTracks.size.coerceAtLeast(1))
                TesterCard(
                    number = "№6",
                    title = "Смена трека: 3D-свайп + смена текста по буквам",
                    preset = "Fluid 260/0.82 • Snappy 500/0.75 • 30 мс",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Следующий",
                    onAction = {
                        trackDeckDir = 1
                        if (deckTracks.isNotEmpty()) trackDeckIdx = (trackDeckIdx + 1) % deckTracks.size
                    }
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        InteractiveArtworkDeck(
                            track = activeDemoTrack,
                            isPlaying = true,
                            bassEnergyProvider = { 0.35f },
                            backdrop = backdrop,
                            onSwipeNext = {
                                trackDeckDir = 1
                                if (deckTracks.isNotEmpty()) trackDeckIdx = (trackDeckIdx + 1) % deckTracks.size
                            },
                            onSwipePrevious = {
                                trackDeckDir = -1
                                if (deckTracks.isNotEmpty()) {
                                    trackDeckIdx = if (trackDeckIdx - 1 < 0) deckTracks.lastIndex else trackDeckIdx - 1
                                }
                            },
                            modifier = Modifier.width(176.dp)
                        )
                        if (activeDemoTrack != null) {
                            LetterSpringText(
                                text = activeDemoTrack.title,
                                direction = trackDeckDir,
                                style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                            LetterSpringText(
                                text = activeDemoTrack.artist,
                                direction = trackDeckDir,
                                style = TextStyle(fontSize = 13.sp),
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            }

            // №7 Дыхание и глубина паузы
            item {
                TesterCard(
                    number = "№7",
                    title = "Обложка: уход в глубину на паузе / дыхание при игре",
                    preset = "Heavy 160/0.9 • Fluid 260/0.82",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = if (breathePlayingDemo) "На паузу" else "Играть",
                    onAction = { breathePlayingDemo = !breathePlayingDemo }
                ) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        InteractiveArtworkDeck(
                            track = controller.currentTrack,
                            isPlaying = breathePlayingDemo,
                            bassEnergyProvider = { if (breathePlayingDemo) 0.55f else 0f },
                            backdrop = backdrop,
                            onSwipeNext = {},
                            onSwipePrevious = {},
                            modifier = Modifier.width(156.dp)
                        )
                    }
                }
            }

            // №8 Перемотка + перекатывающиеся цифры
            item {
                TesterCard(
                    number = "№8",
                    title = "Перемотка: линза увеличивает дорожку + цифры",
                    preset = "Press 900/0.6 • Snappy 500/0.75 • Bouncy",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "+15 сек",
                    onAction = { seekPosDemo = (seekPosDemo + 15_000L) % 180_000L }
                ) {
                    LiquidSeekBar(
                        positionMs = seekPosDemo,
                        durationMs = 180_000L,
                        onSeek = { seekPosDemo = it },
                        backdrop = backdrop,
                        accentColor = accentColor
                    )
                }
            }

            // №9 Громкость с AGSL-волной и растяжением краёв
            item {
                TesterCard(
                    number = "№9",
                    title = "Громкость: жидкость с волной и растяжение краёв",
                    preset = "Fluid 260/0.82 • Bouncy • Rubber-band",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Скачок",
                    onAction = { volumeDemo = if (volumeDemo > 0.7f) 0.18f else 0.96f }
                ) {
                    LiquidVolumeCapsule(
                        volume = volumeDemo,
                        onVolumeChange = { volumeDemo = it },
                        backdrop = backdrop,
                        accentColor = accentColor,
                        secondaryColor = secondaryColor
                    )
                }
            }

            // №10 Мини-плеер ↔ полный экран (изолированный SharedTransitionLayout тест)
            item {
                TesterCard(
                    number = "№10",
                    title = "Мини-плеер ↔ полный экран (SharedTransitionLayout)",
                    preset = "Fluid 260/0.82 • Heavy 160/0.9",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = if (miniFullDemo) "Свернуть" else "Раскрыть",
                    onAction = { miniFullDemo = !miniFullDemo }
                ) {
                    SharedTransitionLayout(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (miniFullDemo) 186.dp else 76.dp)
                    ) {
                        AnimatedContent(
                            targetState = miniFullDemo,
                            transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                            label = "TesterMiniFullMorph"
                        ) { expanded ->
                            val track = controller.currentTrack
                            val shape = glassRoundedShape(if (expanded) 26.dp else 20.dp)
                            if (!expanded) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(66.dp)
                                        .sharedBounds(
                                            rememberSharedContentState("tester_box"),
                                            this@AnimatedContent,
                                            enter = EnterTransition.None,
                                            exit = ExitTransition.None,
                                            boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                                        )
                                        .liquidGlass(backdrop = backdrop, shape = { shape })
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    if (track != null) {
                                        ArtworkCardVisual(
                                            track = track,
                                            backdrop = backdrop,
                                            cornerRadius = 12.dp,
                                            modifier = Modifier
                                                .size(44.dp)
                                                .sharedElement(
                                                    rememberSharedContentState("tester_art"),
                                                    this@AnimatedContent,
                                                    boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                                                )
                                        )
                                        Text(
                                            track.title,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    LiquidGlassButton(
                                        backdrop = backdrop,
                                        onClick = { miniFullDemo = true },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, tint = Color.White)
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .sharedBounds(
                                            rememberSharedContentState("tester_box"),
                                            this@AnimatedContent,
                                            enter = EnterTransition.None,
                                            exit = ExitTransition.None,
                                            boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                                        )
                                        .liquidGlass(backdrop = backdrop, shape = { shape })
                                        .padding(14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (track != null) {
                                        ArtworkCardVisual(
                                            track = track,
                                            backdrop = backdrop,
                                            cornerRadius = 22.dp,
                                            modifier = Modifier
                                                .size(104.dp)
                                                .sharedElement(
                                                    rememberSharedContentState("tester_art"),
                                                    this@AnimatedContent,
                                                    boundsTransform = { _, _ -> Motion.fluidRect(timeScale) }
                                                )
                                        )
                                        Text(track.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                        Text(track.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // №11 Меню с smin-перемычкой
            item {
                TesterCard(
                    number = "№11",
                    title = "Меню: отрыв капли через smin-перемычку",
                    preset = "Snappy 500/0.75 • Bouncy • Stagger 30 мс",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = if (menuDemoOpen) "Закрыть" else "Открыть",
                    onAction = { menuDemoOpen = !menuDemoOpen }
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        LiquidGlassButton(
                            backdrop = backdrop,
                            onClick = { menuDemoOpen = !menuDemoOpen },
                            modifier = Modifier.height(42.dp)
                        ) {
                            Text(
                                "Кнопка-источник меню",
                                color = Color.White,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        LiquidDropMenu(
                            expanded = menuDemoOpen,
                            backdrop = backdrop,
                            accentColor = accentColor,
                            anchorAlignment = Alignment.CenterHorizontally,
                            onDismiss = { menuDemoOpen = false },
                            items = listOf(
                                LiquidMenuItem("m1", "Добавить в очередь", Icons.Rounded.QueueMusic, accentColor) {},
                                LiquidMenuItem("m2", "Эквалайзер DSP", Icons.Rounded.GraphicEq, secondaryColor) {},
                                LiquidMenuItem("m3", "Эффекты линзы", Icons.Rounded.AutoAwesome, Color(0xFFFBBF24)) {}
                            )
                        )
                    }
                }
            }

            // №12 Шторки
            item {
                TesterCard(
                    number = "№12",
                    title = "Шторки: выгиб по скорости + точки остановки",
                    preset = "Fluid 260/0.82 • Heavy • Bouncy",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Открыть шторку",
                    onAction = { sheetDemoDetent = LiquidSheetDetent.HALF }
                ) {
                    Text(
                        text = "Нажмите «Открыть шторку», потяните её вверх-вниз резко и поймайте пальцем на лету.",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp
                    )
                }
            }

            // №13 и №14 Плейлист: инерция, наклон, перетекающая линза, свайп и перетаскивание
            item {
                TesterCard(
                    number = "№13 + №14",
                    title = "Плейлист: наклон скролла, линза, свайп и перетаскивание",
                    preset = "Fluid • Snappy • Press • Bouncy",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Сменить трек",
                    onAction = {
                        if (demoPlaylistTracks.isNotEmpty()) {
                            val cur = demoPlaylistTracks.indexOfFirst { it.id == demoPlaylistSelected }.coerceAtLeast(0)
                            demoPlaylistSelected = demoPlaylistTracks[(cur + 1) % demoPlaylistTracks.size].id
                        }
                    }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp)
                    ) {
                        LiquidPlaylist(
                            tracks = demoPlaylistTracks,
                            selectedTrackId = demoPlaylistSelected,
                            likedIds = controller.likedIds,
                            backdrop = backdrop,
                            accentColor = accentColor,
                            onSelectTrack = { demoPlaylistSelected = it.id },
                            onToggleLike = { controller.toggleLike(it.id) },
                            onQueueNext = {},
                            onRemoveTrack = { t -> if (demoPlaylistTracks.size > 1) demoPlaylistTracks.remove(t) },
                            onMoveTrack = { from, to ->
                                if (from in demoPlaylistTracks.indices && to in demoPlaylistTracks.indices) {
                                    val m = demoPlaylistTracks.removeAt(from)
                                    demoPlaylistTracks.add(to, m)
                                }
                            },
                            contentPadding = PaddingValues(bottom = 12.dp)
                        )
                    }
                }
            }

            // №15 Лайк
            item {
                TesterCard(
                    number = "№15",
                    title = "Лайк: морф сердца + выброс и втягивание smin-капель",
                    preset = "Bouncy 300/0.55 • Press 900/0.6",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = if (demoLiked) "Снять" else "Лайкнуть",
                    onAction = { demoLiked = !demoLiked }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(94.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LiquidHeartButton(
                            isLiked = demoLiked,
                            onToggle = { demoLiked = !demoLiked },
                            backdrop = backdrop,
                            size = 62.dp
                        )
                    }
                }
            }

            // №16 Shuffle и Repeat
            item {
                TesterCard(
                    number = "№16",
                    title = "Shuffle и Repeat: перестройка и прокрутка стрелок",
                    preset = "Snappy 500/0.75 • Bouncy 300/0.55",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Переключить оба",
                    onAction = {
                        demoShuffle = !demoShuffle
                        demoRepeat = when (demoRepeat) {
                            RepeatModeState.OFF -> RepeatModeState.ALL
                            RepeatModeState.ALL -> RepeatModeState.ONE
                            RepeatModeState.ONE -> RepeatModeState.OFF
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LiquidShuffleButton(
                            enabled = demoShuffle,
                            onToggle = { demoShuffle = !demoShuffle },
                            backdrop = backdrop,
                            accentColor = accentColor,
                            size = 56.dp
                        )
                        LiquidRepeatButton(
                            mode = demoRepeat,
                            onCycle = {
                                demoRepeat = when (demoRepeat) {
                                    RepeatModeState.OFF -> RepeatModeState.ALL
                                    RepeatModeState.ALL -> RepeatModeState.ONE
                                    RepeatModeState.ONE -> RepeatModeState.OFF
                                }
                            },
                            backdrop = backdrop,
                            accentColor = accentColor,
                            size = 56.dp
                        )
                    }
                }
            }

            // №17 Переключатели и вкладки
            item {
                TesterCard(
                    number = "№17",
                    title = "Переключатели и вкладки: капля тянется и догоняет себя",
                    preset = "Fluid 260/0.82 • Bouncy • Press",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Сдвинуть",
                    onAction = {
                        demoSwitch = !demoSwitch
                        demoTab = (demoTab + 1) % 3
                    }
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        LiquidSwitch(
                            checked = demoSwitch,
                            onCheckedChange = { demoSwitch = it },
                            backdrop = backdrop,
                            accentColor = accentColor
                        )
                        LiquidTabBar(
                            tabs = listOf(
                                LiquidTabItem("Треки", Icons.Rounded.MusicNote),
                                LiquidTabItem("Потоки", Icons.Rounded.AutoAwesome),
                                LiquidTabItem("Звук", Icons.Rounded.GraphicEq)
                            ),
                            selectedIndex = demoTab,
                            onSelect = { demoTab = it },
                            backdrop = backdrop,
                            accentColor = accentColor
                        )
                    }
                }
            }

            // №18 Поиск
            item {
                TesterCard(
                    number = "№18",
                    title = "Поиск: кнопка расплывается в поле + каскад результатов",
                    preset = "Snappy 500/0.75 • Fluid • Stagger 30 мс",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = if (demoSearchExpanded) "Свернуть" else "Раскрыть",
                    onAction = { demoSearchExpanded = !demoSearchExpanded }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidMorphSearchBar(
                            expanded = demoSearchExpanded,
                            query = demoSearchQuery,
                            onQueryChange = { demoSearchQuery = it },
                            onExpandedChange = { demoSearchExpanded = it },
                            backdrop = backdrop,
                            accentColor = accentColor
                        )
                        if (demoSearchExpanded) {
                            controller.tracks.take(3).forEachIndexed { idx, t ->
                                StaggeredSearchResultCard(
                                    track = t,
                                    index = idx,
                                    backdrop = backdrop,
                                    accentColor = accentColor,
                                    onClick = {}
                                )
                            }
                        }
                    }
                }
            }

            // №19 Загрузка
            item {
                TesterCard(
                    number = "№19",
                    title = "Загрузка: орбитальные капли сливаются и делятся (smin)",
                    preset = "Fluid 260/0.82 • Heavy 160/0.9",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Активно",
                    onAction = {}
                ) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        LiquidOrbitLoader(
                            accentColor = accentColor,
                            secondaryColor = secondaryColor,
                            size = 116.dp
                        )
                    }
                }
            }

            // №20 Ошибки и пустые экраны
            item {
                TesterCard(
                    number = "№20",
                    title = "Ошибки / пустые экраны: покачивание + стекающая капля",
                    preset = "Bouncy 300/0.55 • Heavy 160/0.9",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Качнуть",
                    onAction = { demoErrorWobble++ }
                ) {
                    LiquidEmptyErrorCard(
                        title = "Поток прерван",
                        subtitle = "Карточка упруго покачивается, а сверху отрывается и стекает капля.",
                        actionLabel = "Повторить",
                        onAction = { demoErrorWobble++ },
                        wobbleTriggerKey = demoErrorWobble,
                        backdrop = backdrop,
                        accentColor = accentColor
                    )
                }
            }

            // №21 Текучий фон от обложки + пульс баса
            item {
                TesterCard(
                    number = "№21",
                    title = "Фон: текучие цвета обложки, пульс баса и каустика",
                    preset = "Heavy 160/0.9 • Fluid 260/0.82 • AGSL",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Удар баса",
                    onAction = {
                        scope.launch {
                            demoBgBass = 1.15f
                            delay(240L)
                            demoBgBass = 0.25f
                        }
                    }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(126.dp)
                            .clip(glassRoundedShape(20.dp))
                    ) {
                        FluidAlbumBackground(
                            palette = controller.currentTrack?.palette ?: app.island.media.Track.DefaultPalette,
                            bassEnergyProvider = { demoBgBass },
                            beatPulseProvider = { (demoBgBass * 0.7f).coerceIn(0f, 1f) }
                        )
                    }
                }
            }

            // №22 Динамический Остров (перенос системы)
            item {
                TesterCard(
                    number = "№22 (Система)",
                    title = "Динамический Остров: AGSL smin пилюля ↔ карточка",
                    preset = "Fluid • Bouncy • Snappy • 240 Гц",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = if (demoIslandOpen) "Свернуть" else "Раскрыть",
                    onAction = { demoIslandOpen = !demoIslandOpen }
                ) {
                    IslandLivePreviewBox(
                        opened = demoIslandOpen,
                        isPlaying = true,
                        title = controller.currentTrack?.title ?: "Liquid Horizon",
                        artist = controller.currentTrack?.artist ?: "Aether Drift",
                        accentColor = accentColor,
                        bassEnergy = 0.55f,
                        onToggle = { demoIslandOpen = !demoIslandOpen }
                    )
                }
            }

            // №23 Бонус: 5-полосный жидкий эквалайзер
            item {
                TesterCard(
                    number = "№23 (Бонус)",
                    title = "Эквалайзер: волновое overlapping-action влияние полос",
                    preset = "Press 900/0.6 • Fluid • Bouncy • Stagger 30 мс",
                    backdrop = backdrop,
                    accentColor = accentColor,
                    actionLabel = "Пресет",
                    onAction = {
                        demoEqPreset = (demoEqPreset + 1) % 5
                        val vals = when (demoEqPreset) {
                            0 -> listOf(0.58f, 0.52f, 0.48f, 0.56f, 0.62f)
                            1 -> listOf(0.86f, 0.72f, 0.46f, 0.52f, 0.58f)
                            2 -> listOf(0.40f, 0.52f, 0.70f, 0.75f, 0.62f)
                            3 -> listOf(0.72f, 0.55f, 0.42f, 0.70f, 0.84f)
                            else -> listOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f)
                        }
                        vals.forEachIndexed { idx, v -> demoEqBands[idx] = v }
                    }
                ) {
                    LiquidEqualizerPanel(
                        bands = demoEqBands,
                        activePreset = demoEqPreset,
                        onBandChange = { idx, v -> demoEqBands[idx] = v },
                        onSelectPreset = { p ->
                            demoEqPreset = p
                            val vals = when (p) {
                                0 -> listOf(0.58f, 0.52f, 0.48f, 0.56f, 0.62f)
                                1 -> listOf(0.86f, 0.72f, 0.46f, 0.52f, 0.58f)
                                2 -> listOf(0.40f, 0.52f, 0.70f, 0.75f, 0.62f)
                                3 -> listOf(0.72f, 0.55f, 0.42f, 0.70f, 0.84f)
                                else -> listOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f)
                            }
                            vals.forEachIndexed { idx, v -> demoEqBands[idx] = v }
                        },
                        backdrop = backdrop,
                        accentColor = accentColor,
                        secondaryColor = secondaryColor
                    )
                }
            }
        }

        // Тестовая шторка №12
        LiquidBottomSheet(
            detent = sheetDemoDetent,
            onDetentChange = { sheetDemoDetent = it },
            backdrop = backdrop,
            title = "Тест шторки (№12)"
        ) {
            Text(
                text = "Потяните за шапку вверх с ускорением — корпус выгибается с сохранением объёма, на верху срабатывает rubber-band, а скорость пальца передаётся в пружину на точках остановки (Collapsed / Half / Expanded).",
                color = Color.White.copy(alpha = 0.82f),
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidGlassButton(
                    backdrop = backdrop,
                    onClick = { sheetDemoDetent = LiquidSheetDetent.HALF },
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) { Text("Half", color = Color.White, fontSize = 13.sp) }
                LiquidGlassButton(
                    backdrop = backdrop,
                    onClick = { sheetDemoDetent = LiquidSheetDetent.EXPANDED },
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) { Text("Expanded", color = Color.White, fontSize = 13.sp) }
                LiquidGlassButton(
                    backdrop = backdrop,
                    onClick = { sheetDemoDetent = LiquidSheetDetent.COLLAPSED },
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) { Text("Закрыть", color = Color.White, fontSize = 13.sp) }
            }
        }
    }
}

@Composable
private fun TesterCard(
    number: String,
    title: String,
    preset: String,
    backdrop: Backdrop,
    accentColor: Color,
    actionLabel: String,
    onAction: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = remember { glassRoundedShape(24.dp) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(
                backdrop = backdrop,
                shape = { shape },
                refractionHeight = 12.dp,
                refractionAmount = 20.dp,
                blurRadius = 1.2.dp
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = number,
                        color = accentColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = preset,
                    color = Color.White.copy(alpha = 0.56f),
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.width(8.dp))
            LiquidGlassButton(
                backdrop = backdrop,
                onClick = onAction,
                tint = accentColor.copy(alpha = 0.18f),
                refractionHeight = 7.dp,
                refractionAmount = 14.dp,
                modifier = Modifier.height(34.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(actionLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        content()
    }
}
