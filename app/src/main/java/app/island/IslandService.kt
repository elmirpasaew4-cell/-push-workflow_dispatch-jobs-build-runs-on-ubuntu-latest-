package app.island

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import app.island.media.PlaybackStateBus

/**
 * Перенесённый и модернизированный системный AccessibilityService из оригинального Island:
 * создаёт жидкий стеклянный Динамический Остров поверх всех приложений, следит за батареей/зарядкой
 * и синхронизируется с Media3 плеером и системным AudioManager.
 */
class IslandService : AccessibilityService() {

    private lateinit var wm: WindowManager
    private var view: IslandView? = null
    private lateinit var lp: WindowManager.LayoutParams

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val plugged = i.getIntExtra("plugged", 0) != 0
            val level = i.getIntExtra("level", 100)
            PlaybackStateBus.publishBattery(level, plugged)
            view?.let { v ->
                v.level = level
                if (plugged && !v.charging) {
                    v.setOpen(true)
                }
                v.charging = plugged
                v.invalidate()
            }
        }
    }

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val islandView = IslandView(this)
        view = islandView
        lp = WindowManager.LayoutParams(
            0,
            0,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }
        bounds(false)
        wm.addView(islandView, lp)
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        PlaybackStateBus.publishIslandRunning(true)
    }

    private fun bounds(big: Boolean) {
        val d = resources.displayMetrics.density
        lp.width = if (big) WindowManager.LayoutParams.MATCH_PARENT else (246 * d).toInt()
        lp.height = ((if (big) 272 else 62) * d).toInt()
        view?.big = big
    }

    internal fun size(big: Boolean) {
        val v = view ?: return
        if (v.big == big || !v.isAttachedToWindow) return
        bounds(big)
        wm.updateViewLayout(v, lp)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        PlaybackStateBus.publishIslandRunning(false)
        view?.let { v ->
            runCatching { unregisterReceiver(batteryReceiver) }
            runCatching { wm.removeView(v) }
            view = null
        }
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
