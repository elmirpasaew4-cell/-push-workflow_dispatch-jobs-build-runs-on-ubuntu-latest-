package app.island.glass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Живые показания гироскопа / датчика ориентации для бликов, Френеля и смещения тени.
 * Хранит примитивные FloatState — чтение в draw / graphicsLayer / effects не вызывает рекомпозиций.
 */
@Stable
class GyroLightState {
    var sensorTiltX by mutableFloatStateOf(0.28f)
        internal set
    var sensorTiltY by mutableFloatStateOf(-0.35f)
        internal set
    var overrideEnabled by mutableStateOf(false)
    var overrideTiltX by mutableFloatStateOf(0.35f)
    var overrideTiltY by mutableFloatStateOf(-0.42f)

    val tiltX: Float
        get() = if (overrideEnabled) overrideTiltX else sensorTiltX

    val tiltY: Float
        get() = if (overrideEnabled) overrideTiltY else sensorTiltY

    /** Угол источника света в градусах для HighlightStyle.Default(angle = ...). */
    val lightAngleDeg: Float
        get() {
            val x = tiltX
            val y = tiltY
            val rad = atan2(y.toDouble(), x.toDouble())
            return ((rad * 180.0 / PI).toFloat() + 360f) % 360f
        }

    val tiltMagnitude: Float
        get() = sqrt(tiltX * tiltX + tiltY * tiltY).coerceIn(0f, 1.4f)
}

val LocalGyroLight = compositionLocalOf { GyroLightState() }

@Composable
fun rememberGyroLightState(): GyroLightState {
    val context = LocalContext.current
    val state = remember { GyroLightState() }

    DisposableEffect(context) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (sensorManager == null || sensor == null) {
            return@DisposableEffect onDispose {}
        }

        val rotationMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var filteredX = state.sensorTiltX
        var filteredY = state.sensorTiltY

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val rawX: Float
                val rawY: Float
                when (event.sensor.type) {
                    Sensor.TYPE_GAME_ROTATION_VECTOR,
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                        SensorManager.getOrientation(rotationMatrix, orientation)
                        // roll [-pi/2..pi/2], pitch [-pi/2..pi/2]
                        rawX = (orientation[2] / 0.85f).coerceIn(-1f, 1f)
                        rawY = ((orientation[1] + 0.55f) / 0.85f).coerceIn(-1f, 1f)
                    }
                    else -> {
                        // Gravity / Accelerometer fallback (m/s^2)
                        rawX = (-event.values[0] / 7.5f).coerceIn(-1f, 1f)
                        rawY = ((event.values[1] - 4.5f) / 7.5f).coerceIn(-1f, 1f)
                    }
                }
                // Мягкое экспоненциальное сглаживание от микро-дребезга
                filteredX += (rawX - filteredX) * 0.14f
                filteredY += (rawY - filteredY) * 0.14f
                state.sensorTiltX = filteredX
                state.sensorTiltY = filteredY
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose {
            sensorManager.unregisterListener(listener)
        }
    }

    return state
}
