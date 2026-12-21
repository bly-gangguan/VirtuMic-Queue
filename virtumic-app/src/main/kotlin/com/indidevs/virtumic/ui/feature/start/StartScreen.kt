package com.indidevs.virtumic.ui.feature.start

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.indidevs.virtumic.domain.model.AudioSource
import com.indidevs.virtumic.domain.model.PlaylistItem
import com.indidevs.virtumic.domain.model.SourceType
import com.indidevs.virtumic.domain.model.StreamingPrivilege
import com.indidevs.virtumic.floating.FloatingPlayerService
import com.indidevs.virtumic.ui.component.AppPicker
import com.indidevs.virtumic.ui.component.EnableStreamingToggle
import com.indidevs.virtumic.ui.component.ErrorDialog
import com.indidevs.virtumic.ui.component.OptionToggleCard
import com.indidevs.virtumic.ui.component.PrivilegeModePicker
import com.indidevs.virtumic.ui.component.SourceCard
import com.indidevs.virtumic.ui.component.SourceSelector
import com.indidevs.virtumic.ui.theme.spacing
import java.util.Locale

@Composable
fun StartScreen(
    modifier: Modifier = Modifier,
    columns: Int = 2,
    viewModel: StartViewModel = viewModel(factory = StartViewModel.Factory)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val audioSourceSpecs = remember {
        listOf(
            SourceSpec(SourceType.FILE, Icons.Default.MusicNote),
            SourceSpec(SourceType.APP, Icons.Default.Apps)
        )
    }

    var showAppPicker by rememberSaveable { mutableStateOf(value = false) }

    val addTracksLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (!uris.isNullOrEmpty()) {
            viewModel.addFiles(uris)
        }
    }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val onSelectClick = {
        if (uiState.selectedSourceType == SourceType.FILE) {
            addTracksLauncher.launch(arrayOf("audio/*"))
        } else {
            viewModel.loadApps()
            showAppPicker = true
        }
    }

    val queueSection: @Composable () -> Unit = {
        if (uiState.selectedSourceType == SourceType.FILE) {
            QueueSection(
                playlist = uiState.playlist,
                currentIndex = uiState.currentIndex,
                isPlaying = uiState.isPlaying,
                positionMs = uiState.positionMs,
                durationMs = uiState.durationMs,
                volume = uiState.musicVolume,
                hasPrevious = uiState.hasPrevious,
                hasNext = uiState.hasNext,
                onAddClick = { addTracksLauncher.launch(arrayOf("audio/*")) },
                onClearClick = viewModel::clearQueue,
                onPlayIndex = viewModel::playIndex,
                onRemove = viewModel::removeAt,
                onTogglePlayPause = viewModel::togglePlayPause,
                onNext = viewModel::next,
                onPrevious = viewModel::previous,
                onSeek = viewModel::seekTo,
                onVolume = viewModel::setMusicVolume
            )
        }
    }

    StartScreenContent(
        isLandscape = isLandscape,
        audioSourceSpecs = audioSourceSpecs,
        selectedSourceType = uiState.selectedSourceType,
        isStreaming = uiState.isStreaming,
        canEnable = uiState.canToggleStreaming,
        isAutoStartEnabled = uiState.isAutoStartEnabled,
        privilegeStatus = uiState.privilegeStatus,
        activeSource = uiState.activeSource,
        columns = columns,
        queueSection = queueSection,
        onSourceTypeSelect = viewModel::setSourceType,
        onSelectClick = onSelectClick,
        onClearClick = viewModel::clearSelectedSource,
        onToggleStreaming = viewModel::toggleStreaming,
        onAutoStartToggle = viewModel::setAutoStartEnabled,
        onProvidePrivilegeClick = viewModel::triggerPrivilegeProvision,
        modifier = modifier
    )

    if (showAppPicker) {
        AppPicker(
            apps = uiState.availableApps,
            isLoading = uiState.isLoadingApps,
            onAppSelected = { viewModel.onAppSelected(it) },
            onDismiss = { showAppPicker = false }
        )
    }

    if (uiState.showPrivilegePicker) {
        PrivilegeModePicker(
            currentMode = uiState.privilegeMode,
            onModeSelected = viewModel::onPrivilegeModeSelected,
            onDismiss = viewModel::dismissPrivilegePicker
        )
    }

    uiState.playbackError?.let { error ->
        ErrorDialog(
            summary = error.summary,
            technicalDetails = error.technicalDetails,
            onDismiss = viewModel::dismissError
        )
    }
}

