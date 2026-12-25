package ca.rspcunningham.ororo

import kotlin.math.roundToLong

class Captions(source: String) {
    private data class Cue(val start: Long, val end: Long, val text: String)
    private val markup = Regex("<[^>]+>")
    private val cues = source.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n')
        .split(Regex("\n[ \t]*\n+")).mapNotNull { block ->
            val lines = block.trim().lines()
            if (listOf("NOTE", "STYLE", "REGION").any { lines[0].startsWith(it) }) return@mapNotNull null
            val i = lines.indexOfFirst { "-->" in it }
            if (i < 0) return@mapNotNull null
            val start = timestamp(lines[i].substringBefore("-->").trim()) ?: return@mapNotNull null
            val end = timestamp(lines[i].substringAfter("-->").trim().substringBefore(" ")) ?: return@mapNotNull null
            val text = lines.drop(i + 1).joinToString("\n").replace(markup, "")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&").trim()
            if (end <= start || text.isEmpty()) null else Cue(start, end, text)
        }.sortedBy { it.start }

    // Prefix maxima let us stop even when an earlier cue spans several shorter ones.
    private val latestEnd = cues.runningFold(0L) { end, cue -> maxOf(end, cue.end) }

    private fun timestamp(raw: String): Long? {
        val parts = raw.replace(',', '.').split(':')
        if (parts.size !in 2..3) return null
        var seconds = 0.0
        for (part in parts) seconds = seconds * 60 + (part.toDoubleOrNull() ?: return null)
        return if (seconds.isFinite() && seconds >= 0) (seconds * 1000).roundToLong() else null
    }

    fun at(ms: Long): String {
        var low = 0
        var high = cues.size
        while (low < high) {
            val mid = (low + high) / 2
            if (cues[mid].start <= ms) low = mid + 1 else high = mid
        }
        var text = ""
        while (low > 0 && latestEnd[low] > ms) {
            val cue = cues[--low]
            if (cue.end > ms) text = if (text.isEmpty()) cue.text else cue.text + "\n" + text
        }
        return text
    }
}
