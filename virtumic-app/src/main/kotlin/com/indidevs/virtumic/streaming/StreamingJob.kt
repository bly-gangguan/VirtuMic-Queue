package com.indidevs.virtumic.streaming

import android.content.ComponentName
import android.content.Context
import android.media.AudioFormat
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.MoreExecutors
import com.indidevs.virtumic.domain.model.AppSourceInfo
import com.indidevs.virtumic.domain.model.AudioSource
import com.indidevs.virtumic.domain.model.FileSourceInfo
import com.indidevs.virtumic.domain.model.PlaylistItem
import com.indidevs.virtumic.domain.repository.NotificationCustomizationConfig
import com.indidevs.virtumic.domain.repository.SettingsRepository
import com.indidevs.virtumic.service.model.AudioConfig
import com.indidevs.virtumic.service.session.VMicServiceContract
import java.util.concurrent.ExecutionException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Snapshot of the player state that the app UI and the floating window render. */
data class PlaybackSnapshot(
    val index: Int = 0,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isEnded: Boolean = false,
    val mediaCount: Int = 0
)

/**
 * Owns the [MediaController] connection to the privileged media session.
 *
 * File playback is submitted as a full media3 playlist (one item per queue entry), so
 * auto-advance, next/previous and seeking are handled by ExoPlayer itself instead of a
 * hand-rolled index machine.
 */
