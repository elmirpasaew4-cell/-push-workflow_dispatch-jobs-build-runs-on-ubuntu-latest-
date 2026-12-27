package app.island.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Генерирует 8 полноценных музыкальных WAV-треков (реальный стереозвук с басом, аккордами и арпеджио)
 * и яркие процедурные обложки 512x512 с уникальными палитрами, чтобы Media3 ExoPlayer,
 * басовый анализатор и жидкое стекло работали сразу после установки APK без внешних файлов.
 */
object DemoAudioLibrary {

    private data class SynthSpec(
        val id: String,
        val title: String,
        val artist: String,
        val album: String,
        val bpm: Float,
        val rootHz: Double,
        val chordRatios: DoubleArray,
        val durationSec: Int,
        val palette: List<Color>,
        val seed: Int
    )

    private val specs = listOf(
        SynthSpec(
            id = "demo_1",
            title = "Liquid Horizon",
            artist = "Aether Drift",
            album = "Refractions Vol. I",
            bpm = 122f,
            rootHz = 110.0,
            chordRatios = doubleArrayOf(1.0, 1.189, 1.498, 1.782),
            durationSec = 24,
            palette = listOf(Color(0xFF38BDF8), Color(0xFF6366F1), Color(0xFFF472B6), Color(0xFF0EA5E9)),
            seed = 11
        ),
        SynthSpec(
            id = "demo_2",
            title = "Prismatic Rain",
            artist = "Kuro Glass",
            album = "Caustics",
            bpm = 116f,
            rootHz = 98.0,
            chordRatios = doubleArrayOf(1.0, 1.26, 1.498, 1.888),
            durationSec = 24,
            palette = listOf(Color(0xFFFB7185), Color(0xFFF59E0B), Color(0xFF8B5CF6), Color(0xFFEC4899)),
            seed = 23
        ),
        SynthSpec(
            id = "demo_3",
            title = "Mercury Pulse",
            artist = "Sora & Vex",
            album = "Zero Viscosity",
            bpm = 128f,
            rootHz = 123.47,
            chordRatios = doubleArrayOf(1.0, 1.189, 1.498, 2.0),
            durationSec = 22,
            palette = listOf(Color(0xFF2DD4BF), Color(0xFF3B82F6), Color(0xFFA855F7), Color(0xFF22D3EE)),
            seed = 37
        ),
        SynthSpec(
            id = "demo_4",
            title = "Velvet Gravity",
            artist = "Nocturne Lab",
            album = "Midnight Lens",
            bpm = 104f,
            rootHz = 87.31,
            chordRatios = doubleArrayOf(1.0, 1.26, 1.498, 1.782),
            durationSec = 26,
            palette = listOf(Color(0xFFC084FC), Color(0xFFF43F5E), Color(0xFF312E81), Color(0xFFE879F9)),
            seed = 49
        ),
        SynthSpec(
            id = "demo_5",
            title = "Solaris Drift",
            artist = "Helios Wave",
            album = "Amber Glow",
            bpm = 120f,
            rootHz = 130.81,
            chordRatios = doubleArrayOf(1.0, 1.26, 1.498, 1.888),
            durationSec = 24,
            palette = listOf(Color(0xFFFBBF24), Color(0xFFFB923C), Color(0xFFEF4444), Color(0xFFD946EF)),
            seed = 61
        ),
        SynthSpec(
            id = "demo_6",
            title = "Deep Fresnel",
            artist = "Optik Youth",
            album = "Submerged",
            bpm = 126f,
            rootHz = 103.83,
            chordRatios = doubleArrayOf(1.0, 1.189, 1.498, 1.782),
            durationSec = 22,
            palette = listOf(Color(0xFF10B981), Color(0xFF06B6D4), Color(0xFF2563EB), Color(0xFF34D399)),
            seed = 73
        ),
        SynthSpec(
            id = "demo_7",
            title = "Chromatic Echoes",
            artist = "Nadia K.",
            album = "Spectrum Tape",
            bpm = 112f,
            rootHz = 146.83,
            chordRatios = doubleArrayOf(1.0, 1.189, 1.498, 1.888),
            durationSec = 25,
            palette = listOf(Color(0xFFF472B6), Color(0xFF60A5FA), Color(0xFF34D399), Color(0xFFA78BFA)),
            seed = 89
        ),
        SynthSpec(
            id = "demo_8",
            title = "Glass Cathedral",
            artist = "Tide & Sine",
            album = "Harmonic Fields",
            bpm = 96f,
            rootHz = 82.41,
            chordRatios = doubleArrayOf(1.0, 1.26, 1.498, 2.0),
            durationSec = 26,
            palette = listOf(Color(0xFF818CF8), Color(0xFF2DD4BF), Color(0xFFF97316), Color(0xFF38BDF8)),
            seed = 97
        )
    )

