package com.indidevs.virtumic.floating

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.indidevs.virtumic.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Foreground service that hosts the floating playback window.
 *
 * Kept in the same process as the app: the window only renders the state published by the running
 * `StartViewModel` through [FloatingPlaybackBridge], and every control goes back to it. That keeps
 * the overlay and the virtual-microphone pipeline on exactly the same player (no second
 * MediaController, no duplicated queue, no drift).
 */
class FloatingPlayerService : Service() {

    companion object {
        private const val TAG = "FloatingPlayerService"
        private const val CHANNEL_ID = "virtumic_floating_window"
        private const val NOTIFICATION_ID = 0x5646

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FloatingPlayerService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (t: Throwable) {
                Log.e(TAG, "startForegroundService failed, falling back to startService", t)
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingPlayerService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlay: FloatingOverlayController? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must be called before anything else can abort the service, otherwise Android raises
        // "did not then call Service.startForeground()".
        startForegroundNotification()

        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Overlay permission is missing; stopping the floating window")
            stopSelf()
            return START_NOT_STICKY
        }
        if (overlay == null) {
            val controller = FloatingOverlayController(this) { stopSelf() }
            overlay = controller
            try {
                controller.show()
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to show floating window", t)
                stopSelf()
                return START_NOT_STICKY
            }
            _isRunning.value = true
            scope.launch {
                FloatingPlaybackBridge.state.collect { state -> controller.render(state) }
            }
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.onConfigurationChanged()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        stopSelf()
    }

    override fun onDestroy() {
        _isRunning.value = false
        overlay?.hide()
        overlay = null
        scope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun startForegroundNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "悬浮窗播放控制",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "显示歌曲、音量与播放进度的悬浮窗"
                setShowBadge(false)
            }
        )

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("VirtuMic 悬浮窗")
            .setContentText("点按返回应用，拖动可移动窗口")
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        )
    }
}
