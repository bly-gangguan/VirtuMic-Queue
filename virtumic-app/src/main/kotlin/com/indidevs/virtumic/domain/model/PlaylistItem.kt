package com.indidevs.virtumic.domain.model

import android.net.Uri
import java.time.Duration
import java.util.Locale

/**
 * One entry of the playback queue.
 *
 * Everything needed to rebuild both a [FileSourceInfo] (for the in-app source card and the
 * notification) and a media3 [androidx.media3.common.MediaItem] (for the mic format extras)
 * is kept here, so an item can be restored from preferences without touching the file system.
 */
data class PlaylistItem(
    val uri: String,
    val fileName: String,
    val format: String = "",
    val durationMs: Long = 0L,
    val sampleRate: Int = 0,
    val channelCount: Int = 2,
    val title: String = fileName,
    val artist: String = ""
) {
    /** Secondary line shown in the floating window queue. */
    val subtitle: String
        get() = when {
            artist.isNotBlank() -> artist
            sampleRate > 0 -> String.format(
                Locale.US,
                "%.1f kHz · %dch",
                sampleRate / 1000f,
                channelCount
            )
            else -> fileName
        }

    fun toFileSourceInfo(): FileSourceInfo = FileSourceInfo(
        uri = Uri.parse(uri),
        fileName = fileName,
        format = format,
        duration = Duration.ofMillis(durationMs),
        sampleRate = sampleRate,
        channelCount = channelCount,
        title = title,
        artist = artist
    )

    fun sameAs(other: PlaylistItem): Boolean = uri == other.uri
}
