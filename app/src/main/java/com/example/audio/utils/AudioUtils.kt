package com.example.audio.utils

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.text.DecimalFormat
import java.util.concurrent.TimeUnit
import android.content.ContentResolver

object AudioUtils {

    // ============= ФОРМАТИРОВАНИЕ ВРЕМЕНИ =============
    fun formatTimeMs(milliseconds: Long): String {
        val minutes = TimeUnit.MILLISECONDS.toMinutes(milliseconds)
        val seconds = TimeUnit.MILLISECONDS.toSeconds(milliseconds) % 60
        return String.format("%02d:%02d", minutes, seconds)
    }

    fun formatDurationMsToHMS(milliseconds: Long): String {
        val hours = TimeUnit.MILLISECONDS.toHours(milliseconds)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(milliseconds) % 60
        val seconds = TimeUnit.MILLISECONDS.toSeconds(milliseconds) % 60
        return if (hours > 0) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%02d:%02d", minutes, seconds)
        }
    }

    // ============= РАБОТА С ФАЙЛАМИ =============
    fun isAudioFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast(".", "").lowercase()
        return ext in listOf("mp3", "wav", "ogg", "flac", "m4a", "aac")
    }

    fun getFileNameWithoutExtension(file: File): String {
        return file.name.substringBeforeLast(".")
    }

    // ============= МЕТАДАННЫЕ (ID3) =============
    data class AudioMetadata(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val albumArt: Bitmap? = null
    )

    fun extractMetadata(context: Context, uri: Uri): AudioMetadata? {
        return try {
            MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(context, uri)

                val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?: getFileNameFromUri(context, uri)

                val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: "Unknown Artist"

                val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?: "Unknown Album"

                val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                val durationMs = durationStr?.toLongOrNull() ?: 0L

                val albumArtBytes = retriever.embeddedPicture
                val albumArt = albumArtBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }

                AudioMetadata(title, artist, album, durationMs, albumArt)
            }
        } catch (e: Exception) {
            android.util.Log.e("AudioUtils", "Failed to extract metadata", e)
            null
        }
    }

    fun extractMetadataFromAsset(context: Context, assetPath: String): AudioMetadata? {
        return try {
            context.assets.openFd(assetPath).use { fd ->
                MediaMetadataRetriever().use { retriever ->
                    retriever.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)

                    val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                        ?: assetPath.substringAfterLast("/").substringBeforeLast(".")

                    val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?: "Unknown Artist"

                    val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    val durationMs = durationStr?.toLongOrNull() ?: 0L

                    AudioMetadata(title, artist, "Assets", durationMs)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("AudioUtils", "Asset metadata failed: $assetPath", e)
            null
        }
    }

    private fun getFileNameFromUri(context: Context, uri: Uri): String {
        return if (ContentResolver.SCHEME_CONTENT == uri.scheme) {
            // Например, из MediaStore
            context.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.TITLE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0) ?: uri.lastPathSegment ?: "Unknown"
                } else {
                    uri.lastPathSegment ?: "Unknown"
                }
            } ?: uri.lastPathSegment ?: "Unknown"
        } else {
            // file:// или другие
            File(uri.path ?: "").nameWithoutExtension.ifEmpty { "Unknown" }
        }
    }

    // ============= ОБРАБОТКА АМПЛИТУДЫ / ВОЛН =============
    fun normalizeAmplitude(value: Byte): Float {
        // [-128, 127] → [0.0f, 1.0f]
        return Math.abs(value.toInt()) / 128f
    }

    fun smoothWaveform(input: ByteArray, outputSize: Int): FloatArray {
        val output = FloatArray(outputSize)
        val step = input.size / outputSize
        for (i in 0 until outputSize) {
            var sum = 0f
            val start = i * step
            val end = start + step
            for (j in start until end.coerceAtMost(input.size)) {
                sum += normalizeAmplitude(input[j])
            }
            output[i] = sum / step
        }
        return output
    }

    // ============= ИКОНКИ / ЦВЕТА ПО АУДИО =============
    fun getDominantColor(bitmap: Bitmap?, defaultColor: Int = 0xFF4285F4.toInt()): Int {
        return try {
            if (bitmap == null || bitmap.width == 0 || bitmap.height == 0) return defaultColor
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            pixels.average().toInt() // упрощённо; можно использовать Palette API для точности
        } catch (e: Exception) {
            defaultColor
        }
    }

    // ============= ПУТИ / URI =============
    fun uriToFilePath(context: Context, uri: Uri): String? {
        return if (ContentResolver.SCHEME_FILE == uri.scheme) {
            uri.path
        } else if (ContentResolver.SCHEME_CONTENT == uri.scheme) {
            val projection = arrayOf(MediaStore.Audio.Media.DATA)
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA))
                else null
            }
        } else {
            null
        }
    }

    fun getAudioThumbnail(context: Context, audioId: Long): Bitmap? {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, audioId)
        return MediaStore.Images.Thumbnails.getThumbnail(
            context.contentResolver,
            audioId,
            MediaStore.Images.Thumbnails.MINI_KIND,
            null
        )
    }
}