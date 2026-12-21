package com.indidevs.virtumic.ui.feature.start

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.indidevs.virtumic.data.repository.DefaultAppRepository
import com.indidevs.virtumic.data.repository.DefaultAudioMetadataRepository
import com.indidevs.virtumic.data.repository.DefaultSettingsRepository
import com.indidevs.virtumic.dependencies.VMicAppContainer
import com.indidevs.virtumic.domain.model.PlaylistItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartViewModelTest {

    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var appContainer: VMicAppContainer
    private lateinit var settingsRepository: DefaultSettingsRepository
    private lateinit var viewModel: StartViewModel

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        appContainer = VMicAppContainer(context, scope)
        settingsRepository = DefaultSettingsRepository(context)
        viewModel = StartViewModel(
            appContainer = appContainer,
            appRepository = DefaultAppRepository(context),
            audioMetadataRepository = DefaultAudioMetadataRepository(context),
            settingsRepository = settingsRepository
        )
    }

    @Test
    fun `initial uiState has null playbackError`() {
        assertNull(viewModel.uiState.value.playbackError)
    }

    @Test
    fun `error recovery callback resets isStreaming to false`() {
        // Simulate error handling / stop streaming
        viewModel.toggleStreaming(false)
        assertFalse(viewModel.uiState.value.isStreaming)
    }

    @Test
    fun `dismissError resets playbackError in uiState to null`() {
        viewModel.dismissError()
        assertNull(viewModel.uiState.value.playbackError)
    }

    @Test
    fun `toggleStreaming with an empty queue shows a hint instead of starting`() {
        viewModel.toggleStreaming(true)

        val latestToast = org.robolectric.shadows.ShadowToast.getTextOfLatestToast()
        org.junit.Assert.assertEquals("播放队列是空的，先添加歌曲", latestToast)
        assertFalse(viewModel.uiState.value.isStreaming)
        assertNull(viewModel.uiState.value.playbackError)
    }

    @Test
    fun `queue state helpers keep index inside the playlist`() {
        val a = PlaylistItem(uri = "file:///a.wav", fileName = "a.wav")
        val b = PlaylistItem(uri = "file:///b.wav", fileName = "b.wav")
        val state = StartUiState().withQueue(listOf(a, b), index = 5)

        org.junit.Assert.assertEquals(1, state.currentIndex)
        org.junit.Assert.assertTrue(state.hasPrevious)
        assertFalse(state.hasNext)
        org.junit.Assert.assertEquals("b.wav", state.fileInfo?.fileName)

        val onlyA = state.withQueue(emptyList(), index = 3)
        org.junit.Assert.assertEquals(0, onlyA.currentIndex)
        assertNull(onlyA.fileInfo)
    }
}
