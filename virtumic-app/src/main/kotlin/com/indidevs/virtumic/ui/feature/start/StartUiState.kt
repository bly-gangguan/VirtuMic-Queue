package com.indidevs.virtumic.ui.feature.start

import androidx.compose.runtime.Immutable
import com.indidevs.android.privilegehub.PrivilegeProvider
import com.indidevs.virtumic.domain.model.AppSourceInfo
import com.indidevs.virtumic.domain.model.AudioSource
import com.indidevs.virtumic.domain.model.FileSourceInfo
import com.indidevs.virtumic.domain.model.PlaylistItem
import com.indidevs.virtumic.domain.model.SourceType
import com.indidevs.virtumic.domain.model.StreamingPrivilege
import com.indidevs.virtumic.ui.model.AppItem

@Immutable
data class PlaybackError(
    val summary: String,
    val technicalDetails: String? = null
)

@Immutable
data class StartUiState(
    val fileInfo: FileSourceInfo? = null,
    val appInfo: AppSourceInfo? = null,
    val availableApps: List<AppItem> = emptyList(),
    val isLoadingApps: Boolean = false,
    val selectedSourceType: SourceType = SourceType.FILE,
    val isStreaming: Boolean = false,
    val isMediaSessionConnected: Boolean = false,
    val isMediaSessionStreaming: Boolean = false,
    val showPrivilegePicker: Boolean = false,
    val privilegeMode: String = PrivilegeProvider.ID_NONE,
    val privilegeStatus: StreamingPrivilege = StreamingPrivilege.NOT_READY,
    val isAutoStartEnabled: Boolean = true,
    val playbackError: PlaybackError? = null,
    val playlist: List<PlaylistItem> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val musicVolume: Float = 1f,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false
) {
    val activeSource: AudioSource
        get() = when (selectedSourceType) {
            SourceType.FILE -> fileInfo?.let { AudioSource.File(it) }
                ?: AudioSource.None(selectedSourceType.name.lowercase())
            SourceType.APP -> appInfo?.let { AudioSource.App(it) }
                ?: AudioSource.None(selectedSourceType.name.lowercase())
            else -> AudioSource.None(selectedSourceType.name.lowercase())
        }

    val currentItem: PlaylistItem?
        get() = playlist.getOrNull(currentIndex)

    val canToggleStreaming: Boolean get() = activeSource.isReady &&
        privilegeStatus == StreamingPrivilege.READY

    fun setSourceType(type: SourceType): StartUiState =
        if (isStreaming) this else copy(selectedSourceType = type)

    fun setStreaming(enabled: Boolean): StartUiState =
        if (enabled && !canToggleStreaming) this else copy(isStreaming = enabled)

    fun clearSource(): StartUiState = if (isStreaming) {
        this
    } else {
        when (selectedSourceType) {
            SourceType.FILE -> copy(
                fileInfo = null,
                playlist = emptyList(),
                currentIndex = 0,
                isPlaying = false,
                positionMs = 0L,
                durationMs = 0L,
                hasNext = false,
                hasPrevious = false
            )
            SourceType.APP -> copy(appInfo = null)
            else -> this
        }
    }

    fun withFileInfo(info: FileSourceInfo?): StartUiState = copy(fileInfo = info)
    fun withAppInfo(info: AppSourceInfo?): StartUiState = copy(appInfo = info)
    fun withAvailableApps(apps: List<AppItem>): StartUiState = copy(availableApps = apps)
    fun withAutoStartEnabled(enabled: Boolean): StartUiState = copy(isAutoStartEnabled = enabled)
    fun withPlaybackError(error: PlaybackError?): StartUiState = copy(playbackError = error)

    fun withQueue(items: List<PlaylistItem>, index: Int = currentIndex): StartUiState {
        val safeIndex = if (items.isEmpty()) 0 else index.coerceIn(0, items.lastIndex)
        return copy(
            playlist = items,
            currentIndex = safeIndex,
            fileInfo = items.getOrNull(safeIndex)?.toFileSourceInfo(),
            hasPrevious = safeIndex > 0,
            hasNext = safeIndex < items.lastIndex,
            positionMs = 0L,
            durationMs = items.getOrNull(safeIndex)?.durationMs ?: 0L
        )
    }

    fun withPlayback(position: Long, duration: Long, playing: Boolean): StartUiState = copy(
        positionMs = position.coerceAtLeast(0L),
        durationMs = if (duration > 0L) duration else durationMs,
        isPlaying = playing
    )

    fun withIndex(index: Int): StartUiState {
        if (index !in playlist.indices) return this
        return copy(
            currentIndex = index,
            fileInfo = playlist[index].toFileSourceInfo(),
            hasPrevious = index > 0,
            hasNext = index < playlist.lastIndex,
            positionMs = 0L,
            durationMs = playlist[index].durationMs
        )
    }

    fun withVolume(volume: Float): StartUiState = copy(musicVolume = volume.coerceIn(0f, 1f))
}