class StreamingJob(
    private val context: Context,
    private val source: AudioSource,
    private val serviceClass: Class<*>,
    private val preferredSampleRate: Int = SettingsRepository.DEFAULT_SAMPLE_RATE,
    private val preferredChannelMask: Int = SettingsRepository.DEFAULT_CHANNEL_MASK,
    private val isMatchSampleRateEnabled: Boolean = true,
    private val isMatchChannelsEnabled: Boolean = true,
    private val notificationConfig: NotificationCustomizationConfig =
        NotificationCustomizationConfig(),
    private val playlist: List<PlaylistItem> = emptyList(),
    private val startIndex: Int = 0,
    private val initialVolume: Float = 1f,
    private val onJobError: (Throwable) -> Unit = {},
    private val onJobCompleted: () -> Unit = {}
) {
    companion object {
        private const val TAG = "VMicStreamingJob"
    }

    private var mediaController: MediaController? = null

    /** True when the active session is playing the in-app file queue. */
    val isQueuePlayback: Boolean
        get() = source is AudioSource.File && playlist.isNotEmpty()

    internal val playerListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            Log.e(TAG, "MediaController player error", error)
            onJobError(error)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                Log.i(TAG, "Playback completed naturally")
                onJobCompleted()
            }
        }
    }

    /**
     * Starts the streaming job and suspends until the MediaController is connected and playing.
     */
    suspend fun start(playAutomatically: Boolean = true) {
        try {
            when (source) {
                is AudioSource.File ->
                    if (playlist.isNotEmpty()) {
                        startFileQueue(playAutomatically)
                    } else {
                        startFileStream(source.info, playAutomatically)
                    }
                is AudioSource.App -> startAppStream(source.info, playAutomatically)
                else -> throw IllegalArgumentException(
                    "Unsupported source type: ${source::class.simpleName}"
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start streaming job", e)
            throw e
        }
    }

    fun stop() {
        Log.i(TAG, "Stopping streaming job...")
        try {
            mediaController?.stop()
            mediaController?.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping media controller", e)
        } finally {
            mediaController = null
        }
    }

    /* ----------------------------- transport ---------------------------- */

    fun playPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            if (controller.playbackState == Player.STATE_ENDED) {
                controller.seekToDefaultPosition()
            }
            controller.play()
        }
    }

    fun selectIndex(index: Int) {
        val controller = mediaController ?: return
        if (index !in 0 until controller.mediaItemCount) return
        controller.seekToDefaultPosition(index)
        controller.play()
    }

    fun nextTrack() {
        val controller = mediaController ?: return
        controller.seekToNextMediaItem()
        controller.play()
    }

    fun previousTrack() {
        val controller = mediaController ?: return
        controller.seekToPreviousMediaItem()
        controller.play()
    }

    fun seekTo(positionMs: Long) {
        mediaController?.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun setVolume(volume: Float) {
        mediaController?.volume = volume.coerceIn(0f, 1f)
    }

    fun snapshot(): PlaybackSnapshot? {
        val controller = mediaController ?: return null
        val duration = controller.duration
        return PlaybackSnapshot(
            index = controller.currentMediaItemIndex,
            isPlaying = controller.isPlaying,
            positionMs = controller.currentPosition.coerceAtLeast(0L),
            durationMs = if (duration > 0L) duration else 0L,
            isEnded = controller.playbackState == Player.STATE_ENDED,
            mediaCount = controller.mediaItemCount
        )
    }

    /* --------------------------- item building -------------------------- */

    private fun preferredFormat(): AudioFormat = AudioFormat.Builder()
        .setSampleRate(preferredSampleRate)
        .setChannelMask(preferredChannelMask)
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .build()

    private fun buildItem(
        uri: Uri,
        title: String,
        artist: String,
        artBytes: ByteArray? = null,
        micFormat: AudioFormat,
        targetPresets: IntArray = intArrayOf()
    ): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
        if (artBytes != null) {
            metadataBuilder.setArtworkData(artBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }
        val metadata = metadataBuilder
            .setExtras(
                Bundle().apply {
                    putParcelable(
                        VMicServiceContract.EXTRA_AUDIO_CONFIG,
                        AudioConfig(format = micFormat, targetPresets = targetPresets) as Parcelable
                    )
                }
            )
            .build()
        return MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }

    /** Mic format for one file, mirroring the format matching settings. */
    private fun fileMicFormat(info: FileSourceInfo): AudioFormat {
        val sampleRate = if (isMatchSampleRateEnabled && info.sampleRate > 0) {
            info.sampleRate
        } else {
            preferredSampleRate
        }
        val channelCount = if (isMatchChannelsEnabled && info.channelCount > 0) {
            info.channelCount
        } else {
            if (preferredChannelMask == AudioFormat.CHANNEL_OUT_MONO) 1 else 2
        }
        val channelMask = if (channelCount == 1) {
            AudioFormat.CHANNEL_OUT_MONO
        } else {
            AudioFormat.CHANNEL_OUT_STEREO
        }
        return AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(channelMask)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
    }

    private fun buildFileItem(info: FileSourceInfo): MediaItem {
        val micFormat = fileMicFormat(info)
        val titleText = NotificationFormatter.formatTitle(
            notificationConfig.fileTitle,
            info,
            null,
            micFormat,
            notificationConfig.fileArtist
        )
        val artistText = NotificationFormatter.formatArtist(
            notificationConfig.fileArtist,
            info,
            null,
            micFormat,
            notificationConfig.fileTitle
        )
        return buildItem(
            uri = info.uri,
            title = titleText,
            artist = artistText,
            micFormat = micFormat
        )
    }

    /* ---------------------------- connection ---------------------------- */

    private suspend fun connectAndStream(
        playAutomatically: Boolean,
        logTag: String,
        startIndex: Int = 0,
        mediaItemsProvider: () -> List<MediaItem>
    ): Unit = suspendCancellableCoroutine { continuation ->
        Log.i(TAG, "Starting MediaController connection for $logTag")

        val sessionToken = SessionToken(
            context,
            ComponentName(context, serviceClass)
        )

        val connectionHints = Bundle().apply {
            putString(
                VMicServiceContract.CONNECTION_HINT_MIC_ID,
                VMicServiceContract.DEFAULT_MIC_ID
            )
        }

        val controllerFuture = MediaController.Builder(context, sessionToken)
            .setConnectionHints(connectionHints)
            .buildAsync()

        controllerFuture.addListener(
            {
                try {
                    val controller = Futures.getDone(controllerFuture)
                    mediaController = controller
                    controller.addListener(playerListener)

                    val mediaItems = mediaItemsProvider()
                    if (mediaItems.isEmpty()) {
                        throw IllegalStateException("No media item to play")
                    }
                    val index = startIndex.coerceIn(0, mediaItems.lastIndex)

                    controller.apply {
                        setMediaItems(mediaItems, index, 0L)
                        volume = initialVolume.coerceIn(0f, 1f)
                        prepare()
                        if (playAutomatically) {
                            play()
                        }
                    }

                    Log.i(TAG, "MediaController connected and play requested: $logTag")
                    if (continuation.isActive) continuation.resume(Unit)
                } catch (e: ExecutionException) {
                    val cause = e.cause ?: e
                    Log.e(TAG, "MediaController connection failed ($logTag)", cause)
                    if (continuation.isActive) continuation.resumeWithException(cause)
                } catch (e: Exception) {
                    Log.e(TAG, "Unexpected error during MediaController setup ($logTag)", e)
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            },
            MoreExecutors.directExecutor()
        )

        continuation.invokeOnCancellation {
            controllerFuture.cancel(true)
            mediaController?.release()
        }
    }

    private suspend fun startAppStream(info: AppSourceInfo, playAutomatically: Boolean) {
        connectAndStream(playAutomatically, "App ${info.appName}") {
            val preferred = preferredFormat()
            val titleText = NotificationFormatter.formatTitle(
                notificationConfig.appTitle,
                null,
                info,
                preferred,
                notificationConfig.appArtist
            )
            val artistText = NotificationFormatter.formatArtist(
                notificationConfig.appArtist,
                null,
                info,
                preferred,
                notificationConfig.appTitle
            )

            listOf(
                buildItem(
                    uri = Uri.parse("appaudio://capture?pkg=${info.packageName}"),
                    title = titleText,
                    artist = artistText,
                    artBytes = info.iconBytes,
                    micFormat = preferred
                )
            )
        }
    }

    private suspend fun startFileStream(info: FileSourceInfo, playAutomatically: Boolean) {
        connectAndStream(playAutomatically, "File ${info.fileName}") {
            listOf(buildFileItem(info))
        }
    }

    private suspend fun startFileQueue(playAutomatically: Boolean) {
        connectAndStream(
            playAutomatically = playAutomatically,
            logTag = "Queue(${playlist.size})",
            startIndex = startIndex
        ) {
            playlist.map { buildFileItem(it.toFileSourceInfo()) }
        }
    }
}
