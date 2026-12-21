package com.indidevs.virtumic.data.repository

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Html
import android.util.Log
import com.indidevs.virtumic.domain.model.FileSourceInfo
import com.indidevs.virtumic.domain.repository.AudioMetadataRepository
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DefaultAudioMetadataRepository(private val context: Context) : AudioMetadataRepository {
    override suspend fun getFileSourceInfo(uri: Uri): FileSourceInfo? =
        withContext(Dispatchers.IO) {
            try {
                var fileName = "Audio File"
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && nameIndex != -1) {
                        fileName = cursor.getString(nameIndex)
                    }
                }
                fileName = fileName.unescapeHtml() ?: "Audio File"

                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, uri)

                val durationStr = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION
                )
                val duration = Duration.ofMillis(durationStr?.toLongOrNull() ?: 0L)

                val sampleRateStr = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_SAMPLERATE
                )
                val retrieverSampleRate = sampleRateStr?.toIntOrNull()
                val retrieverChannels = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_NUM_TRACKS
                )?.toIntOrNull()

                val extractorFormat = readAudioFormat(uri)
                val sampleRate = retrieverSampleRate
                    ?: extractorFormat.first
                    ?: 44100
                val channelCount = extractorFormat.second
                    ?: retrieverChannels
                    ?: 2

                val format = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_MIMETYPE
                ) ?: "audio/mpeg"

                val title = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_TITLE
                ).unescapeHtml()
                val artist = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_ARTIST
                ).unescapeHtml()
                val album = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_ALBUM
                ).unescapeHtml()

                retriever.release()

                FileSourceInfo(
                    uri = uri,
                    fileName = fileName,
                    format = format,
                    duration = duration,
                    sampleRate = sampleRate,
                    channelCount = channelCount,
                    title = title,
                    artist = artist,
                    album = album
                )
            } catch (e: Exception) {
                Log.e("AudioMetadataRepo", "Failed to get metadata for $uri", e)
                null
            }
        }

    private fun String?.unescapeHtml(): String? {
        if (this == null) return null
        return try {
            Html.fromHtml(this, Html.FROM_HTML_MODE_LEGACY).toString()
        } catch (_: Exception) {
            this
        }
    }

    /**
     * Reads the real sample rate and channel count of the first audio track.
     *
     * [MediaMetadataRetriever.METADATA_KEY_NUM_TRACKS] is the *track number tag* of the
     * album, not the channel count, so using it for the virtual-mic format produced mono
     * output for stereo files. MediaExtractor reports the actual codec format instead.
     */
    private fun readAudioFormat(uri: Uri): Pair<Int?, Int?> {
        return try {
            val extractor = android.media.MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                if (extractor.trackCount <= 0) return null to null
                val format = extractor.getTrackFormat(0)
                val sampleRate = if (format.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) {
                    format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
                } else {
                    null
                }
                val channels = if (format.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) {
                    format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                } else {
                    null
                }
                sampleRate to channels
            } finally {
                extractor.release()
            }
        } catch (e: Exception) {
            Log.w("AudioMetadataRepo", "MediaExtractor format probe failed for $uri", e)
            null to null
        }
    }
}
