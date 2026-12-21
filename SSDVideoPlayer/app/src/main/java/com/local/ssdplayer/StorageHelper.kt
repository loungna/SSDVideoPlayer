package com.local.ssdplayer

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import java.io.File
import java.util.Locale

data class StorageRoot(
    val label: String,
    val path: File,
    val isRemovable: Boolean,
    val freeBytes: Long,
    val totalBytes: Long
)

data class BrowserEntry(
    val file: File,
    val isDirectory: Boolean,
    val isParentLink: Boolean = false,
    val sizeBytes: Long = 0L,
    val hasSubtitle: Boolean = false,
    val resumePositionMs: Long = 0L,
    val durationMs: Long = 0L
)

object StorageHelper {

    val VIDEO_EXTENSIONS = setOf(
        "mp4", "mkv", "avi", "mov", "webm", "ts", "m2ts", "m4v", "flv", "wmv", "mpg", "mpeg", "3gp"
    )

    fun isVideoFile(file: File): Boolean {
        return file.isFile && VIDEO_EXTENSIONS.contains(file.extension.lowercase(Locale.ROOT))
    }

    fun getStorageRoots(context: Context): List<StorageRoot> {
        val seenPaths = mutableSetOf<String>()
        val roots = mutableListOf<StorageRoot>()

        fun addRoot(dir: File?, labelHint: String?, removableHint: Boolean) {
            if (dir == null) return
            val canonical = try {
                dir.canonicalPath
            } catch (_: Exception) {
                dir.absolutePath
            }
            if (canonical.isBlank() || canonical == "/storage/self" || canonical == "/storage/emulated") {
                return
            }
            if (!seenPaths.add(canonical)) return
            if (!dir.exists() || !dir.isDirectory) return

            val (free, total) = getSpaceInfo(dir)
            val isInternal = canonical == Environment.getExternalStorageDirectory().absolutePath ||
                canonical.startsWith("/storage/emulated/")
            val removable = removableHint && !isInternal
            val label = when {
                !labelHint.isNullOrBlank() -> labelHint
                isInternal -> "ที่เก็บข้อมูลภายใน"
                else -> "USB / SSD (${dir.name})"
            }
            roots.add(StorageRoot(label, File(canonical), removable, free, total))
        }

        // 1. StorageManager volumes (primary source for USB / SD / SSD on Android 8-14)
        try {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes?.forEach { volume ->
                val dir: File? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    volume.directory
                } else {
                    try {
                        val method = volume.javaClass.getMethod("getPath")
                        val path = method.invoke(volume) as? String
                        path?.let { File(it) }
                    } catch (_: Exception) {
                        null
                    }
                }
                val desc = try {
                    volume.getDescription(context)
                } catch (_: Exception) {
                    null
                }
                addRoot(dir, desc, volume.isRemovable)
            }
        } catch (_: Exception) {
            // Fallback below handles restricted ROMs
        }

        // 2. Extract mount roots via getExternalFilesDirs (reliable on Android TV boxes)
        try {
            context.getExternalFilesDirs(null).filterNotNull().forEach { appDir ->
                val marker = "/Android/data/"
                val idx = appDir.absolutePath.indexOf(marker)
                if (idx > 0) {
                    val mountPath = appDir.absolutePath.substring(0, idx)
                    addRoot(File(mountPath), null, !mountPath.startsWith("/storage/emulated"))
                }
            }
        } catch (_: Exception) {
        }

