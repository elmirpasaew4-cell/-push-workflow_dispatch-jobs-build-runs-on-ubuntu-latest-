package app.island.ui.components

import android.graphics.RuntimeShader
import androidx.compose.animation.Animatable as ColorAnimatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import app.island.glass.LiquidGlassShaders
import app.island.glass.LocalGyroLight
import app.island.media.Track
import app.island.motion.LocalMotionTimeScale
import app.island.motion.Motion
import app.island.motion.ScalarSpring
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Анимация №21: Живой текучий фон из 4 цветов обложки, пульсирующий от баса и
 * переливающийся бликами-каустиками в такт музыке и наклону гироскопа.
 * Все изменения идут через AGSL RuntimeShader uniform — без рекомпозиций в кадре.
 */
@Composable
fun FluidAlbumBackground(
    palette: List<Color>,
    bassEnergyProvider: () -> Float,
    beatPulseProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val gyro = LocalGyroLight.current
    val timeScale = LocalMotionTimeScale.current

    val safePalette = if (palette.size >= 4) palette else Track.DefaultPalette
    val c0 = remember { ColorAnimatable(safePalette[0]) }
    val c1 = remember { ColorAnimatable(safePalette[1]) }
    val c2 = remember { ColorAnimatable(safePalette[2]) }
    val c3 = remember { ColorAnimatable(safePalette[3]) }

    // Плавный пружинный перелив цветов при смене трека (preset Heavy 160/0.9)
    LaunchedEffect(safePalette, timeScale) {
        launch { c0.animateTo(safePalette[0], Motion.heavyColor(timeScale)) }
        launch { c1.animateTo(safePalette[1], Motion.heavyColor(timeScale)) }
        launch { c2.animateTo(safePalette[2], Motion.heavyColor(timeScale)) }
        launch { c3.animateTo(safePalette[3], Motion.heavyColor(timeScale)) }
    }

    val shader = remember { RuntimeShader(LiquidGlassShaders.FluidAlbumBackgroundAgsl) }
    val brush = remember(shader) { ShaderBrush(shader) }
    val bassSpring = remember { ScalarSpring(0f, Motion.FLUID_STIFFNESS, Motion.FLUID_DAMPING) }

    var shaderTime by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(timeScale) {
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (lastNs == 0L) lastNs = now
                val dt = ((now - lastNs) / 1e9f).coerceIn(0.001f, 0.05f)
                lastNs = now
                shaderTime += dt * timeScale.coerceIn(0.15f, 2f)
                bassSpring.target = bassEnergyProvider().coerceIn(0f, 1.2f)
                bassSpring.step(dt, timeScale)
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val t = shaderTime
        val col0 = c0.value
        val col1 = c1.value
        val col2 = c2.value
        val col3 = c3.value
        shader.setFloatUniform("size", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
        shader.setFloatUniform("time", t)
        shader.setFloatUniform("bassEnergy", bassSpring.value.coerceIn(0f, 1.2f))
        shader.setFloatUniform("beatPulse", beatPulseProvider().coerceIn(0f, 1f))
        shader.setFloatUniform("gyroTilt", gyro.tiltX, gyro.tiltY)
        shader.setFloatUniform("color0", col0.red, col0.green, col0.blue, 1f)
        shader.setFloatUniform("color1", col1.red, col1.green, col1.blue, 1f)
        shader.setFloatUniform("color2", col2.red, col2.green, col2.blue, 1f)
        shader.setFloatUniform("color3", col3.red, col3.green, col3.blue, 1f)
        drawRect(brush = brush)
    }
}
