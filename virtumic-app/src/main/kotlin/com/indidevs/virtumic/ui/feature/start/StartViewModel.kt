package com.indidevs.virtumic.ui.feature.start

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.indidevs.android.privilegehub.PrivilegeEvent
import com.indidevs.android.privilegehub.PrivilegeHub
import com.indidevs.android.privilegehub.PrivilegeProvider
import com.indidevs.android.privilegehub.PrivilegeStatus
import com.indidevs.virtumic.MicApplication
import com.indidevs.virtumic.data.repository.DefaultAppRepository
import com.indidevs.virtumic.data.repository.DefaultAudioMetadataRepository
import com.indidevs.virtumic.data.repository.DefaultSettingsRepository
import com.indidevs.virtumic.dependencies.VMicAppContainer
import com.indidevs.virtumic.domain.model.PlaylistItem
import com.indidevs.virtumic.domain.model.SourceType
import com.indidevs.virtumic.domain.model.StreamingPrivilege
import com.indidevs.virtumic.domain.repository.AppRepository
import com.indidevs.virtumic.domain.repository.AudioMetadataRepository
import com.indidevs.virtumic.domain.repository.SettingsRepository
import com.indidevs.virtumic.floating.FloatingPlaybackBridge
import com.indidevs.virtumic.floating.FloatingPlaybackCommands
import com.indidevs.virtumic.floating.FloatingPlaybackState
import com.indidevs.virtumic.floating.FloatingPlayerService
import com.indidevs.virtumic.streaming.StreamingJob
import com.indidevs.virtumic.ui.model.AppItem
import com.indidevs.virtumic.ui.model.toAppSourceInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class StartViewModel(
    private val appContainer: VMicAppContainer,
    private val appRepository: AppRepository,
    private val audioMetadataRepository: AudioMetadataRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    companion object {
        private const val TAG = "StartViewModel"
        private const val POSITION_POLL_MS = 400L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY]) as MicApplication
                val container = application.appContainer
                StartViewModel(
                    container,
                    DefaultAppRepository(container.context),
                    DefaultAudioMetadataRepository(container.context),
                    DefaultSettingsRepository(container.context)
                )
            }
        }
    }

    private val _uiState = MutableStateFlow(StartUiState())
    val uiState: StateFlow<StartUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var positionJob: Job? = null
    private var currentStreamingJob: StreamingJob? = null

    private val floatingCommands = object : FloatingPlaybackCommands {
        override fun togglePlayPause() = this@StartViewModel.togglePlayPause()
        override fun playIndex(index: Int) = this@StartViewModel.playIndex(index)
        override fun next() = this@StartViewModel.next()
        override fun previous() = this@StartViewModel.previous()
        override fun seekTo(positionMs: Long) = this@StartViewModel.seekTo(positionMs)
        override fun setVolume(volume: Float) = this@StartViewModel.setMusicVolume(volume)
    }

    init {
        FloatingPlaybackBridge.attach(floatingCommands)
        viewModelScope.launch {
            _uiState.collect { state -> FloatingPlaybackBridge.publish(state.toFloatingState()) }
        }

        // Observe privilege hub state to allow streaming only when privileged mode is set.
        viewModelScope.launch {
            PrivilegeHub.state
                .map { Triple(it.selectedId, it.isAlive, it.status) }
                .distinctUntilChanged()
                .collect { (selectedId, isAlive, status) ->
                    val privilegeStatus = when (status) {
                        PrivilegeStatus.NOT_SUPPLIED -> StreamingPrivilege.NOT_READY
                        PrivilegeStatus.ACQUIRING -> StreamingPrivilege.STARTING
                        PrivilegeStatus.PROVIDED ->
                            if (isAlive) {
                                StreamingPrivilege.READY
                            } else {
                                StreamingPrivilege.NOT_READY
                            }
                    }
                    _uiState.update {
                        it.copy(
                            privilegeMode = selectedId,
                            privilegeStatus = privilegeStatus
                        )
                    }

                    if (selectedId == PrivilegeProvider.ID_NONE) {
                        _uiState.update { it.copy(showPrivilegePicker = true) }
                    }
                }
        }

        // Observe privilege events for UI feedback (Toasts)
        viewModelScope.launch {
            PrivilegeHub.events.collect { event ->
                when (event) {
                    is PrivilegeEvent.ProvisionError -> {
                        val message = "Failed to get ${event.modeId}:" +
                            (event.throwable.message ?: "Unknown error")
                        Toast.makeText(appContainer.context, message, Toast.LENGTH_LONG).show()
                    }
                    is PrivilegeEvent.PrivilegeProvided -> {
                    }
                }
            }
        }

        // Show privilege picker on first launch if no provider selected yet
        viewModelScope.launch {
            val state = PrivilegeHub.state.value
            if (state.selectedId == PrivilegeProvider.ID_NONE) {
                _uiState.update { it.copy(showPrivilegePicker = true) }
            }
        }

        // Initial settings sync + queue restore
        viewModelScope.launch {
            val savedType = settingsRepository.getSelectedSourceType()
            _uiState.update {
                it.setSourceType(savedType)
                    .withAutoStartEnabled(settingsRepository.isAutoStartEnabled())
                    .withVolume(settingsRepository.getMusicVolume())
            }

            val savedQueue = settingsRepository.getQueue()
            if (savedQueue.isNotEmpty()) {
                _uiState.update {
                    it.withQueue(savedQueue, settingsRepository.getQueueIndex())
                }
            } else {
                // Migrate the single-file selection of the stock app into the queue.
                val savedFileUri = settingsRepository.getSelectedFileUri()
                if (savedFileUri != null) {
                    addFiles(listOf(savedFileUri))
                }
            }

            val savedAppInfo = settingsRepository.getSelectedAppInfo()
            savedAppInfo?.let { info ->
                _uiState.update { it.withAppInfo(info) }
            }
        }
    }

    /* ------------------------------- queue ------------------------------- */

    fun addFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            val resolved = ArrayList<PlaylistItem>(uris.size)
            for (uri in uris) {
                runCatching {
                    appContainer.context.contentResolver.takePersistableUriPermission(uri, flags)
                }
                val info = audioMetadataRepository.getFileSourceInfo(uri) ?: continue
                resolved += PlaylistItem(
                    uri = uri.toString(),
                    fileName = info.fileName,
                    format = info.format,
                    durationMs = info.duration.toMillis(),
                    sampleRate = info.sampleRate,
                    channelCount = info.channelCount,
                    title = info.title ?: info.fileName,
                    artist = info.artist ?: ""
                )
            }
            if (resolved.isEmpty()) {
                Toast.makeText(appContainer.context, "无法读取所选音频", Toast.LENGTH_SHORT).show()
                return@launch
            }
            _uiState.update { state ->
                val merged = state.playlist + resolved
                state.copy(selectedSourceType = SourceType.FILE)
                    .withQueue(merged, state.currentIndex)
            }
            persistQueue()
        }
    }

    fun removeAt(index: Int) {
        val state = _uiState.value
        if (index !in state.playlist.indices) return
        val remaining = state.playlist.toMutableList().apply { removeAt(index) }
        if (index == state.currentIndex && state.isStreaming) {
            // Keep the player in sync when the item that is currently playing is removed.
            val nextIndex = index.coerceAtMost(remaining.lastIndex.coerceAtLeast(0))
            _uiState.update { it.withQueue(remaining, nextIndex) }
            currentStreamingJob?.selectIndex(nextIndex)
        } else {
            val nextIndex = if (index < state.currentIndex) state.currentIndex - 1
            else state.currentIndex
            _uiState.update { it.withQueue(remaining, nextIndex) }
        }
        persistQueue()
    }

    fun clearQueue() {
        if (_uiState.value.playlist.isEmpty()) return
        stopStreaming()
        _uiState.update {
            it.withQueue(emptyList(), 0)
                .copy(isPlaying = false, positionMs = 0L, durationMs = 0L)
        }
        persistQueue()
    }

    private fun persistQueue() {
        val state = _uiState.value
        viewModelScope.launch {
            settingsRepository.setQueue(state.playlist)
            settingsRepository.setQueueIndex(state.currentIndex)
        }
    }

    /* ----------------------------- transport ----------------------------- */

    fun playIndex(index: Int) {
        val state = _uiState.value
        if (index !in state.playlist.indices) return
        _uiState.update { it.withIndex(index) }
        persistQueue()
        val job = currentStreamingJob
        if (state.isStreaming && job != null) {
            job.selectIndex(index)
        } else {
            startStreaming(startIndex = index, playWhenReady = true)
        }
    }

    fun togglePlayPause() {
        val state = _uiState.value
        val job = currentStreamingJob
        if (!state.isStreaming || job == null) {
            startStreaming(startIndex = state.currentIndex, playWhenReady = true)
            return
        }
        job.playPause()
    }

    fun next() {
        currentStreamingJob?.nextTrack()
    }

    fun previous() {
        currentStreamingJob?.previousTrack()
    }

    fun seekTo(positionMs: Long) {
        currentStreamingJob?.seekTo(positionMs)
        _uiState.update { it.withPlayback(positionMs, it.durationMs, it.isPlaying) }
    }

    fun setMusicVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _uiState.update { it.withVolume(clamped) }
        currentStreamingJob?.setVolume(clamped)
        viewModelScope.launch { settingsRepository.setMusicVolume(clamped) }
    }

    /* ----------------------------- streaming ----------------------------- */

    private fun startStreaming(startIndex: Int = _uiState.value.currentIndex, playWhenReady: Boolean? = null) {
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            try {
                val state = _uiState.value
                val source = state.activeSource
                val fileQueue = if (state.selectedSourceType == SourceType.FILE) {
                    state.playlist
                } else {
                    emptyList()
                }
                if (state.selectedSourceType == SourceType.FILE && fileQueue.isEmpty()) {
                    Toast.makeText(
                        appContainer.context,
                        "播放队列是空的，先添加歌曲",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@launch
                }

                val isMatchSampleRateEnabled = settingsRepository.isMatchSampleRateEnabled()
                val isMatchChannelsEnabled = settingsRepository.isMatchChannelsEnabled()
                val preferred = settingsRepository.getPreferredFormat()
                val notifConfig = settingsRepository.getNotificationCustomization()

                val jobInstance = StreamingJob(
                    context = appContainer.context,
                    source = source,
                    serviceClass = appContainer.mediaSessionServiceClass,
                    preferredSampleRate = preferred.sampleRate,
                    preferredChannelMask = preferred.channelMask,
                    isMatchSampleRateEnabled = isMatchSampleRateEnabled,
                    isMatchChannelsEnabled = isMatchChannelsEnabled,
                    notificationConfig = notifConfig,
                    playlist = fileQueue,
                    startIndex = startIndex,
                    initialVolume = state.musicVolume,
                    onJobError = { error ->
                        handleStreamingError(
                            toastText = "Streaming failed",
                            summary = "An error occurred mid-playback.",
                            error = error
                        )
                    },
                    onJobCompleted = {
                        stopStreaming()
                        Toast.makeText(
                            appContainer.context,
                            "VirtuMic: 队列播放完成",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
                jobInstance.start(playAutomatically = playWhenReady ?: state.isAutoStartEnabled)
                currentStreamingJob = jobInstance
                _uiState.update {
                    it.setStreaming(enabled = true).copy(isPlaying = playWhenReady ?: it.isAutoStartEnabled)
                }
                startPositionPolling()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start streaming", e)
                handleStreamingError(
                    toastText = "Start failed",
                    summary = "Failed to start streaming.",
                    error = e
                )
            }
        }
    }

    private fun startPositionPolling() {
        positionJob?.cancel()
        positionJob = viewModelScope.launch {
            while (true) {
                val job = currentStreamingJob ?: break
                val snapshot = job.snapshot()
                if (snapshot != null) {
                    _uiState.update { state ->
                        val index = if (snapshot.index in state.playlist.indices) {
                            snapshot.index
                        } else {
                            state.currentIndex
                        }
                        state.copy(
                            currentIndex = index,
                            isPlaying = snapshot.isPlaying,
                            positionMs = snapshot.positionMs,
                            durationMs = if (snapshot.durationMs > 0L) {
                                snapshot.durationMs
                            } else {
                                state.durationMs
                            },
                            hasPrevious = index > 0,
                            hasNext = index < state.playlist.lastIndex,
                            fileInfo = if (state.selectedSourceType == SourceType.FILE) {
                                state.playlist.getOrNull(index)?.toFileSourceInfo()
                                    ?: state.fileInfo
                            } else {
                                state.fileInfo
                            }
                        )
                    }
                }
                delay(POSITION_POLL_MS)
            }
        }
    }

    private fun handleStreamingError(toastText: String, summary: String, error: Throwable) {
        stopStreaming()
        Toast.makeText(
            appContainer.context,
            "VirtuMic: $toastText",
            Toast.LENGTH_SHORT
        ).show()
        _uiState.update {
            it.withPlaybackError(
                PlaybackError(
                    summary = summary,
                    technicalDetails = error.message ?: error.toString()
                )
            )
        }
    }

    fun dismissError() {
        _uiState.update { it.withPlaybackError(null) }
    }

    private fun stopStreaming() {
        activeJob?.cancel()
        stopStreamingInternal()
    }

    private fun stopStreamingInternal() {
        positionJob?.cancel()
        positionJob = null
        val job = currentStreamingJob
        currentStreamingJob = null
        _uiState.update { it.setStreaming(false).copy(isPlaying = false) }
        viewModelScope.launch { runCatching { job?.stop() } }
    }

    /* ------------------------------ floating ----------------------------- */

    fun startFloatingWindow() {
        FloatingPlayerService.start(appContainer.context)
    }

    fun stopFloatingWindow() {
        FloatingPlayerService.stop(appContainer.context)
    }

    private fun StartUiState.toFloatingState(): FloatingPlaybackState {
        val item = currentItem
        val isFileSource = selectedSourceType == SourceType.FILE
        val title = when {
            !isFileSource -> appInfo?.appName ?: "应用声音转发"
            item != null -> item.title
            else -> "未在播放"
        }
        val subtitle = when {
            !isFileSource -> "转发应用声音"
            item != null -> item.subtitle
            else -> "打开 VirtuMic 后可用"
        }
        return FloatingPlaybackState(
            attached = isStreaming || (isFileSource && playlist.isNotEmpty()),
            title = title,
            subtitle = subtitle,
            isStreaming = isStreaming,
            isPlaying = isPlaying,
            playlist = if (isFileSource) playlist else emptyList(),
            currentIndex = currentIndex,
            positionMs = positionMs,
            durationMs = durationMs,
            volume = musicVolume,
            hasPrevious = hasPrevious,
            hasNext = hasNext
        )
    }

    /* ------------------------------- rest -------------------------------- */

    fun setSourceType(type: SourceType) {
        _uiState.update { it.setSourceType(type) }
        viewModelScope.launch {
            settingsRepository.setSelectedSourceType(type)
        }
    }

    fun setAutoStartEnabled(enabled: Boolean) {
        _uiState.update { it.withAutoStartEnabled(enabled) }
        viewModelScope.launch {
            settingsRepository.setAutoStartEnabled(enabled)
        }
    }

    fun toggleStreaming(enabled: Boolean) {
        if (enabled) {
            startStreaming()
        } else {
            stopStreaming()
        }
    }

    fun loadApps() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingApps = true) }
            val apps = appRepository.getInstalledApps()
            _uiState.update { it.withAvailableApps(apps).copy(isLoadingApps = false) }
        }
    }

    fun onFileSelected(uri: Uri) {
        addFiles(listOf(uri))
    }

    fun onAppSelected(app: AppItem) {
        val info = app.toAppSourceInfo()
        _uiState.update { it.withAppInfo(info) }
        viewModelScope.launch {
            settingsRepository.setSelectedAppInfo(info)
        }
    }

    fun clearSelectedSource() {
        _uiState.update { it.clearSource() }
        viewModelScope.launch {
            when (_uiState.value.selectedSourceType) {
                SourceType.FILE -> {
                    settingsRepository.setSelectedFileUri(null)
                    settingsRepository.setQueue(emptyList())
                    settingsRepository.setQueueIndex(0)
                }
                SourceType.APP -> settingsRepository.setSelectedAppInfo(null)
                else -> {
                }
            }
        }
    }

    fun triggerPrivilegeProvision(force: Boolean = false) {
        val modeId = PrivilegeHub.state.value.selectedId
        if (modeId == PrivilegeProvider.ID_NONE) {
            _uiState.update { it.copy(showPrivilegePicker = true) }
        } else {
            viewModelScope.launch {
                PrivilegeHub.provide(force = force)
            }
        }
    }

    fun onPrivilegeModeSelected(modeId: String) {
        viewModelScope.launch {
            settingsRepository.setPrivilegeMode(modeId)
            PrivilegeHub.select(modeId)
            launch { PrivilegeHub.provide() }
            _uiState.update { it.copy(showPrivilegePicker = false) }
        }
    }

    fun dismissPrivilegePicker() {
        _uiState.update { it.copy(showPrivilegePicker = false) }
    }

    fun onResume() {
        viewModelScope.launch {
            val state = PrivilegeHub.state.value
            if (state.selectedId != PrivilegeProvider.ID_NONE) {
                PrivilegeHub.provide(force = false)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        FloatingPlaybackBridge.detach(floatingCommands)
        positionJob?.cancel()
        runCatching { currentStreamingJob?.stop() }
        runCatching { FloatingPlayerService.stop(appContainer.context) }
    }
}
