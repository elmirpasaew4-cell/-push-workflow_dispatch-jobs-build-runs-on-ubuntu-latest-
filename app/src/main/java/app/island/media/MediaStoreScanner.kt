package app.island.media

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore
import android.util.Size
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Сканер локальной медиатеки устройства через MediaStore (Android 13+, READ_MEDIA_AUDIO).
 * Извлекает обложки и 4 доминантных цвета через AndroidX Palette для текучего фона.
 */
object MediaStoreScanner {

    suspend fun scanDeviceAudio(context: Context, limit: Int = 80): List<Track> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val tracks = mutableListOf<Track>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 5000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            resolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)

                while (cursor.moveToNext() && tracks.size < limit) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Без названия"
                    val artist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Неизвестный артист"
                    val album = cursor.getString(albumCol)?.takeIf { it.isNotBlank() } ?: "Локальная музыка"
                    val duration = cursor.getLong(durCol).coerceAtLeast(1000L)

                    val art: Bitmap? = runCatching {
                        resolver.loadThumbnail(uri, Size(512, 512), null)
                    }.getOrNull()

                    val palette = extractPalette(art)
                    tracks += Track(
                        id = "local_$id",
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = duration,
                        uri = uri,
                        bpm = 118f,
                        palette = palette,
                        artwork = art,
                        isLocalDeviceFile = true
                    )
                }
            }
        }
        tracks
    }

    fun extractPalette(bitmap: Bitmap?): List<Color> {
        if (bitmap == null) return Track.DefaultPalette
        val p = Palette.from(bitmap).maximumColorCount(12).generate()
        val c0 = Color(p.getVibrantColor(0xFF38BDF8.toInt()))
        val c1 = Color(p.getLightVibrantColor(0xFF818CF8.toInt()))
        val c2 = Color(p.getDarkVibrantColor(0xFFEC4899.toInt()))
        val c3 = Color(p.getMutedColor(0xFF14B8A6.toInt()))
        return listOf(c0, c1, c2, c3)
    }
}
