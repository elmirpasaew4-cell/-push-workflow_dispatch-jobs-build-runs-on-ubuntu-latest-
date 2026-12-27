package app.island

import android.content.Intent
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.media.AudioManager
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import app.island.glass.LiquidGlassShaders
import app.island.media.IslandMediaCommand
import app.island.media.PlaybackStateBus
import app.island.motion.Motion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Системный оверлей Динамического Острова: сохраняет ВСЕ функции старого IslandView
 * (240 Гц пружины, авто-раскрытие при зарядке, часы/батарея, медиа-клавиши, свайпы, 6с автозакрытие)
 * и переводит рендер на настоящий AGSL RuntimeShader со smooth min (smin) перемычкой и Френелем.
 */
internal class IslandView(private val service: IslandService) : View(service) {

    private class Spring(var x: Float, var stiffness: Float, var dampingRatio: Float) {
        var t: Float = x
        var v: Float = 0f

        fun step(dt: Float): Boolean {
            val c = 2f * dampingRatio * sqrt(stiffness)
            v += (stiffness * (t - x) - c * v) * dt
            x += v * dt
            if (abs(t - x) < 0.0015f && abs(v) < 0.015f) {
                x = t
                v = 0f
                return false
            }
            return true
        }
    }

    // Пресеты точно из Motion.kt (stiffness / dampingRatio)
    private val top = Spring(-50f, Motion.FLUID_STIFFNESS, Motion.FLUID_DAMPING)
    private val width = Spring(120f, Motion.SNAPPY_STIFFNESS, Motion.SNAPPY_DAMPING)
    private val open = Spring(0f, Motion.FLUID_STIFFNESS, Motion.FLUID_DAMPING)
    private val squash = Spring(0f, Motion.BOUNCY_STIFFNESS, Motion.BOUNCY_DAMPING)
    private val wobble = Spring(0f, Motion.BOUNCY_STIFFNESS, Motion.BOUNCY_DAMPING)
    private val shift = Spring(0f, Motion.SNAPPY_STIFFNESS, Motion.SNAPPY_DAMPING)
    private val pressScale = Spring(1f, Motion.PRESS_STIFFNESS, Motion.PRESS_DAMPING)
    private val springs = arrayOf(top, width, open, squash, wobble, shift, pressScale)

