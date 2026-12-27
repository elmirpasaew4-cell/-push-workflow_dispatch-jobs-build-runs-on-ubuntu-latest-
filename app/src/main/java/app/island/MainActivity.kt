package app.island

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import app.island.glass.LocalGyroLight
import app.island.glass.rememberGyroLightState
import app.island.media.LiquidPlayerController
import app.island.ui.screens.MainPlayerShell

class MainActivity : ComponentActivity() {

    private lateinit var playerController: LiquidPlayerController

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        playerController.rescanDeviceAudio()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        playerController = LiquidPlayerController(applicationContext)

        setContent {
            val gyroState = rememberGyroLightState()
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF38BDF8),
                    secondary = Color(0xFFF472B6),
                    background = Color(0xFF05070E),
                    surface = Color(0xFF0B1020)
                )
            ) {
                CompositionLocalProvider(LocalGyroLight provides gyroState) {
                    MainPlayerShell(
                        controller = playerController,
                        onRequestPermissions = { requestMediaPermissions() }
                    )
                }
            }
        }
    }

    private fun requestMediaPermissions() {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.RECORD_AUDIO
            )
        )
    }

    override fun onDestroy() {
        playerController.release()
        super.onDestroy()
    }
}
