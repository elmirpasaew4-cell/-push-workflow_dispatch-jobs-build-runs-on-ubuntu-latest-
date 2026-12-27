package app.island.media

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.media.audiofx.Visualizer
import android.provider.Settings
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.island.IslandService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Центральный контроллер плеера: управляет Media3 ExoPlayer (и MediaSessionService),
 * реальным системным AudioManager, 5-полосным Equalizer, FFT/beat анализатором баса,
 * плейлистом (поиск, лайки, перестановка, свайп, shuffle, repeat) и шиной Динамического Острова.
 */
@Stable
class LiquidPlayerController(
    private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var localExoPlayer: ExoPlayer? = null
    private var mediaController: MediaController? = null
    private val activePlayer: Player?
        get() = mediaController ?: localExoPlayer

    private var visualizer: Visualizer? = null
    private var equalizer: Equalizer? = null

    val tracks = mutableStateListOf<Track>()
    var currentIndex by mutableIntStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(true)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(24_000L)
        private set

    var shuffleEnabled by mutableStateOf(false)
        private set
    var repeatMode by mutableStateOf(RepeatModeState.ALL)
        private set

    var likedIds by mutableStateOf(setOf("demo_1", "demo_3"))
        private set

    var volumeFraction by mutableFloatStateOf(readSystemVolume())
        private set

    /** Живые данные для фонового шейдера и дыхания обложки (обновляются без рекомпозиций в draw). */
    var bassEnergy by mutableFloatStateOf(0f)
        private set
    var beatPulse by mutableFloatStateOf(0f)
        private set
    private var liveFftBass: Float = -1f

    /** 5 полос эквалайзера в диапазоне 0f..1f (0.5f = 0 dB). */
    val eqBands = mutableStateListOf(0.58f, 0.52f, 0.48f, 0.56f, 0.62f)
    var activeEqPreset by mutableIntStateOf(0)
        private set

    var searchQuery by mutableStateOf("")
    var trackChangeDirection by mutableIntStateOf(1)
        private set

    private var positionTickerJob: Job? = null
    private var commandJob: Job? = null

    val currentTrack: Track?
        get() = tracks.getOrNull(currentIndex)

    val filteredTracks: List<Track>
        get() {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) return tracks
            return tracks.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
        }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
            publishToIsland()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val p = activePlayer ?: return
            val idx = p.currentMediaItemIndex
            if (idx in tracks.indices) {
                currentIndex = idx
                durationMs = p.duration.takeIf { it > 0L } ?: tracks[idx].durationMs
                publishToIsland()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val p = activePlayer ?: return
            if (playbackState == Player.STATE_READY) {
                isLoading = false
                if (p.duration > 0L) durationMs = p.duration
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            errorMessage = "Ошибка декодирования: ${error.errorCodeName}"
            isPlaying = false
        }
    }

    init {
        initPlayerAndLibrary()
        observeIslandCommands()
    }

    private fun initPlayerAndLibrary() {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val exo = ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        exo.repeatMode = Player.REPEAT_MODE_ALL
        exo.addListener(playerListener)
        localExoPlayer = exo
        attachAudioEffects(exo.audioSessionId)

        // Подключаем фоновый MediaSessionService асинхронно (если система разрешает запуск)
        runCatching {
            val token = SessionToken(context, ComponentName(context, LiquidPlaybackService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            future.addListener({
                runCatching {
                    val controller = future.get()
                    if (tracks.isNotEmpty() && mediaController == null) {
                        val wasPlaying = localExoPlayer?.isPlaying == true
                        val savedPos = localExoPlayer?.currentPosition ?: 0L
                        val savedIdx = currentIndex.coerceIn(0, tracks.lastIndex)
                        localExoPlayer?.pause()
                        localExoPlayer?.removeListener(playerListener)
                        mediaController = controller
                        controller.addListener(playerListener)
                        syncMediaItems(controller, savedIdx, savedPos, autoPlay = wasPlaying)
                    }
                }
            }, ContextCompat.getMainExecutor(context))
        }

        scope.launch {
            isLoading = true
            errorMessage = null
            val demo = DemoAudioLibrary.loadOrCreateTracks(context)
            val local = if (hasAudioPermission()) {
                MediaStoreScanner.scanDeviceAudio(context)
            } else {
                emptyList()
            }
            val combined = local + demo
            tracks.clear()
            tracks.addAll(combined)
            currentIndex = 0
            durationMs = tracks.firstOrNull()?.durationMs ?: 24_000L
            activePlayer?.let { p ->
                syncMediaItems(p, startIndex = 0, startPositionMs = 0L, autoPlay = false)
            }
            isLoading = false
            publishToIsland()
            startRealtimeLoops()
        }
    }

    private fun syncMediaItems(
        player: Player,
        startIndex: Int,
        startPositionMs: Long,
        autoPlay: Boolean
    ) {
        if (tracks.isEmpty()) return
        val items = tracks.map { track ->
            MediaItem.Builder()
                .setMediaId(track.id)
                .setUri(track.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setAlbumTitle(track.album)
                        .build()
                )
                .build()
        }
        player.setMediaItems(items, startIndex.coerceIn(0, items.lastIndex), startPositionMs)
        player.shuffleModeEnabled = shuffleEnabled
        player.repeatMode = when (repeatMode) {
            RepeatModeState.OFF -> Player.REPEAT_MODE_OFF
            RepeatModeState.ALL -> Player.REPEAT_MODE_ALL
            RepeatModeState.ONE -> Player.REPEAT_MODE_ONE
        }
        player.prepare()
        if (autoPlay) player.play()
    }

    private fun observeIslandCommands() {
        commandJob?.cancel()
        commandJob = scope.launch {
            PlaybackStateBus.commands.collect { cmd ->
                when (cmd) {
                    IslandMediaCommand.PLAY_PAUSE -> togglePlayPause()
                    IslandMediaCommand.NEXT -> nextTrack()
                    IslandMediaCommand.PREVIOUS -> previousTrack()
                }
            }
        }
    }

    private fun startRealtimeLoops() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            var phase = 0f
            while (isActive) {
                val p = activePlayer
                if (p != null) {
                    positionMs = p.currentPosition.coerceAtLeast(0L)
                    if (p.duration > 0L) durationMs = p.duration
                }
                val track = currentTrack
                if (isPlaying && track != null) {
                    val bpm = track.bpm.coerceIn(70f, 180f)
                    val beatSec = 60f / bpm
                    val posSec = positionMs / 1000f
                    val beatFrac = (posSec / beatSec) % 1f
                    val syntheticKick = exp(-beatFrac * 7.5f)
                    val subGroove = (0.5f + 0.5f * sin(posSec * PI.toFloat() * 2f / beatSec)) * 0.28f
                    val targetBass = if (liveFftBass >= 0f) {
                        (liveFftBass * 0.72f + syntheticKick * 0.45f).coerceIn(0f, 1f)
                    } else {
                        (syntheticKick * 0.85f + subGroove).coerceIn(0f, 1f)
                    }
                    bassEnergy += (targetBass - bassEnergy) * 0.28f
                    beatPulse = beatFrac
                } else {
                    phase += 0.025f
                    val idleBreath = (0.06f + 0.04f * sin(phase)).coerceAtLeast(0f)
                    bassEnergy += (idleBreath - bassEnergy) * 0.1f
                }

                // Периодически синхронизируем громкость и бас для системного острова
                volumeFraction = readSystemVolume()
                publishToIsland()
                delay(28L)
            }
        }
    }

    private fun attachAudioEffects(sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId <= 0) return
        runCatching {
            equalizer?.release()
            equalizer = Equalizer(0, sessionId).apply {
                enabled = true
            }
            applyEqualizerBands()
        }
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            runCatching {
                visualizer?.release()
                visualizer = Visualizer(sessionId).apply {
                    captureSize = Visualizer.getCaptureSizeRange()[0]
                    setDataCaptureListener(
                        object : Visualizer.OnDataCaptureListener {
                            override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, rate: Int) = Unit
                            override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) {
                                if (fft == null || fft.size < 16) return
                                var sum = 0f
                                // Первые 6 бинов — суббас и бас (20..180 Гц)
                                for (k in 2 until 14 step 2) {
                                    val re = fft[k].toFloat()
                                    val im = fft[k + 1].toFloat()
                                    sum += hypot(re, im)
                                }
                                liveFftBass = (sum / 320f).coerceIn(0f, 1f)
                            }
                        },
                        Visualizer.getMaxCaptureRate() / 2,
                        false,
                        true
                    )
                    enabled = true
                }
            }
        }
    }

    fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun rescanDeviceAudio() {
        scope.launch {
            isLoading = true
            errorMessage = null
            val local = if (hasAudioPermission()) {
                MediaStoreScanner.scanDeviceAudio(context)
            } else {
                emptyList()
            }
            val demo = DemoAudioLibrary.loadOrCreateTracks(context)
            val combined = local + demo
            val playingNow = isPlaying
            tracks.clear()
            tracks.addAll(combined)
            currentIndex = 0
            activePlayer?.let { syncMediaItems(it, 0, 0L, playingNow) }
            isLoading = false
            publishToIsland()
        }
    }

    fun togglePlayPause() {
        val p = activePlayer ?: return
        if (tracks.isEmpty()) return
        if (p.isPlaying) {
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) {
                p.prepare()
            }
            p.play()
        }
    }

    fun playTrackAt(index: Int) {
        if (index !in tracks.indices) return
        trackChangeDirection = if (index >= currentIndex) 1 else -1
        currentIndex = index
        durationMs = tracks[index].durationMs
        positionMs = 0L
        val p = activePlayer ?: return
        if (p.mediaItemCount != tracks.size) {
            syncMediaItems(p, index, 0L, autoPlay = true)
        } else {
            p.seekTo(index, 0L)
            p.play()
        }
        publishToIsland()
    }

    fun playTrackById(id: String) {
        val idx = tracks.indexOfFirst { it.id == id }
        if (idx >= 0) playTrackAt(idx)
    }

    fun nextTrack() {
        if (tracks.isEmpty()) return
        trackChangeDirection = 1
        val nextIdx = if (shuffleEnabled && tracks.size > 1) {
            (tracks.indices - currentIndex).random()
        } else {
            (currentIndex + 1) % tracks.size
        }
        playTrackAt(nextIdx)
    }

    fun previousTrack() {
        if (tracks.isEmpty()) return
        if (positionMs > 4000L) {
            seekTo(0L)
            return
        }
        trackChangeDirection = -1
        val prevIdx = if (currentIndex - 1 < 0) tracks.lastIndex else currentIndex - 1
        playTrackAt(prevIdx)
    }

    fun seekTo(targetMs: Long) {
        val clamped = targetMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
        positionMs = clamped
        activePlayer?.seekTo(clamped)
    }

    fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        activePlayer?.shuffleModeEnabled = shuffleEnabled
    }

    fun cycleRepeatMode() {
        repeatMode = when (repeatMode) {
            RepeatModeState.OFF -> RepeatModeState.ALL
            RepeatModeState.ALL -> RepeatModeState.ONE
            RepeatModeState.ONE -> RepeatModeState.OFF
        }
        activePlayer?.repeatMode = when (repeatMode) {
            RepeatModeState.OFF -> Player.REPEAT_MODE_OFF
            RepeatModeState.ALL -> Player.REPEAT_MODE_ALL
            RepeatModeState.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    fun toggleLike(trackId: String = currentTrack?.id ?: "") {
        if (trackId.isEmpty()) return
        likedIds = if (trackId in likedIds) likedIds - trackId else likedIds + trackId
    }

    fun isLiked(trackId: String? = currentTrack?.id): Boolean =
        trackId != null && trackId in likedIds

    fun setVolume(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        volumeFraction = clamped
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val targetStep = (clamped * max).toInt().coerceIn(0, max)
        runCatching {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
        }
        activePlayer?.volume = (0.15f + clamped * 0.85f).coerceIn(0f, 1f)
    }

    private fun readSystemVolume(): Float {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }

    fun moveTrack(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex || fromIndex !in tracks.indices || toIndex !in tracks.indices) return
        val moved = tracks.removeAt(fromIndex)
        tracks.add(toIndex, moved)
        currentIndex = when {
            currentIndex == fromIndex -> toIndex
            fromIndex < currentIndex && toIndex >= currentIndex -> currentIndex - 1
            fromIndex > currentIndex && toIndex <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }
        activePlayer?.let { p ->
            if (p.mediaItemCount == tracks.size) {
                p.moveMediaItem(fromIndex, toIndex)
            }
        }
    }

    fun removeTrack(trackId: String) {
        val idx = tracks.indexOfFirst { it.id == trackId }
        if (idx < 0 || tracks.size <= 1) return
        tracks.removeAt(idx)
        activePlayer?.let { p ->
            if (idx < p.mediaItemCount) p.removeMediaItem(idx)
        }
        if (currentIndex >= tracks.size) {
            currentIndex = tracks.lastIndex.coerceAtLeast(0)
        }
    }

    fun queueNext(trackId: String) {
        val idx = tracks.indexOfFirst { it.id == trackId }
        if (idx < 0) return
        val target = (currentIndex + 1).coerceAtMost(tracks.lastIndex)
        if (idx != target && idx != currentIndex) {
            moveTrack(idx, target)
        }
    }

    fun updateEqBand(bandIndex: Int, normalized: Float) {
        if (bandIndex !in eqBands.indices) return
        eqBands[bandIndex] = normalized.coerceIn(0f, 1f)
        applyEqualizerBands()
    }

    fun applyEqPreset(presetIdx: Int) {
        activeEqPreset = presetIdx
        val targets = when (presetIdx) {
            0 -> listOf(0.58f, 0.52f, 0.48f, 0.56f, 0.62f) // Liquid Studio
            1 -> listOf(0.84f, 0.72f, 0.48f, 0.52f, 0.58f) // Sub Bass
            2 -> listOf(0.42f, 0.50f, 0.68f, 0.72f, 0.60f) // Vocal Crystal
            3 -> listOf(0.70f, 0.55f, 0.42f, 0.68f, 0.80f) // Prism Club
            else -> listOf(0.50f, 0.50f, 0.50f, 0.50f, 0.50f) // Flat
        }
        targets.forEachIndexed { i, v -> eqBands[i] = v }
        applyEqualizerBands()
    }

    private fun applyEqualizerBands() {
        val eq = equalizer ?: return
        runCatching {
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val count = eq.numberOfBands.toInt().coerceAtMost(eqBands.size)
            for (b in 0 until count) {
                val lvl = (minMb + (maxMb - minMb) * eqBands[b]).toInt().toShort()
                eq.setBandLevel(b.toShort(), lvl)
            }
        }
    }

    fun triggerSimulatedError(message: String? = "Не удалось прочитать аудиопоток. Потяните вниз или нажмите «Повторить».") {
        errorMessage = message
    }

    fun clearErrorAndReload() {
        errorMessage = null
        if (tracks.isEmpty()) {
            rescanDeviceAudio()
        }
    }

    fun isAccessibilityIslandEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val expected = ComponentName(context, IslandService::class.java).flattenToString()
        val shortExpected = "${context.packageName}/${IslandService::class.java.name}"
        return enabled.contains(expected, ignoreCase = true) ||
            enabled.contains(shortExpected, ignoreCase = true) ||
            enabled.contains("IslandService", ignoreCase = true)
    }

    private fun publishToIsland() {
        val t = currentTrack
        PlaybackStateBus.publishPlayback(
            IslandMediaSnapshot(
                isPlaying = isPlaying,
                title = t?.title ?: "Сейчас играет",
                artist = t?.artist ?: "Island Liquid",
                accentArgb = (t?.palette?.firstOrNull() ?: Track.DefaultPalette.first()).toArgb(),
                bassEnergy = bassEnergy,
                hasActiveAppSession = tracks.isNotEmpty()
            )
        )
    }

    fun release() {
        positionTickerJob?.cancel()
        commandJob?.cancel()
        runCatching { visualizer?.release() }
        runCatching { equalizer?.release() }
        mediaController?.removeListener(playerListener)
        mediaController?.release()
        localExoPlayer?.removeListener(playerListener)
        localExoPlayer?.release()
        scope.cancel()
    }
}
