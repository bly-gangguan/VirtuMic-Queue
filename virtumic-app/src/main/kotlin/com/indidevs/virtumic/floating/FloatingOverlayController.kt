package com.indidevs.virtumic.floating

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.indidevs.virtumic.domain.model.PlaylistItem
import kotlin.math.abs
import java.util.Locale

/**
 * The actual floating window: a draggable mini player with transport controls, a thin progress
 * line and an expandable panel holding the seek bar, the volume slider and the playback queue.
 *
 * It renders [FloatingPlaybackState] and forwards every user action through
 * [FloatingPlaybackBridge], so the in-app screen and the overlay can never disagree.
 */
@SuppressLint("ClickableViewAccessibility")
class FloatingOverlayController(
    private val context: Context,
    private val onClose: () -> Unit
) {

    private companion object {
        const val TAG = "FloatingOverlay"

        const val PREFS_NAME = "virtumic_floating_window"
        const val KEY_X = "window_x"
        const val KEY_Y = "window_y"
        const val KEY_EXPANDED = "window_expanded"

        const val CARD_WIDTH_DP = 344f
        const val QUEUE_ROW_DP = 44f
        const val QUEUE_MAX_DP = 192f
        const val SEEK_MAX = 1000

        const val CARD_BG = 0xFF17161B.toInt()
        const val CARD_STROKE = 0x40FFFFFF
        const val TEXT_PRIMARY = 0xFFFFFFFF.toInt()
        const val TEXT_SECONDARY = 0xB3FFFFFF.toInt()
        const val ACCENT = 0xFFD0BCFF.toInt()
    }

    private val windowManager: WindowManager = context.getSystemService(WindowManager::class.java)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val density = context.resources.displayMetrics.density

    private val layoutParams: WindowManager.LayoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = prefs.getInt(KEY_X, dp(8f))
        y = prefs.getInt(KEY_Y, dp(88f))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            fitInsetsTypes = 0
        }
    }

    /* ------------------------------- views ------------------------------- */

    private val card = LinearLayout(context)
    private val titleView = TextView(context)
    private val subtitleView = TextView(context)
    private val thinProgressView = ProgressLineView(context)
    private val expandedPanel = LinearLayout(context)

    private val playButton: ImageButton =
        iconButton(android.R.drawable.ic_media_play, 34f, "播放/暂停") {
            FloatingPlaybackBridge.togglePlayPause()
        }
    private val previousButton: ImageButton =
        iconButton(android.R.drawable.ic_media_previous, 30f, "上一首") {
            FloatingPlaybackBridge.previous()
        }
    private val nextButton: ImageButton =
        iconButton(android.R.drawable.ic_media_next, 30f, "下一首") {
            FloatingPlaybackBridge.next()
        }
    private val expandButton: ImageButton =
        iconButton(android.R.drawable.arrow_down_float, 26f, "展开控制") { setExpanded(!expanded) }
    private val closeButton: ImageButton =
        iconButton(android.R.drawable.ic_menu_close_clear_cancel, 26f, "关闭悬浮窗") { onClose() }

    private val seekBar = SeekBar(context)
    private val timeView = TextView(context)
    private val volumeBar = SeekBar(context)
    private val volumeLabel = TextView(context)
    private val queueTitle = TextView(context)
    private val queueEmptyHint = TextView(context)
    private val queueScroll = ScrollView(context)
    private val queueContainer = LinearLayout(context)

    private class QueueRow(
        val root: LinearLayout,
        val marker: TextView,
        val title: TextView
    )

    private val queueRows = mutableListOf<QueueRow>()

    /* ------------------------------- state ------------------------------- */

    private var expanded: Boolean = prefs.getBoolean(KEY_EXPANDED, false)
    private var currentIndex = 0
    private var playlistKey = Int.MIN_VALUE
    private var durationMs = 0L
    private var seekDragging = false
    private var volumeDragging = false
    private var lastPlaying = false

    init {
        buildUi()
    }

    /* ------------------------------- public ------------------------------ */

    fun show() {
        if (card.isAttachedToWindow) return
        layoutParams.width = cardWidth()
        try {
            windowManager.addView(card, layoutParams)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to add floating window", t)
            return
        }
        card.post {
            clampIntoScreen()
            updateWindow()
        }
    }

    fun hide() {
        savePosition()
        if (card.isAttachedToWindow) {
            runCatching { windowManager.removeView(card) }
        }
    }

    fun render(state: FloatingPlaybackState) {
        titleView.text = state.title
        subtitleView.text = state.subtitle

        val enabled = state.attached
        for (view in listOf(previousButton, playButton, nextButton, seekBar, volumeBar)) {
            view.isEnabled = enabled
            view.alpha = if (enabled) 1f else 0.4f
        }

        val playing = state.isStreaming && state.isPlaying
        if (playing != lastPlaying) {
            lastPlaying = playing
            playButton.setImageResource(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )
            playButton.contentDescription = if (playing) "暂停" else "播放"
        }

        durationMs = state.durationMs
        if (!seekDragging) {
            val fraction = if (durationMs > 0L) {
                (state.positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
            } else {
                0f
            }
            seekBar.progress = (fraction * SEEK_MAX).toInt()
            thinProgressView.progress = fraction
            timeView.text = "${formatTime(state.positionMs)} / ${formatTime(durationMs)}"
        }

        if (!volumeDragging) {
            val percent = (state.volume.coerceIn(0f, 1f) * 100f).toInt()
            volumeBar.progress = percent
            volumeLabel.text = "$percent%"
        }

        val newKey = state.playlist.hashCode()
        if (newKey != playlistKey) {
            playlistKey = newKey
            rebuildQueue(state.playlist)
        }
        if (state.currentIndex != currentIndex) {
            currentIndex = state.currentIndex
            updateQueueSelection()
            scrollToCurrent()
        }
    }

    fun onConfigurationChanged() {
        if (!card.isAttachedToWindow) return
        card.post {
            layoutParams.width = cardWidth()
            clampIntoScreen()
            updateWindow()
        }
    }

    /* -------------------------------- ui -------------------------------- */

    private fun buildUi() {
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(12f), dp(10f), dp(8f), dp(10f))
        card.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18f).toFloat()
            setColor(CARD_BG)
            setStroke(dp(1f), CARD_STROKE)
        }

        titleView.apply {
            text = "未在播放"
            textSize = 14f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(TEXT_PRIMARY)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        subtitleView.apply {
            text = "打开 VirtuMic 后可用"
            textSize = 11f
            setTextColor(TEXT_SECONDARY)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val titleColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        }
        titleColumn.addView(titleView)
        titleColumn.addView(subtitleView)

        val dragHandle = TextView(context).apply {
            text = "⋮"
            textSize = 18f
            setTextColor(TEXT_SECONDARY)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                dp(18f),
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6f) }
            contentDescription = "拖动悬浮窗"
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        header.addView(dragHandle)
        header.addView(titleColumn)
        header.addView(previousButton)
        header.addView(playButton)
        header.addView(nextButton)
        header.addView(expandButton)
        header.addView(closeButton)

        bindDrag(dragHandle, tapAction = { setExpanded(!expanded) })
        bindDrag(titleColumn, tapAction = { setExpanded(!expanded) })

        thinProgressView.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(2f)
        ).apply { topMargin = dp(8f) }

        buildExpandedPanel()

        card.addView(header)
        card.addView(thinProgressView)
        card.addView(expandedPanel)

        expandedPanel.visibility = if (expanded) View.VISIBLE else View.GONE
        expandButton.setImageResource(
            if (expanded) android.R.drawable.arrow_up_float else android.R.drawable.arrow_down_float
        )
    }

    private fun buildExpandedPanel() {
        expandedPanel.orientation = LinearLayout.VERTICAL
        expandedPanel.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        /* progress row */
        val seekRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2f) }
        }
        seekBar.apply {
            max = SEEK_MAX
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
            progressTintList = ColorStateList.valueOf(ACCENT)
            thumbTintList = ColorStateList.valueOf(ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(0x4DFFFFFF)
        }
        timeView.apply {
            text = "--:-- / --:--"
            textSize = 11f
            setTextColor(TEXT_SECONDARY)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                dp(78f),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        seekRow.addView(seekBar)
        seekRow.addView(timeView)

        /* volume row */
        val volumeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val volumeName = TextView(context).apply {
            text = "音量"
            textSize = 11f
            setTextColor(TEXT_SECONDARY)
        }
        volumeBar.apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
            progressTintList = ColorStateList.valueOf(ACCENT)
            thumbTintList = ColorStateList.valueOf(ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(0x4DFFFFFF)
        }
        volumeLabel.apply {
            text = "100%"
            textSize = 11f
            setTextColor(TEXT_SECONDARY)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                dp(40f),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        volumeRow.addView(volumeName)
        volumeRow.addView(volumeBar)
        volumeRow.addView(volumeLabel)

        /* queue */
        queueTitle.apply {
            text = "歌单"
            textSize = 12f
            setTextColor(TEXT_SECONDARY)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4f) }
        }
        queueEmptyHint.apply {
            text = "歌单为空，去应用里添加歌曲"
            textSize = 11f
            setTextColor(TEXT_SECONDARY)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6f)
                bottomMargin = dp(6f)
            }
        }
        queueContainer.orientation = LinearLayout.VERTICAL
        queueContainer.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        queueScroll.apply {
            isFillViewport = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(0f)
            ).apply { topMargin = dp(2f) }
        }
        queueScroll.addView(queueContainer)

        expandedPanel.addView(seekRow)
        expandedPanel.addView(volumeRow)
        expandedPanel.addView(queueTitle)
        expandedPanel.addView(queueEmptyHint)
        expandedPanel.addView(queueScroll)

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                seekDragging = true
                val preview = durationMs * progress / SEEK_MAX
                timeView.text = "${formatTime(preview)} / ${formatTime(durationMs)}"
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                seekDragging = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                if (durationMs > 0L) {
                    FloatingPlaybackBridge.seekTo(durationMs * bar.progress / SEEK_MAX)
                }
                seekDragging = false
            }
        })

        volumeBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                volumeDragging = true
                volumeLabel.text = "$progress%"
                FloatingPlaybackBridge.setVolume(progress / 100f)
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                volumeDragging = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                volumeDragging = false
            }
        })
    }

    private fun iconButton(
        iconRes: Int,
        sizeDp: Float,
        description: String,
        onClick: () -> Unit
    ): ImageButton = ImageButton(context).apply {
        setImageResource(iconRes)
        imageTintList = ColorStateList.valueOf(TEXT_PRIMARY)
        background = null
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        contentDescription = description
        setPadding(0, 0, 0, 0)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply {
            marginStart = dp(2f)
        }
        setOnClickListener { onClick() }
    }

    /* ------------------------------- queue ------------------------------- */

    private fun rebuildQueue(playlist: List<PlaylistItem>) {
        queueContainer.removeAllViews()
        queueRows.clear()

        playlist.forEachIndexed { index, item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2f), dp(6f), dp(4f), dp(6f))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener { FloatingPlaybackBridge.playIndex(index) }
            }
            val marker = TextView(context).apply {
                text = (index + 1).toString()
                textSize = 11f
                setTextColor(TEXT_SECONDARY)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    dp(22f),
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val texts = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }
            val trackTitle = TextView(context).apply {
                text = item.title
                textSize = 13f
                setTextColor(TEXT_PRIMARY)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val trackSubtitle = TextView(context).apply {
                text = item.subtitle
                textSize = 10f
                setTextColor(TEXT_SECONDARY)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            texts.addView(trackTitle)
            texts.addView(trackSubtitle)
            row.addView(marker)
            row.addView(texts)
            queueContainer.addView(row)
            queueRows.add(QueueRow(row, marker, trackTitle))
        }

        val count = playlist.size
        queueTitle.text = "歌单 · $count 首"
        queueTitle.visibility = if (count == 0) View.GONE else View.VISIBLE
        queueEmptyHint.visibility = if (count == 0) View.VISIBLE else View.GONE
        queueScroll.visibility = if (count == 0) View.GONE else View.VISIBLE
        if (count > 0) {
            val height = (count * dp(QUEUE_ROW_DP))
                .coerceAtMost(dp(QUEUE_MAX_DP))
                .coerceAtLeast(dp(48f))
            queueScroll.layoutParams = queueScroll.layoutParams.apply { this.height = height }
        }
        updateQueueSelection()
        updateWindowIfAttached()
    }

    private fun updateQueueSelection() {
        queueRows.forEachIndexed { index, row ->
            val isCurrent = index == currentIndex
            row.marker.text = if (isCurrent) "▶" else (index + 1).toString()
            row.marker.setTextColor(if (isCurrent) ACCENT else TEXT_SECONDARY)
            row.title.setTextColor(if (isCurrent) ACCENT else TEXT_PRIMARY)
        }
    }

    private fun scrollToCurrent() {
        if (!expanded) return
        val row = queueRows.getOrNull(currentIndex) ?: return
        queueScroll.post {
            val target = (row.root.top - dp(6f)).coerceAtLeast(0)
            queueScroll.smoothScrollTo(0, target)
        }
    }

    /* ------------------------------ window ------------------------------- */

    private fun setExpanded(value: Boolean) {
        if (expanded == value) return
        expanded = value
        expandedPanel.visibility = if (value) View.VISIBLE else View.GONE
        expandButton.setImageResource(
            if (value) android.R.drawable.arrow_up_float else android.R.drawable.arrow_down_float
        )
        prefs.edit().putBoolean(KEY_EXPANDED, value).apply()
        card.post {
            updateWindowIfAttached()
            if (value) scrollToCurrent()
        }
    }

    private fun bindDrag(view: View, tapAction: (() -> Unit)? = null) {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = layoutParams.x
                    startY = layoutParams.y
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        layoutParams.x = startX + dx.toInt()
                        layoutParams.y = startY + dy.toInt()
                        clampIntoScreen()
                        runCatching { windowManager.updateViewLayout(card, layoutParams) }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (dragging) savePosition() else tapAction?.invoke()
                    dragging = false
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    true
                }

                else -> false
            }
        }
    }

    private fun updateWindow() {
        updateWindowIfAttached()
    }

    private fun updateWindowIfAttached() {
        if (!card.isAttachedToWindow) return
        layoutParams.width = cardWidth()
        clampIntoScreen()
        runCatching { windowManager.updateViewLayout(card, layoutParams) }
    }

    private fun clampIntoScreen() {
        val bounds = screenBounds()
        val width = card.width.takeIf { it > 0 } ?: layoutParams.width
        val height = card.height.takeIf { it > 0 } ?: dp(56f)
        layoutParams.x = layoutParams.x.coerceIn(0, (bounds.width() - width).coerceAtLeast(0))
        layoutParams.y = layoutParams.y.coerceIn(0, (bounds.height() - height).coerceAtLeast(0))
    }

    private fun savePosition() {
        prefs.edit()
            .putInt(KEY_X, layoutParams.x)
            .putInt(KEY_Y, layoutParams.y)
            .apply()
    }

    private fun cardWidth(): Int =
        minOf(dp(CARD_WIDTH_DP), screenBounds().width() - dp(24f)).coerceAtLeast(dp(220f))

    private fun screenBounds(): Rect {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds
        } else {
            Rect(
                0,
                0,
                context.resources.displayMetrics.widthPixels,
                context.resources.displayMetrics.heightPixels
            )
        }
    }

    private fun dp(value: Float): Int = (value * density).toInt()

    private fun formatTime(ms: Long): String {
        if (ms <= 0L) return "--:--"
        val totalSeconds = ms / 1000
        return String.format(Locale.US, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
    }

    /** Two-pixel line under the header that shows playback progress while collapsed. */
    private class ProgressLineView(context: Context) : View(context) {

        private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33FFFFFF
            style = Paint.Style.FILL
        }
        private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ACCENT
            style = Paint.Style.FILL
        }

        var progress: Float = 0f
            set(value) {
                field = value.coerceIn(0f, 1f)
                invalidate()
            }

        override fun onDraw(canvas: Canvas) {
            val height = height.toFloat()
            canvas.drawRect(0f, 0f, width.toFloat(), height, backgroundPaint)
            canvas.drawRect(0f, 0f, width * progress, height, progressPaint)
        }
    }
}
