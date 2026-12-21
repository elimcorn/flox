package com.flox.tv.core.player

data class SecondarySubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

/**
 * Lightweight parser for secondary subtitle overlay (SRT, WebVTT, ASS/SSA).
 * Allows displaying a second subtitle track simultaneously alongside Media3/libass primary track,
 * with user-configured delay offset support.
 */
object SecondarySubtitleParser {

    private val srtTimeRegex = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})""")
    private val vttShortTimeRegex = Regex("""(\d{2}):(\d{2})\.(\d{1,3})\s*-->\s*(\d{2}):(\d{2})\.(\d{1,3})""")
    private val assOverrideRegex = Regex("""\{[^}]*\}""")
    private val htmlTagRegex = Regex("""<[^>]+>""")

    fun parse(rawContent: String, codecHint: String = ""): List<SecondarySubtitleCue> {
        val clean = rawContent.removePrefix("\uFEFF").trim()
        if (clean.isEmpty()) return emptyList()
        val hint = codecHint.lowercase()
        return when {
            hint.contains("ass") || hint.contains("ssa") || clean.contains("[Events]") -> parseAss(clean)
            else -> parseSrtOrVtt(clean)
        }.sortedBy { it.startMs }
    }

    private fun parseSrtOrVtt(content: String): List<SecondarySubtitleCue> {
        val cues = mutableListOf<SecondarySubtitleCue>()
        val blocks = content.replace("\r\n", "\n").replace("\r", "\n").split(Regex("""\n{2,}"""))
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val timeLineIdx = lines.indexOfFirst { it.contains("-->") }
            if (timeLineIdx < 0) continue
            val timeLine = lines[timeLineIdx]

            val range = parseTimeLine(timeLine) ?: continue
            val text = lines.drop(timeLineIdx + 1)
                .joinToString("\n")
                .replace(htmlTagRegex, "")
                .trim()
            if (text.isNotEmpty() && range.second > range.first) {
                cues.add(SecondarySubtitleCue(range.first, range.second, text))
            }
        }
        return cues
    }

    private fun parseTimeLine(line: String): Pair<Long, Long>? {
        val full = srtTimeRegex.find(line)
        if (full != null) {
            val g = full.groupValues
            val start = toMs(g[1].toLong(), g[2].toLong(), g[3].toLong(), padMs(g[4]))
            val end = toMs(g[5].toLong(), g[6].toLong(), g[7].toLong(), padMs(g[8]))
            return start to end
        }
        val short = vttShortTimeRegex.find(line)
        if (short != null) {
            val g = short.groupValues
            val start = toMs(0L, g[1].toLong(), g[2].toLong(), padMs(g[3]))
            val end = toMs(0L, g[4].toLong(), g[5].toLong(), padMs(g[6]))
            return start to end
        }
        return null
    }

    private fun parseAss(content: String): List<SecondarySubtitleCue> {
        val cues = mutableListOf<SecondarySubtitleCue>()
        var startIdx = 1
        var endIdx = 2
        var textIdx = 9
        var inEvents = false

        content.replace("\r\n", "\n").replace("\r", "\n").lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.equals("[Events]", ignoreCase = true)) {
                inEvents = true
                return@forEach
            }
            if (line.startsWith("[") && !line.equals("[Events]", ignoreCase = true)) {
                inEvents = false
                return@forEach
            }
            if (!inEvents) return@forEach

            if (line.startsWith("Format:", ignoreCase = true)) {
                val cols = line.substringAfter(":").split(",").map { it.trim().lowercase() }
                cols.indexOf("start").takeIf { it >= 0 }?.let { startIdx = it }
                cols.indexOf("end").takeIf { it >= 0 }?.let { endIdx = it }
                cols.indexOf("text").takeIf { it >= 0 }?.let { textIdx = it }
                return@forEach
            }

            if (line.startsWith("Dialogue:", ignoreCase = true)) {
                val body = line.substringAfter(":").trimStart()
                val parts = body.split(",", limit = textIdx + 1)
                if (parts.size <= textIdx) return@forEach
                val startMs = parseAssTimestamp(parts[startIdx].trim()) ?: return@forEach
                val endMs = parseAssTimestamp(parts[endIdx].trim()) ?: return@forEach
                val text = parts[textIdx]
                    .replace(assOverrideRegex, "")
                    .replace("\\N", "\n")
                    .replace("\\n", "\n")
                    .replace("\\h", " ")
                    .trim()
                if (text.isNotEmpty() && endMs > startMs) {
                    cues.add(SecondarySubtitleCue(startMs, endMs, text))
                }
            }
        }
        return cues
    }

    private fun parseAssTimestamp(raw: String): Long? {
        val parts = raw.split(":")
        if (parts.size != 3) return null
        val h = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val secParts = parts[2].split(".")
        val s = secParts[0].toLongOrNull() ?: return null
        val cs = secParts.getOrNull(1)?.padEnd(2, '0')?.take(2)?.toLongOrNull() ?: 0L
        return toMs(h, m, s, cs * 10L)
    }

    private fun padMs(raw: String): Long = raw.padEnd(3, '0').take(3).toLong()

    private fun toMs(h: Long, m: Long, s: Long, ms: Long): Long =
        (((h * 60L) + m) * 60L + s) * 1000L + ms

    /**
     * Finds all active cues at [positionMs] adjusted by [delayMs].
     * Positive delayMs delays subtitles (shows earlier cues later); negative shows them earlier.
     */
    fun findActiveText(cues: List<SecondarySubtitleCue>, positionMs: Long, delayMs: Long = 0L): String? {
        if (cues.isEmpty()) return null
        val targetMs = positionMs - delayMs
        if (targetMs < 0L) return null

        // Binary search for last cue with startMs <= targetMs
        var lo = 0
        var hi = cues.lastIndex
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= targetMs) {
                idx = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (idx < 0) return null

        val active = mutableListOf<String>()
        var scan = idx
        // Scan backwards slightly to catch overlapping cues
        while (scan >= 0 && (idx - scan) <= 6) {
            val cue = cues[scan]
            if (targetMs in cue.startMs..cue.endMs) {
                active.add(0, cue.text)
            }
            scan--
        }
        return active.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }
}
