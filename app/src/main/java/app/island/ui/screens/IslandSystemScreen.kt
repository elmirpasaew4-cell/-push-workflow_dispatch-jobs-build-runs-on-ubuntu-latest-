package app.island.ui.screens

import android.content.Intent
import android.graphics.RuntimeShader
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.island.glass.LiquidGlassShaders
import app.island.glass.LocalGyroLight
import app.island.glass.glassRoundedShape
import app.island.glass.liquidGlass
import app.island.media.LiquidPlayerController
import app.island.media.PlaybackStateBus
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import app.island.ui.components.LiquidEqualizerPanel
import app.island.ui.components.LiquidGlassButton
import app.island.ui.components.LiquidSwitch
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.isActive

/**
 * Экран системной интеграции старого Island + управление 5-полосным эквалайзером:
 * - Подключение системного AccessibilityService (`Settings.ACTION_ACCESSIBILITY_SETTINGS`),
 * - Живое превью AGSL smooth-min Динамического Острова,
 * - Мониторинг батареи/зарядки,
 * - Запрос разрешений READ_MEDIA_AUDIO / RECORD_AUDIO (FFT) / POST_NOTIFICATIONS,
 * - Переключатели гироскопа и системного острова.
 */
@Composable
fun IslandSystemScreen(
    controller: LiquidPlayerController,
    backdrop: Backdrop,
    accentColor: Color,
    secondaryColor: Color,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val gyro = LocalGyroLight.current
    val batteryLevel by PlaybackStateBus.batteryLevel.collectAsState()
    val isCharging by PlaybackStateBus.isCharging.collectAsState()
    val serviceRunning by PlaybackStateBus.islandServiceRunning.collectAsState()
    val accessibilityEnabled = remember(serviceRunning) { controller.isAccessibilityIslandEnabled() }

    var previewOpen by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 190.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            val cardShape = remember { glassRoundedShape(28.dp) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(
                        backdrop = backdrop,
                        shape = { cardShape },
                        refractionHeight = 14.dp,
                        refractionAmount = 26.dp,
                        blurRadius = 1.4.dp
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(Capsule())
                                .background(
                                    if (accessibilityEnabled || serviceRunning) Color(0xFF34D399)
                                    else Color(0xFFF59E0B)
                                )
                        )
                        Text(
                            text = "Системный Динамический Остров",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BatteryChargingFull,
                            contentDescription = null,
                            tint = if (isCharging) Color(0xFF30D158) else Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "$batteryLevel%",
                            color = if (isCharging) Color(0xFF30D158) else Color.White.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Text(
                    text = if (accessibilityEnabled || serviceRunning) {
                        "Остров активен поверх всех приложений. Свайп вниз раскрывает плеер, влево/вправо переключает треки, зарядка раскрывает остров автоматически."
                    } else {
                        "Все функции старого Island сохранены и улучшены с AGSL smooth-min стеклом. Нажмите кнопку ниже → Спец. возможности → Island."
                    },
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )

                // Интерактивное живое превью AGSL Острова прямо на экране
                IslandLivePreviewBox(
                    opened = previewOpen,
                    isPlaying = controller.isPlaying,
                    title = controller.currentTrack?.title ?: "Island Liquid",
                    artist = controller.currentTrack?.artist ?: "Нажмите для раскрытия",
                    accentColor = accentColor,
                    bassEnergy = controller.bassEnergy,
                    onToggle = { previewOpen = !previewOpen }
                )

                LiquidGlassButton(
                    backdrop = backdrop,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    tint = accentColor.copy(alpha = 0.22f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccessibilityNew,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Включить остров (Спец. возможности → Island)",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Разрешения устройства и локальная медиатека
        item {
            val cardShape = remember { glassRoundedShape(26.dp) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(
                        backdrop = backdrop,
                        shape = { cardShape },
                        refractionHeight = 12.dp,
                        refractionAmount = 22.dp,
                        blurRadius = 1.2.dp
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Система и медиатека устройства",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Блики от гироскопа", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "Симуляция света вручную / живой датчик",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 12.sp
                        )
                    }
                    LiquidSwitch(
                        checked = !gyro.overrideEnabled,
                        onCheckedChange = { useSensor -> gyro.overrideEnabled = !useSensor },
                        backdrop = backdrop,
                        accentColor = accentColor
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LiquidGlassButton(
                        backdrop = backdrop,
                        onClick = {
                            onRequestPermissions()
                            controller.rescanDeviceAudio()
                        },
                        tint = accentColor.copy(alpha = 0.14f),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Text("Сканировать MP3", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    LiquidGlassButton(
                        backdrop = backdrop,
                        onClick = onRequestPermissions,
                        tint = secondaryColor.copy(alpha = 0.14f),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Text("FFT и Уведомления", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Бонус №23: Жидкий 5-полосный эквалайзер
        item {
            val cardShape = remember { glassRoundedShape(26.dp) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(
                        backdrop = backdrop,
                        shape = { cardShape },
                        refractionHeight = 12.dp,
                        refractionAmount = 22.dp,
                        blurRadius = 1.2.dp
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = accentColor, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Жидкий эквалайзер (5 полос DSP)",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                LiquidEqualizerPanel(
                    bands = controller.eqBands,
                    activePreset = controller.activeEqPreset,
                    onBandChange = controller::updateEqBand,
                    onSelectPreset = controller::applyEqPreset,
                    backdrop = backdrop,
                    accentColor = accentColor,
                    secondaryColor = secondaryColor
                )
            }
        }
    }
}

/**
 * Живое превью AGSL smin Динамического Острова (использует тот же шейдер `IslandOverlayMetaballAgsl`,
 * что и системный `IslandView`, позволяя тестировать его прямо внутри приложения).
 */
@Composable
fun IslandLivePreviewBox(
    opened: Boolean,
    isPlaying: Boolean,
    title: String,
    artist: String,
    accentColor: Color,
    bassEnergy: Float,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val timeScale = LocalMotionTimeScale.current
    val openSpring = remember { Animatable(if (opened) 1f else 0f) }
    val shader = remember { RuntimeShader(LiquidGlassShaders.IslandOverlayMetaballAgsl) }
    val brush = remember(shader) { ShaderBrush(shader) }
    var elapsed by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(opened, timeScale) {
        openSpring.animateTo(
            if (opened) 1f else 0f,
            if (opened) Motion.bouncyFloat(timeScale) else Motion.snappyFloat(timeScale)
        )
    }

    LaunchedEffect(timeScale) {
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (lastNs == 0L) lastNs = now
                elapsed += ((now - lastNs) / 1e9f).coerceIn(0.001f, 0.05f) * timeScale
                lastNs = now
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(glassRoundedShape(22.dp))
            .background(Color.Black.copy(alpha = 0.25f))
            .pointerInput(Unit) {
                detectTapGestures { onToggle() }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val cx = w * 0.5f
            val q = openSpring.value.coerceIn(0f, 1.15f)
            val pillHalfW = w * (if (isPlaying) 0.27f else 0.20f)
            val pillHalfH = 17.dp.toPx()
            val pillCy = 28.dp.toPx()

            val cardHalfW = w * (0.20f + 0.25f * q.coerceIn(0f, 1f))
            val cardHalfH = (16f + 36f * q.coerceIn(0f, 1f)).dp.toPx()
            val cardCy = pillCy + pillHalfH + (-10f + 56f * q).dp.toPx()

            shader.setFloatUniform("size", w, h)
            shader.setFloatUniform("pillRect", cx, pillCy, pillHalfW, pillHalfH)
            shader.setFloatUniform("cardRect", cx, cardCy, cardHalfW, cardHalfH)
            shader.setFloatUniform("pillRadius", pillHalfH)
            shader.setFloatUniform("cardRadius", (16f + 12f * q.coerceIn(0f, 1f)).dp.toPx())
            shader.setFloatUniform("cardWeight", q.coerceIn(0f, 1f))
            shader.setFloatUniform("smoothK", (24f * (1f - q * 0.55f) + 8f).dp.toPx())
            shader.setFloatUniform("glowColor", accentColor.red, accentColor.green, accentColor.blue, 1f)
            shader.setFloatUniform("musicActive", if (isPlaying) 0.8f + bassEnergy * 0.4f else 0.25f)
            shader.setFloatUniform("time", elapsed)
            drawRect(brush = brush)
        }

        if (openSpring.value > 0.45f) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(artist, color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp, maxLines = 1)
            }
        } else {
            Text(
                text = "Нажмите на пилюлю острова для проверки smin-перемычки",
                color = Color.White.copy(alpha = 0.52f),
                fontSize = 11.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
            )
        }
    }
}