    suspend fun loadOrCreateTracks(context: Context): List<Track> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "island_demo_audio").apply { mkdirs() }
        specs.map { spec ->
            val wavFile = File(dir, "${spec.id}_v2.wav")
            if (!wavFile.exists() || wavFile.length() < 44_100L) {
                synthesizeWav(wavFile, spec)
            }
            Track(
                id = spec.id,
                title = spec.title,
                artist = spec.artist,
                album = spec.album,
                durationMs = spec.durationSec * 1000L,
                uri = Uri.fromFile(wavFile),
                bpm = spec.bpm,
                palette = spec.palette,
                artwork = renderArtworkBitmap(spec),
                isLocalDeviceFile = false
            )
        }
    }

    private fun synthesizeWav(file: File, spec: SynthSpec) {
        val sampleRate = 22050
        val channels = 2
        val totalSamples = sampleRate * spec.durationSec
        val dataBytes = totalSamples * channels * 2
        val beatSec = 60.0 / spec.bpm
        val twoPi = 2.0 * PI

        BufferedOutputStream(FileOutputStream(file), 65536).use { out ->
            // WAV header (44 bytes)
            fun writeStr(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
            fun writeIntLE(v: Int) {
                out.write(v and 0xFF)
                out.write((v shr 8) and 0xFF)
                out.write((v shr 16) and 0xFF)
                out.write((v shr 24) and 0xFF)
            }
            fun writeShortLE(v: Int) {
                out.write(v and 0xFF)
                out.write((v shr 8) and 0xFF)
            }

            writeStr("RIFF")
            writeIntLE(36 + dataBytes)
            writeStr("WAVE")
            writeStr("fmt ")
            writeIntLE(16)
            writeShortLE(1) // PCM
            writeShortLE(channels)
            writeIntLE(sampleRate)
            writeIntLE(sampleRate * channels * 2)
            writeShortLE(channels * 2)
            writeShortLE(16)
            writeStr("data")
            writeIntLE(dataBytes)

            val buf = ByteArray(4096)
            var idx = 0
            val chordProgression = doubleArrayOf(1.0, 0.8909, 0.7937, 0.9438)

            for (i in 0 until totalSamples) {
                val t = i.toDouble() / sampleRate
                val beatPos = t / beatSec
                val beatFrac = beatPos - kotlin.math.floor(beatPos)
                val barIdx = (kotlin.math.floor(beatPos / 4.0).toInt()) % chordProgression.size
                val progMul = chordProgression[barIdx]

                // 1. Punchy sub-bass kick on every beat
                val kickEnv = exp(-beatFrac * 9.5)
                val kickFreq = 48.0 + 95.0 * exp(-beatFrac * 24.0)
                val kick = sin(twoPi * kickFreq * beatFrac * beatSec) * kickEnv * 0.42

                // 2. Warm analog bassline
                val subStep = (kotlin.math.floor(beatPos * 2.0).toInt()) % 4
                val bassMult = if (subStep == 3) 1.5 else 1.0
                val bassHz = spec.rootHz * 0.5 * progMul * bassMult
                val bassEnv = 0.55 + 0.45 * exp(-((beatPos * 2.0) % 1.0) * 4.0)
                val bass = (sin(twoPi * bassHz * t) * 0.7 + sin(twoPi * bassHz * 2.0 * t) * 0.25) * bassEnv * 0.26

                // 3. Shimmering stereo pad chord
                var padL = 0.0
                var padR = 0.0
                val lfo = 0.85 + 0.15 * sin(twoPi * 0.25 * t)
                for (n in spec.chordRatios.indices) {
                    val f = spec.rootHz * 2.0 * progMul * spec.chordRatios[n]
                    val detune = 1.0 + (n - 1.5) * 0.0022
                    padL += sin(twoPi * f * t) * 0.085
                    padR += sin(twoPi * f * detune * t + 0.4 * n) * 0.085
                }
                padL *= lfo
                padR *= lfo

                // 4. Crisp 16th-note liquid arpeggio
                val arpStep = kotlin.math.floor(beatPos * 4.0).toInt()
                val arpFrac = (beatPos * 4.0) - arpStep
                val arpNote = spec.chordRatios[(arpStep + spec.seed) % spec.chordRatios.size]
                val arpOct = if ((arpStep / 4) % 2 == 0) 4.0 else 6.0
                val arpHz = spec.rootHz * arpOct * progMul * arpNote
                val arpEnv = exp(-arpFrac * 8.0) * 0.14
                val pan = 0.5 + 0.4 * sin(arpStep * 0.7)
                val arpVal = sin(twoPi * arpHz * t) * arpEnv

                // Smooth fade in/out to avoid loop clicks
                val edgeGain = when {
                    t < 0.15 -> t / 0.15
                    t > spec.durationSec - 0.35 -> ((spec.durationSec - t) / 0.35).coerceAtLeast(0.0)
                    else -> 1.0
                }

                val left = ((kick + bass + padL + arpVal * pan) * edgeGain).coerceIn(-0.96, 0.96)
                val right = ((kick + bass + padR + arpVal * (1.0 - pan)) * edgeGain).coerceIn(-0.96, 0.96)

                val lShort = (left * 32767.0).toInt()
                val rShort = (right * 32767.0).toInt()

                buf[idx++] = (lShort and 0xFF).toByte()
                buf[idx++] = ((lShort shr 8) and 0xFF).toByte()
                buf[idx++] = (rShort and 0xFF).toByte()
                buf[idx++] = ((rShort shr 8) and 0xFF).toByte()

                if (idx >= buf.size) {
                    out.write(buf, 0, idx)
                    idx = 0
                }
            }
            if (idx > 0) {
                out.write(buf, 0, idx)
            }
        }
    }

    private fun renderArtworkBitmap(spec: SynthSpec): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        val c0 = spec.palette[0].toArgb()
        val c1 = spec.palette[1].toArgb()
        val c2 = spec.palette[2].toArgb()
        val c3 = spec.palette[3].toArgb()

        p.shader = LinearGradient(
            0f, 0f, size.toFloat(), size.toFloat(),
            intArrayOf(0xFF0A0D1A.toInt(), c1, c0),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)

        // Glowing organic glass spheres on artwork
        val blobs = listOf(
            Triple(0.28f, 0.32f, c2),
            Triple(0.74f, 0.28f, c0),
            Triple(0.65f, 0.76f, c3),
            Triple(0.24f, 0.72f, c1)
        )
        blobs.forEachIndexed { idx, (fx, fy, col) ->
            val angle = (spec.seed * 0.7 + idx * 1.4).toFloat()
            val cx = size * (fx + 0.08f * cos(angle))
            val cy = size * (fy + 0.08f * sin(angle))
            val r = size * (0.38f + (idx % 2) * 0.12f)
            p.shader = RadialGradient(
                cx, cy, r,
                intArrayOf((col and 0x00FFFFFF) or 0xDD000000.toInt(), (col and 0x00FFFFFF) or 0x00000000),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawCircle(cx, cy, r, p)
        }

        // Crisp luminous orbital rings for high-contrast lens refraction demonstration
        p.shader = null
        p.style = Paint.Style.STROKE
        for (ring in 1..4) {
            p.strokeWidth = (5f - ring * 0.7f).coerceAtLeast(1.5f)
            p.color = (0x55FFFFFF).toInt()
            val cx = size * (0.5f + 0.08f * cos(spec.seed + ring.toFloat()))
            val cy = size * (0.5f + 0.08f * sin(spec.seed + ring.toFloat()))
            c.drawCircle(cx, cy, size * (0.12f + ring * 0.095f), p)
        }

        // Specular center droplet highlight
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            size * 0.42f, size * 0.38f, size * 0.22f,
            intArrayOf(0xAAFFFFFF.toInt(), 0x22FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(size * 0.45f, size * 0.42f, size * 0.22f, p)
        return bmp
    }
}
