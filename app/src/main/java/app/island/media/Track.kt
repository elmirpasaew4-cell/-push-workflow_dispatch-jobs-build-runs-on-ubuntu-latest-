package app.island.media

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val uri: Uri,
    val bpm: Float = 118f,
    val palette: List<Color> = DefaultPalette,
    val artwork: Bitmap? = null,
    val isLocalDeviceFile: Boolean = false
) {
    companion object {
        val DefaultPalette = listOf(
            Color(0xFF4F46E5),
            Color(0xFF0EA5E9),
            Color(0xFFEC4899),
            Color(0xFF14B8A6)
        )
    }
}

enum class RepeatModeState {
    OFF,
    ALL,
    ONE
}

data class IslandMediaSnapshot(
    val isPlaying: Boolean = false,
    val title: String = "Сейчас играет",
    val artist: String = "Island Liquid",
    val accentArgb: Int = 0xFF60A5FA.toInt(),
    val bassEnergy: Float = 0f,
    val hasActiveAppSession: Boolean = false
)

enum class IslandMediaCommand {
    PLAY_PAUSE,
    NEXT,
    PREVIOUS
}

/**
 * Единая межкомпонентная шина синхронизации между Media3 ExoPlayer, UI и AccessibilityService (IslandService).
 */
object PlaybackStateBus {
    private val _snapshot = kotlinx.coroutines.flow.MutableStateFlow(IslandMediaSnapshot())
    val snapshot: kotlinx.coroutines.flow.StateFlow<IslandMediaSnapshot> = _snapshot

    private val _commands = kotlinx.coroutines.flow.MutableSharedFlow<IslandMediaCommand>(extraBufferCapacity = 8)
    val commands: kotlinx.coroutines.flow.SharedFlow<IslandMediaCommand> = _commands

    private val _batteryLevel = kotlinx.coroutines.flow.MutableStateFlow(100)
    val batteryLevel: kotlinx.coroutines.flow.StateFlow<Int> = _batteryLevel

    private val _isCharging = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isCharging: kotlinx.coroutines.flow.StateFlow<Boolean> = _isCharging

    private val _islandServiceRunning = kotlinx.coroutines.flow.MutableStateFlow(false)
    val islandServiceRunning: kotlinx.coroutines.flow.StateFlow<Boolean> = _islandServiceRunning

    fun publishPlayback(snapshot: IslandMediaSnapshot) {
        _snapshot.value = snapshot
    }

    fun sendCommand(command: IslandMediaCommand) {
        _commands.tryEmit(command)
    }

    fun publishBattery(level: Int, charging: Boolean) {
        _batteryLevel.value = level
        _isCharging.value = charging
    }

    fun publishIslandRunning(running: Boolean) {
        _islandServiceRunning.value = running
    }
}
