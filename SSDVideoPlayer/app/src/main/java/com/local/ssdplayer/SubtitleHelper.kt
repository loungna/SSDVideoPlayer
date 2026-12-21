package com.local.ssdplayer

import android.content.Context
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.regex.Pattern

enum class SubtitleEncodingMode(val label: String) {
    AUTO("อัตโนมัติ (UTF-8 / ไทย)"),
    UTF8("UTF-8"),
    THAI_TIS620("ไทย (TIS-620 / Windows-874)")
}

data class PreparedSubtitle(
    val sourceFile: File,
    val cachedUtf8File: File,
    val detectedEncoding: String
)

object SubtitleHelper {

    private val TIME_LINE_PATTERN: Pattern = Pattern.compile(
        "(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})(.*)"
    )

    fun findMatchingSubtitles(videoFile: File): List<File> {
        val parent = videoFile.parentFile ?: return emptyList()
        val allSrt = try {
            parent.listFiles()?.filter { it.isFile && it.extension.equals("srt", ignoreCase = true) }
                ?: emptyList()
        } catch (_: Exception) {
            return emptyList()
        }

        val stem = videoFile.nameWithoutExtension.lowercase(Locale.ROOT)
        fun score(file: File): Int {
            val name = file.name.lowercase(Locale.ROOT)
            return when {
                name == "$stem.th.srt" || name == "$stem.tha.srt" || name == "$stem.thai.srt" -> 0
                name == "$stem.srt" -> 1
                name.startsWith("$stem.") && (name.contains(".th") || name.contains("thai")) -> 2
                name.startsWith("$stem.") || name.startsWith("${stem}_") || name.startsWith("$stem-") -> 3
                else -> 10
            }
        }

        return allSrt.sortedWith(compareBy<File> { score(it) }.thenBy { it.name.lowercase(Locale.ROOT) })
    }

    fun findBestMatchingSubtitle(videoFile: File): File? {
        val stem = videoFile.nameWithoutExtension.lowercase(Locale.ROOT)
        return findMatchingSubtitles(videoFile).firstOrNull { file ->
            val name = file.name.lowercase(Locale.ROOT)
            name == "$stem.srt" ||
                name.startsWith("$stem.") ||
                name.startsWith("${stem}_") ||
                name.startsWith("$stem-")
        }
    }

    fun prepareUtf8Subtitle(
        context: Context,
        sourceFile: File,
        encodingMode: SubtitleEncodingMode,
        delayMs: Long
    ): PreparedSubtitle? {
        return try {
            val rawBytes = sourceFile.readBytes()
            val (decodedText, detectedName) = decodeBytes(rawBytes, encodingMode)
            val normalized = decodedText.removePrefix("\uFEFF")
            val shifted = if (delayMs != 0L) shiftSrtTimestamps(normalized, delayMs) else normalized

            val cacheDir = File(context.cacheDir, "subtitles")
            if (!cacheDir.exists()) cacheDir.mkdirs()

            val hash = (sourceFile.absolutePath + "_" + encodingMode.name + "_" + delayMs).hashCode()
            val outFile = File(cacheDir, "sub_${hash}.srt")
            outFile.writeText(shifted, Charsets.UTF_8)

            PreparedSubtitle(
                sourceFile = sourceFile,
                cachedUtf8File = outFile,
                detectedEncoding = detectedName
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeBytes(bytes: ByteArray, mode: SubtitleEncodingMode): Pair<String, String> {
        if (bytes.isEmpty()) return Pair("", "UTF-8")

        if (mode == SubtitleEncodingMode.UTF8) {
            return Pair(String(bytes, Charsets.UTF_8), "UTF-8")
        }

        if (mode == SubtitleEncodingMode.THAI_TIS620) {
            val charset = resolveThaiCharset()
            return Pair(String(bytes, charset), charset.name())
        }

        // AUTO detection: Check BOM first
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return Pair(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), "UTF-8 BOM")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Pair(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE), "UTF-16LE")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Pair(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE), "UTF-16BE")
        }

        // Try strict UTF-8 decoding
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val text = decoder.decode(ByteBuffer.wrap(bytes)).toString()
            Pair(text, "UTF-8")
        } catch (_: CharacterCodingException) {
            val thaiCharset = resolveThaiCharset()
            Pair(String(bytes, thaiCharset), thaiCharset.name())
        }
    }

    private fun resolveThaiCharset(): Charset {
        val candidates = listOf("windows-874", "x-windows-874", "TIS-620", "ISO-8859-11", "Cp874")
        for (name in candidates) {
            if (Charset.isSupported(name)) {
                return Charset.forName(name)
            }
        }
        return Charsets.ISO_8859_1
    }

    private fun shiftSrtTimestamps(srtContent: String, delayMs: Long): String {
        val lines = srtContent.split(Regex("\\r?\\n"))
        val out = StringBuilder(srtContent.length + 64)
        for (i in lines.indices) {
            val line = lines[i]
            val matcher = TIME_LINE_PATTERN.matcher(line)
            if (matcher.matches()) {
                val startMs = toMillis(
                    matcher.group(1)!!,
                    matcher.group(2)!!,
                    matcher.group(3)!!,
                    matcher.group(4)!!
                )
                val endMs = toMillis(
                    matcher.group(5)!!,
                    matcher.group(6)!!,
                    matcher.group(7)!!,
                    matcher.group(8)!!
                )
                val tail = matcher.group(9) ?: ""
                val newStart = (startMs + delayMs).coerceAtLeast(0L)
                val newEnd = (endMs + delayMs).coerceAtLeast(newStart + 200L)
                out.append(formatSrtTime(newStart))
                    .append(" --> ")
                    .append(formatSrtTime(newEnd))
                    .append(tail)
            } else {
                out.append(line)
            }
            if (i < lines.lastIndex) out.append('\n')
        }
        return out.toString()
    }

    private fun toMillis(h: String, m: String, s: String, ms: String): Long {
        val paddedMs = ms.padEnd(3, '0').take(3).toLong()
        return h.toLong() * 3_600_000L + m.toLong() * 60_000L + s.toLong() * 1_000L + paddedMs
    }

    private fun formatSrtTime(totalMs: Long): String {
        val h = totalMs / 3_600_000L
        val m = (totalMs % 3_600_000L) / 60_000L
        val s = (totalMs % 60_000L) / 1_000L
        val ms = totalMs % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, ms)
    }
}
