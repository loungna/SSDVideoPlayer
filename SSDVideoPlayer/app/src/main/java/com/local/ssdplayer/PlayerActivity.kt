package com.local.ssdplayer

import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import java.io.File
import java.util.Locale

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    private data class AudioOption(
        val label: String,
        val group: TrackGroup,
        val index: Int
    )

    companion object {
        const val EXTRA_VIDEO_PATH = "extra_video_path"
        const val EXTRA_START_POSITION_MS = "extra_start_position_ms"
        private const val OVERLAY_HIDE_DELAY_MS = 6000L
        private const val SEEK_STEP_SHORT_MS = 10_000L
        private const val SEEK_STEP_LONG_MS = 30_000L
        private const val SUB_DELAY_STEP_MS = 500L
    }

    private lateinit var prefs: PlaybackPrefs
    private lateinit var playerView: PlayerView
    private lateinit var overlayContainer: LinearLayout
    private lateinit var tvVideoTitle: TextView
    private lateinit var tvSubtitleStatus: TextView
    private lateinit var tvSeekFeedback: TextView
    private lateinit var tvCurrentTime: TextView
    private lateinit var tvTotalTime: TextView
    private lateinit var seekBar: SeekBar

    private lateinit var btnPlayPause: Button
    private lateinit var btnBack10: Button
    private lateinit var btnFwd30: Button
    private lateinit var btnAudio: Button
    private lateinit var btnSubtitles: Button
    private lateinit var btnSubSizeDown: Button
    private lateinit var btnSubSizeUp: Button
    private lateinit var btnSubDelayMinus: Button
    private lateinit var btnSubDelayPlus: Button
    private lateinit var btnSubEncoding: Button
    private lateinit var btnResize: Button

    private var player: ExoPlayer? = null
    private lateinit var trackSelector: DefaultTrackSelector

    private lateinit var videoFile: File
    private var activeExternalSrt: File? = null
    private var externalSrtDisabled = false
    private var subtitleDelayMs = 0L
    private var subtitleEncodingMode = SubtitleEncodingMode.AUTO
    private var startPositionMs = 0L
    private var userIsScrubbing = false

    private val handler = Handler(Looper.getMainLooper())
    private val hideOverlayRunnable = Runnable { hideOverlay() }
    private val hideFeedbackRunnable = Runnable { tvSeekFeedback.visibility = View.GONE }

    private val progressUpdater = object : Runnable {
        override fun run() {
            updateProgressUi()
            val p = player
            if (p != null && p.isPlaying && p.duration > 0L) {
                prefs.saveProgress(videoFile, p.currentPosition, p.duration)
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)

        val path = intent.getStringExtra(EXTRA_VIDEO_PATH)
        if (path.isNullOrBlank() || !File(path).exists()) {
            Toast.makeText(this, "ไม่พบไฟล์วิดีโอ", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        videoFile = File(path)
        startPositionMs = intent.getLongExtra(EXTRA_START_POSITION_MS, 0L)

        prefs = PlaybackPrefs(this)
        subtitleEncodingMode = prefs.subtitleEncodingMode
        activeExternalSrt = SubtitleHelper.findBestMatchingSubtitle(videoFile)

        bindViews()
        setupBackHandling()
        initPlayer()
        showOverlay(autoHide = true)
    }

    private fun bindViews() {
        playerView = findViewById(R.id.playerView)
        overlayContainer = findViewById(R.id.overlayContainer)
        tvVideoTitle = findViewById(R.id.tvVideoTitle)
        tvSubtitleStatus = findViewById(R.id.tvSubtitleStatus)
        tvSeekFeedback = findViewById(R.id.tvSeekFeedback)
        tvCurrentTime = findViewById(R.id.tvCurrentTime)
        tvTotalTime = findViewById(R.id.tvTotalTime)
        seekBar = findViewById(R.id.seekBar)

        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnBack10 = findViewById(R.id.btnBack10)
        btnFwd30 = findViewById(R.id.btnFwd30)
        btnAudio = findViewById(R.id.btnAudio)
        btnSubtitles = findViewById(R.id.btnSubtitles)
        btnSubSizeDown = findViewById(R.id.btnSubSizeDown)
        btnSubSizeUp = findViewById(R.id.btnSubSizeUp)
        btnSubDelayMinus = findViewById(R.id.btnSubDelayMinus)
        btnSubDelayPlus = findViewById(R.id.btnSubDelayPlus)
        btnSubEncoding = findViewById(R.id.btnSubEncoding)
        btnResize = findViewById(R.id.btnResize)

        tvVideoTitle.text = videoFile.name
        playerView.resizeMode = prefs.resizeMode
        applySubtitleStyle()
        updateResizeLabel()

        btnPlayPause.setOnClickListener {
            togglePlayPause()
            scheduleOverlayHide()
        }
        btnBack10.setOnClickListener {
            seekBy(-SEEK_STEP_SHORT_MS)
            scheduleOverlayHide()
        }
        btnFwd30.setOnClickListener {
            seekBy(SEEK_STEP_LONG_MS)
            scheduleOverlayHide()
        }
        btnAudio.setOnClickListener { showAudioTrackDialog() }
        btnSubtitles.setOnClickListener { showSubtitleDialog() }
        btnSubSizeDown.setOnClickListener {
            prefs.subtitleSizeSp = prefs.subtitleSizeSp - 2f
            applySubtitleStyle()
            showTransientMessage("ขนาดซับ: ${prefs.subtitleSizeSp.toInt()} sp")
            scheduleOverlayHide()
        }
        btnSubSizeUp.setOnClickListener {
            prefs.subtitleSizeSp = prefs.subtitleSizeSp + 2f
            applySubtitleStyle()
            showTransientMessage("ขนาดซับ: ${prefs.subtitleSizeSp.toInt()} sp")
            scheduleOverlayHide()
        }
        btnSubDelayMinus.setOnClickListener {
            subtitleDelayMs -= SUB_DELAY_STEP_MS
            reloadWithCurrentPosition()
            showTransientMessage("ดีเลย์ซับ: ${formatDelay(subtitleDelayMs)}")
            scheduleOverlayHide()
        }
        btnSubDelayPlus.setOnClickListener {
            subtitleDelayMs += SUB_DELAY_STEP_MS
            reloadWithCurrentPosition()
            showTransientMessage("ดีเลย์ซับ: ${formatDelay(subtitleDelayMs)}")
            scheduleOverlayHide()
        }
        btnSubEncoding.setOnClickListener {
            val modes = SubtitleEncodingMode.entries
            val nextIdx = (modes.indexOf(subtitleEncodingMode) + 1) % modes.size
            subtitleEncodingMode = modes[nextIdx]
            prefs.subtitleEncodingMode = subtitleEncodingMode
            reloadWithCurrentPosition()
            showTransientMessage("รหัสซับ: ${subtitleEncodingMode.label}")
            scheduleOverlayHide()
        }
        btnResize.setOnClickListener {
            val nextMode = when (playerView.resizeMode) {
                AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
            playerView.resizeMode = nextMode
            prefs.resizeMode = nextMode
            updateResizeLabel()
            scheduleOverlayHide()
        }

        seekBar.max = 1000
        seekBar.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        seekBy(-SEEK_STEP_SHORT_MS)
                        scheduleOverlayHide()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        seekBy(SEEK_STEP_SHORT_MS)
                        scheduleOverlayHide()
                        true
                    }
                    else -> false
                }
            } else {
                false
            }
        }
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val dur = player?.duration ?: 0L
                    if (dur > 0L) {
                        val pos = (dur * progress) / 1000L
                        tvCurrentTime.text = StorageHelper.formatDuration(pos)
                    }
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                userIsScrubbing = true
                handler.removeCallbacks(hideOverlayRunnable)
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                userIsScrubbing = false
                val dur = player?.duration ?: 0L
                val progress = sb?.progress ?: 0
                if (dur > 0L) {
                    player?.seekTo((dur * progress) / 1000L)
                }
                scheduleOverlayHide()
            }
        })
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (overlayContainer.visibility == View.VISIBLE) {
                    hideOverlay()
                } else {
                    saveCurrentPosition()
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun initPlayer() {
        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        trackSelector = DefaultTrackSelector(this).apply {
            parameters = buildUponParameters()
                .setPreferredTextLanguage("th")
                .setPreferredAudioLanguage("th")
                .build()
        }

        val exo = ExoPlayer.Builder(this, renderersFactory)
            .setTrackSelector(trackSelector)
            .build()

        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                btnPlayPause.text = if (isPlaying) "หยุดชั่วคราว" else "เล่น"
                if (isPlaying) {
                    scheduleOverlayHide()
                } else {
                    handler.removeCallbacks(hideOverlayRunnable)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    prefs.clearProgress(videoFile)
                    showOverlay(autoHide = false)
                }
                updateProgressUi()
            }

            override fun onPlayerError(error: PlaybackException) {
                showOverlay(autoHide = false)
                AlertDialog.Builder(this@PlayerActivity)
                    .setTitle("เล่นไฟล์นี้ไม่ได้")
                    .setMessage(
                        "สาเหตุ: ${error.errorCodeName}\n" +
                            "(${error.localizedMessage ?: "ไม่รองรับ Codec หรือไม่สามารถอ่านไฟล์ได้"})"
                    )
                    .setPositiveButton("ตกลง") { _, _ -> finish() }
                    .show()
            }
        })

        player = exo
        playerView.player = exo
        loadMedia(startPositionMs, playWhenReady = true)
    }

    private fun loadMedia(positionMs: Long, playWhenReady: Boolean) {
        val exo = player ?: return
        val subtitleConfigs = mutableListOf<MediaItem.SubtitleConfiguration>()

        if (!externalSrtDisabled && activeExternalSrt != null) {
            val prepared = SubtitleHelper.prepareUtf8Subtitle(
                this,
                activeExternalSrt!!,
                subtitleEncodingMode,
                subtitleDelayMs
            )
            if (prepared != null) {
                subtitleConfigs.add(
                    MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(prepared.cachedUtf8File))
                        .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage("th")
                        .setLabel("${prepared.sourceFile.name} (${prepared.detectedEncoding})")
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build()
                )
                tvSubtitleStatus.text =
                    "ซับ: ${prepared.sourceFile.name} [${prepared.detectedEncoding}, ดีเลย์ ${formatDelay(subtitleDelayMs)}]"
            } else {
                tvSubtitleStatus.text = "ซับ: โหลดไฟล์ .srt ไม่สำเร็จ"
            }
        } else {
            tvSubtitleStatus.text = if (externalSrtDisabled) "ซับ: ปิดซับภายนอก" else "ซับ: ใช้ซับในไฟล์ / ไม่มี .srt"
        }

        val mediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(videoFile))
            .setSubtitleConfigurations(subtitleConfigs)
            .build()

        exo.setMediaItem(mediaItem, positionMs.coerceAtLeast(0L))
        exo.prepare()
        exo.playWhenReady = playWhenReady
    }

    private fun reloadWithCurrentPosition() {
        val exo = player ?: return
        val pos = exo.currentPosition
        val wasPlaying = exo.isPlaying
        loadMedia(pos, wasPlaying)
    }

    private fun applySubtitleStyle() {
        val style = CaptionStyleCompat(
            Color.WHITE,
            Color.argb(150, 0, 0, 0),
            Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            Color.BLACK,
            Typeface.SANS_SERIF
        )
        playerView.subtitleView?.setStyle(style)
        playerView.subtitleView?.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, prefs.subtitleSizeSp)
    }

    private fun updateResizeLabel() {
        btnResize.text = when (playerView.resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "ภาพ: ซูม"
            AspectRatioFrameLayout.RESIZE_MODE_FILL -> "ภาพ: เต็มจอ"
            else -> "ภาพ: พอดี"
        }
    }

    private fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) {
            exo.pause()
            showTransientMessage("หยุดชั่วคราว")
        } else {
            exo.play()
            showTransientMessage("เล่นต่อ")
        }
    }

    private fun seekBy(deltaMs: Long) {
        val exo = player ?: return
        val dur = exo.duration
        val target = if (dur > 0L) {
            (exo.currentPosition + deltaMs).coerceIn(0L, dur)
        } else {
            (exo.currentPosition + deltaMs).coerceAtLeast(0L)
        }
        exo.seekTo(target)
        val prefix = if (deltaMs >= 0L) "» +${deltaMs / 1000L}s" else "« ${deltaMs / 1000L}s"
        showTransientMessage("$prefix  (${StorageHelper.formatDuration(target)})")
        updateProgressUi()
    }

    private fun showAudioTrackDialog() {
        val exo = player ?: return
        val options = mutableListOf<AudioOption>()
        var checkedIndex = -1
        for (group in exo.currentTracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val lang = format.language ?: "und"
                    val ch = if (format.channelCount > 0) "${format.channelCount}ch" else ""
                    val mime = format.sampleMimeType?.substringAfter("/") ?: ""
                    val name = listOfNotNull(
                        format.label,
                        lang.uppercase(Locale.ROOT),
                        ch.takeIf { it.isNotBlank() },
                        mime.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                    if (group.isTrackSelected(i)) checkedIndex = options.size
                    options.add(AudioOption(name, group.mediaTrackGroup, i))
                }
            }
        }

        if (options.isEmpty()) {
            Toast.makeText(this, "ไม่พบแทร็กเสียงให้สลับ", Toast.LENGTH_SHORT).show()
            return
        }

        handler.removeCallbacks(hideOverlayRunnable)
        AlertDialog.Builder(this)
            .setTitle("เลือกแทร็กเสียง")
            .setSingleChoiceItems(options.map { it.label }.toTypedArray(), checkedIndex) { dialog, which ->
                val chosen = options[which]
                exo.trackSelectionParameters = exo.trackSelectionParameters
                    .buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .addOverride(TrackSelectionOverride(chosen.group, chosen.index))
                    .build()
                dialog.dismiss()
                scheduleOverlayHide()
            }
            .setNegativeButton("ปิด") { _, _ -> scheduleOverlayHide() }
            .show()
    }

    private fun showSubtitleDialog() {
        val exo = player ?: return
        val folderSrts = SubtitleHelper.findMatchingSubtitles(videoFile)

        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        labels.add("ปิดซับไตเติล")
        actions.add {
            externalSrtDisabled = true
            exo.trackSelectionParameters = exo.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            reloadWithCurrentPosition()
        }

        // Embedded text tracks
        for (group in exo.currentTracks.groups) {
            if (group.type == C.TRACK_TYPE_TEXT) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val title = format.label ?: format.language?.uppercase(Locale.ROOT) ?: "Track ${i + 1}"
                    val selectedMark = if (group.isTrackSelected(i)) " (กำลังใช้)" else ""
                    labels.add("[ในไฟล์] $title$selectedMark")
                    val mediaGroup = group.mediaTrackGroup
                    actions.add {
                        externalSrtDisabled = true
                        exo.trackSelectionParameters = exo.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .addOverride(TrackSelectionOverride(mediaGroup, i))
                            .build()
                    }
                }
            }
        }

        // External .srt files in the same folder
        for (srt in folderSrts) {
            val selectedMark = if (!externalSrtDisabled && activeExternalSrt?.absolutePath == srt.absolutePath) {
                " (กำลังใช้)"
            } else {
                ""
            }
            labels.add("[.srt] ${srt.name}$selectedMark")
            actions.add {
                externalSrtDisabled = false
                activeExternalSrt = srt
                exo.trackSelectionParameters = exo.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .build()
                reloadWithCurrentPosition()
            }
        }

        handler.removeCallbacks(hideOverlayRunnable)
        AlertDialog.Builder(this)
            .setTitle("เลือกซับไตเติล")
            .setItems(labels.toTypedArray()) { _, which ->
                actions[which].invoke()
                scheduleOverlayHide()
            }
            .setNegativeButton("ปิด") { _, _ -> scheduleOverlayHide() }
            .show()
    }

    private fun updateProgressUi() {
        val exo = player ?: return
        val dur = exo.duration.coerceAtLeast(0L)
        val pos = exo.currentPosition.coerceAtLeast(0L)
        tvCurrentTime.text = StorageHelper.formatDuration(pos)
        tvTotalTime.text = StorageHelper.formatDuration(dur)
        if (!userIsScrubbing && dur > 0L) {
            seekBar.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
        }
    }

    private fun showOverlay(autoHide: Boolean) {
        overlayContainer.visibility = View.VISIBLE
        if (!btnPlayPause.hasFocus() && overlayContainer.findFocus() == null) {
            btnPlayPause.requestFocus()
        }
        if (autoHide) scheduleOverlayHide() else handler.removeCallbacks(hideOverlayRunnable)
    }

    private fun hideOverlay() {
        overlayContainer.visibility = View.GONE
        handler.removeCallbacks(hideOverlayRunnable)
    }

    private fun scheduleOverlayHide() {
        handler.removeCallbacks(hideOverlayRunnable)
        if (player?.isPlaying == true) {
            handler.postDelayed(hideOverlayRunnable, OVERLAY_HIDE_DELAY_MS)
        }
    }

    private fun showTransientMessage(msg: String) {
        tvSeekFeedback.text = msg
        tvSeekFeedback.visibility = View.VISIBLE
        handler.removeCallbacks(hideFeedbackRunnable)
        handler.postDelayed(hideFeedbackRunnable, 1600L)
    }

    private fun formatDelay(ms: Long): String {
        val sec = ms / 1000.0
        return String.format(Locale.US, "%+.1fs", sec)
    }

    private fun saveCurrentPosition() {
        val exo = player ?: return
        if (exo.duration > 0L) {
            prefs.saveProgress(videoFile, exo.currentPosition, exo.duration)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    togglePlayPause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    player?.play()
                    showTransientMessage("เล่นต่อ")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    player?.pause()
                    showTransientMessage("หยุดชั่วคราว")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    seekBy(-SEEK_STEP_SHORT_MS)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    seekBy(SEEK_STEP_LONG_MS)
                    return true
                }
            }

            if (overlayContainer.visibility != View.VISIBLE) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        seekBy(-SEEK_STEP_SHORT_MS)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        seekBy(SEEK_STEP_SHORT_MS)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        showOverlay(autoHide = true)
                        return true
                    }
                }
            } else {
                scheduleOverlayHide()
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        handler.post(progressUpdater)
    }

    override fun onPause() {
        super.onPause()
        saveCurrentPosition()
        player?.pause()
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(progressUpdater)
        handler.removeCallbacks(hideOverlayRunnable)
        handler.removeCallbacks(hideFeedbackRunnable)
        saveCurrentPosition()
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
    }
}