    private val shader = RuntimeShader(LiquidGlassShaders.IslandOverlayMetaballAgsl)
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = this@IslandView.shader }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private val audio = service.getSystemService(AudioManager::class.java)
    private val d = resources.displayMetrics.density
    private val closer = Runnable { setOpen(false) }

    private var lastNs = System.nanoTime()
    private var pendingSec = 0f
    private var downX = 0f
    private var downY = 0f
    private var lastGoal = 120f
    private var opened = false
    private var connected = true

    var big: Boolean = false
    var charging: Boolean = false
    var level: Int = 100

    init {
        top.t = 6f
    }

    fun setOpen(o: Boolean) {
        removeCallbacks(closer)
        opened = o
        open.t = if (o) 1f else 0f
        open.stiffness = if (o) Motion.FLUID_STIFFNESS else Motion.SNAPPY_STIFFNESS
        open.dampingRatio = if (o) Motion.FLUID_DAMPING else Motion.SNAPPY_DAMPING
        if (o) {
            service.size(true)
            postDelayed(closer, 6000L)
        }
        invalidate()
    }

    private fun clamp(v: Float): Float = v.coerceIn(0f, 1f)
    private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun write(
        c: Canvas,
        s: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        alpha: Float,
        align: Paint.Align
    ) {
        text.color = color
        text.alpha = (255 * alpha.coerceIn(0f, 1f)).toInt()
        text.textSize = size
        text.textAlign = align
        text.maskFilter = if (alpha < 0.97f) {
            BlurMaskFilter((1f - alpha) * 5f + 0.1f, BlurMaskFilter.Blur.NORMAL)
        } else null
        c.drawText(s, x, y, text)
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        pendingSec += ((now - lastNs) / 1e9f).coerceIn(0f, 0.05f)
        lastNs = now

        val mediaSnap = PlaybackStateBus.snapshot.value
        val music = mediaSnap.isPlaying || audio.isMusicActive
        val goal = if (music || charging) 202f else 128f
        if (goal != lastGoal) {
            squash.v += 1.8f
            lastGoal = goal
        }
        width.t = goal

        var moving = false
        while (pendingSec >= 1f / 240f) {
            pendingSec -= 1f / 240f
            for (s in springs) {
                moving = s.step(1f / 240f) || moving
            }
        }

        val cxDp = getWidth() / d / 2f + shift.x
        val yDp = top.x
        // Volume-preserving squash & stretch + pressScale
        val pScale = pressScale.x
        val sx = (1f + squash.x.coerceIn(-0.18f, 0.18f)) * pScale
        val sy = (1f / (1f + squash.x.coerceIn(-0.18f, 0.18f))) * pScale
        val wDp = width.x * sx
        val hDp = 34f * sy

        val q = open.x
        val fullCardW = minOf(346f, resources.configuration.screenWidthDp - 20f)
        val wob = 1f + wobble.x.coerceIn(-0.14f, 0.14f)
        val cwDp = mix(wDp * 0.88f, fullCardW, q) * wob
        val chDp = maxOf(22f, mix(30f, 158f, q) * (1f / wob))
        val cyDp = mix(yDp + hDp - 30f, yDp + hDp + 16f, q)
        val gap = cyDp - (yDp + hDp)
        val touching = gap < 12f
        if (q > 0.015f && touching != connected) {
            wobble.v += if (touching) -0.4f else 0.7f
            if (touching) squash.v += 0.9f
            connected = touching
        } else if (q <= 0.015f && !opened && big) {
            post { service.size(false) }
        }

        val timeSec = (now / 1e9) % 1000.0
        val glowArgb = if (mediaSnap.hasActiveAppSession) {
            mediaSnap.accentArgb
        } else {
            val hue = 295f + 40f * sin(now / 1.2e9).toFloat()
            Color.HSVToColor(255, floatArrayOf(hue, 0.72f, 1f))
        }

        // AGSL RuntimeShader с полиномиальным smooth min (smin) между пилюлей и карточкой
        shader.setFloatUniform("size", getWidth().toFloat().coerceAtLeast(1f), getHeight().toFloat().coerceAtLeast(1f))
        shader.setFloatUniform("pillRect", cxDp * d, (yDp + hDp * 0.5f) * d, (wDp * 0.5f) * d, (hDp * 0.5f) * d)
        shader.setFloatUniform("cardRect", cxDp * d, (cyDp + chDp * 0.5f) * d, (cwDp * 0.5f) * d, (chDp * 0.5f) * d)
        shader.setFloatUniform("pillRadius", (hDp * 0.5f) * d)
        shader.setFloatUniform("cardRadius", mix(17f, 32f, clamp(q)) * d)
        shader.setFloatUniform("cardWeight", clamp(q * 1.15f))
        shader.setFloatUniform("smoothK", (24f * (1f - clamp(gap / 22f)) + 8f) * d)
        shader.setFloatUniform(
            "glowColor",
            Color.red(glowArgb) / 255f,
            Color.green(glowArgb) / 255f,
            Color.blue(glowArgb) / 255f,
            1f
        )
        shader.setFloatUniform("musicActive", if (music) 0.75f + mediaSnap.bassEnergy * 0.55f else 0f)
        shader.setFloatUniform("time", timeSec.toFloat())
        c.drawRect(0f, 0f, getWidth().toFloat(), getHeight().toFloat(), shaderPaint)

        c.save()
        c.scale(d, d)

        if (q > 0.015f) {
            val a = clamp((q - 0.5f) / 0.5f)
            if (a > 0.02f) {
                val titleText = if (music) mediaSnap.title else "Музыка на паузе"
                val subText = if (music && mediaSnap.hasActiveAppSession) {
                    "${mediaSnap.artist} • ${(if (charging) "⚡" else "")}$level%"
                } else {
                    (if (charging) "Заряжается " else "Батарея ") + "$level%"
                }
                write(c, titleText.take(26), cxDp, cyDp + 38f, 17f, Color.WHITE, a, Paint.Align.CENTER)
                write(
                    c,
                    subText.take(32),
                    cxDp,
                    cyDp + 62f,
                    13f,
                    if (charging) 0xFF30D158.toInt() else 0xFFB8C4DC.toInt(),
                    a,
                    Paint.Align.CENTER
                )

                val icons = arrayOf("«", if (music) "❚❚" else "▶", "»")
                for (i in 0..2) {
                    val bx = cxDp + (i - 1) * 78f
                    val by = cyDp + chDp - 42f
                    fill.style = Paint.Style.FILL
                    fill.color = 0x33FFFFFF
                    fill.alpha = (80 * a).toInt()
                    c.drawCircle(bx, by, 24f, fill)
                    fill.style = Paint.Style.STROKE
                    fill.strokeWidth = 1f
                    fill.color = 0x77FFFFFF
                    fill.alpha = (130 * a).toInt()
                    c.drawCircle(bx, by, 24f, fill)
                    fill.style = Paint.Style.FILL
                    write(c, icons[i], bx, by + 7f, 20f, Color.WHITE, a, Paint.Align.CENTER)
                }
            }
        }

        val mid = yDp + hDp / 2f
        val fade = clamp((wDp - 82f) / 40f)
        if (music) {
            fill.style = Paint.Style.FILL
            fill.color = glowArgb
            c.drawRoundRect(cxDp - wDp / 2f + 10f, mid - 11f, cxDp - wDp / 2f + 32f, mid + 11f, 7f, 7f, fill)
            for (i in 0 until 4) {
                val bassBoost = 1f + mediaSnap.bassEnergy * 0.65f
                val bar = (4f + 13f * abs(sin(now / 1.5e8 + i * 1.7) * cos(now / 4.2e8 + i)).toFloat() * bassBoost)
                    .coerceAtMost(20f)
                val bx = cxDp + wDp / 2f - 34f + i * 6f
                c.drawRoundRect(bx, mid - bar / 2f, bx + 3f, mid + bar / 2f, 2f, 2f, fill)
            }
        } else {
            write(c, timeFormat.format(Date()), cxDp - wDp / 2f + 12f, mid + 5f, 13f, Color.WHITE, fade, Paint.Align.LEFT)
            write(
                c,
                (if (charging) "⚡" else "") + "$level%",
                cxDp + wDp / 2f - 12f,
                mid + 5f,
                13f,
                if (charging) 0xFF30D158.toInt() else Color.WHITE,
                fade,
                Paint.Align.RIGHT
            )
        }
        // Камерный глазок
        fill.color = 0xFF0E1426.toInt()
        c.drawCircle(cxDp, mid, 5.5f, fill)
        c.restore()

        if (moving || music) {
            postInvalidateOnAnimation()
        } else {
            postInvalidateDelayed(500L)
        }
    }

    private fun dispatchMedia(code: Int) {
        val snap = PlaybackStateBus.snapshot.value
        if (snap.hasActiveAppSession) {
            val cmd = when (code) {
                KeyEvent.KEYCODE_MEDIA_NEXT -> IslandMediaCommand.NEXT
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> IslandMediaCommand.PREVIOUS
                else -> IslandMediaCommand.PLAY_PAUSE
            }
            PlaybackStateBus.sendCommand(cmd)
        } else {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val dx = (e.rawX - downX) / d
        val dy = (e.rawY - downY) / d
        when (e.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> setOpen(false)
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                pressScale.t = 0.92f
                squash.v += 1.2f
            }
            MotionEvent.ACTION_MOVE -> {
                shift.t = Motion.rubberBand(dx, 26f)
            }
            MotionEvent.ACTION_CANCEL -> {
                shift.t = 0f
                pressScale.t = 1f
            }
            MotionEvent.ACTION_UP -> {
                shift.t = 0f
                pressScale.t = 1f
                pressScale.v += 2.2f
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val x = e.x / d - getWidth() / d / 2f
                val ty = e.y / d
                when {
                    dy < -20f -> setOpen(false)
                    dy > 20f -> setOpen(true)
                    abs(dx) > 45f -> {
                        dispatchMedia(if (dx < 0f) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                        squash.v += 2.2f * sign(dx)
                    }
                    opened && ty > 54f -> {
                        if (ty > 132f) {
                            dispatchMedia(
                                when {
                                    x < -38f -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                                    x > 38f -> KeyEvent.KEYCODE_MEDIA_NEXT
                                    else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                                }
                            )
                            wobble.v += 0.7f
                            removeCallbacks(closer)
                            postDelayed(closer, 6000L)
                        } else {
                            // Нажатие по заголовку трека в острове открывает плеер
                            val intent = Intent(service, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                            runCatching { service.startActivity(intent) }
                            setOpen(false)
                        }
                    }
                    else -> setOpen(!opened)
                }
            }
        }
        invalidate()
        return true
    }
}
