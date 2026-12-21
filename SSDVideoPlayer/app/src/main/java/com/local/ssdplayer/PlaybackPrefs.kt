package com.local.ssdplayer

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.ui.AspectRatioFrameLayout
import java.io.File

data class SavedProgress(
    val positionMs: Long,
    val durationMs: Long
)

class PlaybackPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("ssd_video_player_prefs", Context.MODE_PRIVATE)

    private fun keyForFile(file: File): String = "prog_${file.absolutePath}_${file.length()}"

    fun saveProgress(file: File, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0L) return
        val editor = prefs.edit()
        // If near the very start (< 10 s) or finished (within last 30 s), clear saved progress
        if (positionMs < 10_000L || positionMs >= durationMs - 30_000L) {
            editor.remove(keyForFile(file))
        } else {
            editor.putString(keyForFile(file), "$positionMs|$durationMs")
        }
        editor.apply()
    }

    fun clearProgress(file: File) {
        prefs.edit().remove(keyForFile(file)).apply()
    }

    fun getProgress(file: File): SavedProgress? {
        val raw = prefs.getString(keyForFile(file), null) ?: return null
        val parts = raw.split("|")
        if (parts.size != 2) return null
        val pos = parts[0].toLongOrNull() ?: return null
        val dur = parts[1].toLongOrNull() ?: return null
        return if (pos >= 10_000L && dur > 0L) SavedProgress(pos, dur) else null
    }

    var subtitleSizeSp: Float
        get() = prefs.getFloat("subtitle_size_sp", 24f).coerceIn(16f, 44f)
        set(value) = prefs.edit().putFloat("subtitle_size_sp", value.coerceIn(16f, 44f)).apply()

    var subtitleEncodingMode: SubtitleEncodingMode
        get() {
            val saved = prefs.getString("subtitle_encoding_mode", SubtitleEncodingMode.AUTO.name)
            return SubtitleEncodingMode.entries.firstOrNull { it.name == saved }
                ?: SubtitleEncodingMode.AUTO
        }
        set(value) = prefs.edit().putString("subtitle_encoding_mode", value.name).apply()

    var resizeMode: Int
        get() = prefs.getInt("resize_mode", AspectRatioFrameLayout.RESIZE_MODE_FIT)
        set(value) = prefs.edit().putInt("resize_mode", value).apply()

    var lastRootPath: String?
        get() = prefs.getString("last_root_path", null)
        set(value) = prefs.edit().putString("last_root_path", value).apply()
}
