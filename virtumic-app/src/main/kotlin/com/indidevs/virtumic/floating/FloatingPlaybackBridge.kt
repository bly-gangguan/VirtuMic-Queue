package com.indidevs.virtumic.floating

import com.indidevs.virtumic.domain.model.PlaylistItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Snapshot of the app playback state that the floating window renders.
 *
 * The queue/transport still belongs to [com.indidevs.virtumic.ui.feature.start.StartViewModel];
 * this is a read-only projection plus a command channel, so the overlay never owns a second
 * player and can never drift from the in-app UI.
 */
data class FloatingPlaybackState(
    val attached: Boolean = false,
    val title: String = "未在播放",
    val subtitle: String = "打开 VirtuMic 后可用",
    val isStreaming: Boolean = false,
    val isPlaying: Boolean = false,
    val playlist: List<PlaylistItem> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 1f,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false
)

/** Commands the floating window can send back to the running [StartViewModel]. */
interface FloatingPlaybackCommands {
    fun togglePlayPause()
    fun playIndex(index: Int)
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun setVolume(volume: Float)
}

/**
 * Process-wide bridge between the app UI (producer) and the overlay service (consumer).
 *
 * Both live in the same process: the overlay is only useful while the virtual-mic session that
 * the ViewModel owns is alive, so sharing the ViewModel state is both simpler and safer than
 * opening a second MediaController (which would spin up an idle media session of its own).
 */
object FloatingPlaybackBridge {

    private val _state = MutableStateFlow(FloatingPlaybackState())
    val state: StateFlow<FloatingPlaybackState> = _state.asStateFlow()

    @Volatile
    private var commands: FloatingPlaybackCommands? = null

    fun attach(handler: FloatingPlaybackCommands) {
        commands = handler
    }

    fun detach(handler: FloatingPlaybackCommands) {
        if (commands === handler) commands = null
    }

    fun publish(state: FloatingPlaybackState) {
        _state.value = state
    }

    fun togglePlayPause() {
        commands?.togglePlayPause()
    }

    fun playIndex(index: Int) {
        commands?.playIndex(index)
    }

    fun next() {
        commands?.next()
    }

    fun previous() {
        commands?.previous()
    }

    fun seekTo(positionMs: Long) {
        commands?.seekTo(positionMs)
    }

    fun setVolume(volume: Float) {
        commands?.setVolume(volume)
    }
}