        // 3. Probe common TV box mount folders directly
        val probeParents = listOf(
            File("/storage"),
            File("/mnt/media_rw"),
            File("/mnt/usb"),
            File("/mnt/usbhost"),
            File("/mnt/external_sd")
        )
        probeParents.forEach { parent ->
            try {
                if (parent.exists() && parent.isDirectory) {
                    parent.listFiles()?.forEach { child ->
                        val name = child.name.lowercase(Locale.ROOT)
                        if (child.isDirectory && name != "self" && name != "emulated" && name != "knox-emulated") {
                            if (child.canRead() || (child.listFiles()?.isNotEmpty() == true)) {
                                addRoot(child, null, true)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        // 4. Always keep internal storage as fallback
        try {
            addRoot(Environment.getExternalStorageDirectory(), "ที่เก็บข้อมูลภายใน", false)
        } catch (_: Exception) {
        }

        // Removable SSD/USB first, then internal storage
        return roots.sortedWith(compareByDescending<StorageRoot> { it.isRemovable }.thenBy { it.label.lowercase(Locale.ROOT) })
    }

    fun listDirectory(
        dir: File,
        isAtRoot: Boolean,
        prefs: PlaybackPrefs
    ): List<BrowserEntry> {
        val entries = mutableListOf<BrowserEntry>()
        if (!isAtRoot && dir.parentFile != null) {
            entries.add(
                BrowserEntry(
                    file = dir.parentFile!!,
                    isDirectory = true,
                    isParentLink = true
                )
            )
        }

        val children = try {
            dir.listFiles()?.toList() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val folders = children
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedWith { a, b -> naturalCompare(a.name, b.name) }

        val videos = children
            .filter { isVideoFile(it) && !it.name.startsWith(".") }
            .sortedWith { a, b -> naturalCompare(a.name, b.name) }

        val srtNamesLower = children
            .filter { it.isFile && it.extension.equals("srt", ignoreCase = true) }
            .map { it.name.lowercase(Locale.ROOT) }

        for (folder in folders) {
            entries.add(BrowserEntry(file = folder, isDirectory = true))
        }

        for (video in videos) {
            val stem = video.nameWithoutExtension.lowercase(Locale.ROOT)
            val hasSub = srtNamesLower.any { subName ->
                subName == "$stem.srt" ||
                    subName.startsWith("$stem.") ||
                    subName.startsWith("${stem}_") ||
                    subName.startsWith("$stem-")
            }
            val progress = prefs.getProgress(video)
            entries.add(
                BrowserEntry(
                    file = video,
                    isDirectory = false,
                    sizeBytes = video.length(),
                    hasSubtitle = hasSub,
                    resumePositionMs = progress?.positionMs ?: 0L,
                    durationMs = progress?.durationMs ?: 0L
                )
            )
        }

        return entries
    }

    private fun getSpaceInfo(dir: File): Pair<Long, Long> {
        return try {
            val stat = StatFs(dir.absolutePath)
            Pair(stat.availableBytes, stat.totalBytes)
        } catch (_: Exception) {
            Pair(0L, 0L)
        }
    }

    /** Formats bytes in decimal SI metric units (1000-based) matching SSD specs. */
    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var idx = 0
        while (value >= 1000.0 && idx < units.lastIndex) {
            value /= 1000.0
            idx++
        }
        return if (idx == 0) {
            "$bytes B"
        } else {
            String.format(Locale.US, "%.1f %s", value, units[idx])
        }
    }

    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "00:00"
        val totalSeconds = ms / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /** Natural sort so EP2 comes before EP10. */
    fun naturalCompare(a: String, b: String): Int {
        val la = a.lowercase(Locale.ROOT)
        val lb = b.lowercase(Locale.ROOT)
        var ia = 0
        var ib = 0
        while (ia < la.length && ib < lb.length) {
            val ca = la[ia]
            val cb = lb[ib]
            if (ca.isDigit() && cb.isDigit()) {
                var na = 0L
                var nb = 0L
                while (ia < la.length && la[ia].isDigit()) {
                    na = na * 10L + (la[ia] - '0')
                    ia++
                }
                while (ib < lb.length && lb[ib].isDigit()) {
                    nb = nb * 10L + (lb[ib] - '0')
                    ib++
                }
                if (na != nb) return na.compareTo(nb)
            } else {
                if (ca != cb) return ca.compareTo(cb)
                ia++
                ib++
            }
        }
        return la.length.compareTo(lb.length)
    }
}