@Composable
private fun StartScreenContent(
    isLandscape: Boolean,
    audioSourceSpecs: List<SourceSpec>,
    selectedSourceType: SourceType,
    isStreaming: Boolean,
    canEnable: Boolean,
    isAutoStartEnabled: Boolean,
    privilegeStatus: StreamingPrivilege,
    activeSource: AudioSource,
    columns: Int,
    queueSection: @Composable () -> Unit,
    onSourceTypeSelect: (SourceType) -> Unit,
    onSelectClick: () -> Unit,
    onClearClick: () -> Unit,
    onToggleStreaming: (Boolean) -> Unit,
    onAutoStartToggle: (Boolean) -> Unit,
    onProvidePrivilegeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = MaterialTheme.spacing.medium
    val contentModifier = modifier
        .fillMaxSize()
        .padding(
            start = if (isLandscape) MaterialTheme.spacing.small else MaterialTheme.spacing.large,
            top = MaterialTheme.spacing.large,
            end = MaterialTheme.spacing.large,
            bottom = MaterialTheme.spacing.large
        )

    val indicators = @Composable {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.Start),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StateIndicator(
                label = "Privilege Host",
                color = when (privilegeStatus) {
                    StreamingPrivilege.READY -> Color.Green
                    StreamingPrivilege.STARTING -> Color.Yellow
                    else -> Color.Red
                }
            )
            Spacer(modifier = Modifier.weight(1f))
            FloatingWindowButton()
        }
    }

    if (isLandscape) {
        Row(
            modifier = contentModifier,
            horizontalArrangement = Arrangement.spacedBy(spacing)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                indicators()
                Spacer(modifier = Modifier.weight(1f))
                SourceGrid(
                    audioSourceSpecs = audioSourceSpecs,
                    selectedSourceType = selectedSourceType,
                    isStreaming = isStreaming,
                    columns = columns,
                    onSourceTypeSelect = onSourceTypeSelect,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.weight(1f))
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(spacing)
            ) {
                SourceSelector(
                    activeSource = activeSource,
                    enabled = !isStreaming,
                    onSelectClick = onSelectClick,
                    onClearClick = onClearClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
                OptionToggleCard(
                    label = "Play right away",
                    checked = isAutoStartEnabled,
                    onCheckedChange = onAutoStartToggle,
                    enabled = !isStreaming,
                    modifier = Modifier.fillMaxWidth()
                )

                val showToggle = privilegeStatus != StreamingPrivilege.NOT_READY

                if (showToggle) {
                    EnableStreamingToggle(
                        isStreamingActive = isStreaming,
                        isInteractive = canEnable,
                        onToggle = onToggleStreaming,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Button(
                        onClick = onProvidePrivilegeClick,
                        enabled = true,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (privilegeStatus == StreamingPrivilege.STARTING) {
                            HardwareFrameSpinner(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(MaterialTheme.spacing.medium))
                        }
                        Text("Provide privilege to stream")
                    }
                }
            }
        }
    } else {
        Column(
            modifier = contentModifier
        ) {
            indicators()
            Spacer(modifier = Modifier.weight(1f))
            SourceGrid(
                audioSourceSpecs = audioSourceSpecs,
                selectedSourceType = selectedSourceType,
                isStreaming = isStreaming,
                columns = columns,
                onSourceTypeSelect = onSourceTypeSelect,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.size(spacing))
            ActionControls(
                activeSource = activeSource,
                isStreaming = isStreaming,
                canEnable = canEnable,
                isAutoStartEnabled = isAutoStartEnabled,
                onAutoStartToggle = onAutoStartToggle,
                privilegeStatus = privilegeStatus,
                onSelectClick = onSelectClick,
                onClearClick = onClearClick,
                onToggleStreaming = onToggleStreaming,
                onProvidePrivilegeClick = onProvidePrivilegeClick,
                queueSection = queueSection,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun FloatingWindowButton() {
    val context = LocalContext.current
    val isRunning by FloatingPlayerService.isRunning.collectAsState()
    var pendingPermission by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, pendingPermission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pendingPermission) {
                pendingPermission = false
                if (Settings.canDrawOverlays(context)) {
                    FloatingPlayerService.start(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    TextButton(
        onClick = {
            if (isRunning) {
                FloatingPlayerService.stop(context)
            } else if (!Settings.canDrawOverlays(context)) {
                pendingPermission = true
                permissionLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } else {
                FloatingPlayerService.start(context)
            }
        }
    ) {
        Text(if (isRunning) "关闭悬浮窗" else "悬浮窗")
    }
}

@Composable
private fun QueueSection(
    playlist: List<PlaylistItem>,
    currentIndex: Int,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    volume: Float,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onAddClick: () -> Unit,
    onClearClick: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onVolume: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = MaterialTheme.spacing.small
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (playlist.isEmpty()) "播放队列" else "播放队列 · ${playlist.size} 首",
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = onAddClick) { Text("添加歌曲") }
            if (playlist.isNotEmpty()) {
                TextButton(onClick = onClearClick) { Text("清空") }
            }
        }

        if (playlist.isEmpty()) {
            Text(
                text = "还没有歌曲，点“添加歌曲”选择音频文件",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }

        val listScroll = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 168.dp)
                .verticalScroll(listScroll)
        ) {
            playlist.forEachIndexed { index, item ->
                val isCurrent = index == currentIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayIndex(index) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isCurrent) "▶" else "${index + 1}",
                        modifier = Modifier.width(24.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Text(
                            text = item.subtitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onRemove(index) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "移除",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        val maxDuration = durationMs.coerceAtLeast(1L)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(
                        (positionMs.toFloat() / maxDuration.toFloat()).coerceIn(0f, 1f)
                    )
                    .height(3.dp)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = formatTime(positionMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = formatTime(durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        var dragValue by remember { mutableStateOf<Float?>(null) }
        val seekValue = (dragValue ?: positionMs.toFloat()).coerceIn(0f, maxDuration.toFloat())
        Slider(
            value = seekValue,
            onValueChange = { dragValue = it },
            onValueChangeFinished = {
                dragValue?.let { onSeek(it.toLong()) }
                dragValue = null
            },
            valueRange = 0f..maxDuration.toFloat(),
            enabled = durationMs > 0L
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onPrevious, enabled = hasPrevious) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "上一首")
            }
            IconButton(onClick = onTogglePlayPause, enabled = playlist.isNotEmpty()) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "暂停" else "播放",
                    modifier = Modifier.size(32.dp)
                )
            }
            IconButton(onClick = onNext, enabled = hasNext) {
                Icon(Icons.Default.SkipNext, contentDescription = "下一首")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.VolumeUp,
                contentDescription = "音量",
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(4.dp))
            Slider(
                value = volume.coerceIn(0f, 1f),
                onValueChange = onVolume,
                valueRange = 0f..1f,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${(volume.coerceIn(0f, 1f) * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(38.dp)
            )
        }
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0L) return "--:--"
    val totalSeconds = ms / 1000
    return String.format(Locale.US, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
}

@Composable
private fun StateIndicator(label: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)
    ) {
        Canvas(modifier = Modifier.size(20.dp)) {
            drawCircle(color = color)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall
        )
    }
}

@Composable
private fun SourceGrid(
    audioSourceSpecs: List<SourceSpec>,
    selectedSourceType: SourceType,
    isStreaming: Boolean,
    columns: Int,
    onSourceTypeSelect: (SourceType) -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = MaterialTheme.spacing.medium
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) {
        audioSourceSpecs.chunked(columns).forEach { rowSpecs ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing)
            ) {
                rowSpecs.forEach { spec ->
                    SourceCard(
                        name = spec.type.displayName,
                        icon = spec.icon,
                        isSelected = selectedSourceType == spec.type,
                        enabled = !isStreaming,
                        onSelect = { onSourceTypeSelect(spec.type) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - rowSpecs.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ActionControls(
    activeSource: AudioSource,
    isStreaming: Boolean,
    canEnable: Boolean,
    isAutoStartEnabled: Boolean,
    onAutoStartToggle: (Boolean) -> Unit,
    privilegeStatus: StreamingPrivilege,
    onSelectClick: () -> Unit,
    onClearClick: () -> Unit,
    onToggleStreaming: (Boolean) -> Unit,
    onProvidePrivilegeClick: () -> Unit,
    queueSection: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = MaterialTheme.spacing.medium
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) {
        SourceSelector(
            activeSource = activeSource,
            enabled = !isStreaming,
            onSelectClick = onSelectClick,
            onClearClick = onClearClick,
            modifier = Modifier.fillMaxWidth()
        )

        queueSection()

        OptionToggleCard(
            label = "Play right away",
            checked = isAutoStartEnabled,
            onCheckedChange = onAutoStartToggle,
            enabled = !isStreaming,
            modifier = Modifier.fillMaxWidth()
        )

        val showToggle = privilegeStatus != StreamingPrivilege.NOT_READY

        if (showToggle) {
            EnableStreamingToggle(
                isStreamingActive = isStreaming,
                isInteractive = canEnable,
                onToggle = onToggleStreaming,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Button(
                onClick = onProvidePrivilegeClick,
                enabled = true,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (privilegeStatus == StreamingPrivilege.STARTING) {
                    HardwareFrameSpinner(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(MaterialTheme.spacing.medium))
                }
                Text("Provide privilege to stream")
            }
        }
    }
}

/**
 * A spinner that bypasses system animation scales by manually driving rotation
 * from the Hardware Monotonic Frame Clock. This is guaranteed to spin as long
 * as the UI thread is processing frames.
 */
@Composable
private fun HardwareFrameSpinner(modifier: Modifier = Modifier, color: Color) {
    val frameTime by produceState(0L) {
        while (true) {
            withFrameMillis { value = it }
        }
    }

    Canvas(modifier = modifier) {
        val rotation = (frameTime % 1000) / 1000f * 360f
        val strokeWidth = 2.dp.toPx()
        drawArc(
            color = color,
            startAngle = rotation,
            sweepAngle = 270f,
            useCenter = false,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            size = Size(size.width - strokeWidth, size.height - strokeWidth)
        )
    }
}

private data class SourceSpec(val type: SourceType, val icon: ImageVector)
