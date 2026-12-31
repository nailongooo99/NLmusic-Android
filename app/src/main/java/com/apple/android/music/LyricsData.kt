package com.apple.android.music

import kotlin.math.abs

/** LX Mobile timed lyric structures: word time is absolute playback time in milliseconds. */
data class LyricWord(val text: String, val startMs: Long, val durationMs: Long)
data class LyricLine(
    val startMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val translation: String = "",
    val romanization: String = "",
) {
    // Shared by the full-screen and floating lyric renderers. Validate only once per
    // parsed line, rather than allocating a joinToString on every karaoke frame.
    val hasTimedWords: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        words.isNotEmpty() && words.joinToString("") { it.text } == text
    }
}
enum class LyricFormat { LRC, YRC, QRC, KRC, LRCX, MRC }

/**
 * LX Mobile lyric conventions (lrcTools and tx/wy/kg/kw/mg lyric adapters).
 * A transport response can concatenate ALL timed lines without newlines: never limit
 * the number of timestamps per physical line or discard an entire line for a JSON tail.
 */
internal object LyricsParser {
    private val lrcTime = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val clockAngle = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private val msTime = Regex("""\[(\d{1,9}),(\d{1,9})]""")
    private val offsetTag = Regex("""\[offset:([+-]?\d+)]""", RegexOption.IGNORE_CASE)
    private val angle = Regex("""<(-?\d+),(-?\d+)(?:,-?\d+)?>""")
    private val round = Regex("""\((-?\d+),(-?\d+)(?:,-?\d+)?\)""")
    // Provider JSON must never appear verbatim as a lyric; a suffix is removed without
    // sacrificing genuine, timed lyrics earlier on the SAME physical line.
    private val jsonFragment = Regex("""\{\s*"(?:t|tx|c|lyric)"\s*:|\\?"tx\\?"\s*:|"c"\s*:\s*\[""", RegexOption.IGNORE_CASE)
    private val jsonTime = Regex("\"t\"\\s*:\\s*(\\d{1,9})")
    private val jsonWord = Regex("\"tx\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val jsonEscape = Regex("""\\(u[0-9a-fA-F]{4}|["\\/bfnrt])""")

    private fun lrcMs(tag: MatchResult): Long =
        tag.groupValues[1].toLong() * 60_000L + tag.groupValues[2].toLong() * 1_000L +
            (tag.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L)

    private fun cleanBody(raw: String) = raw.substring(0,
        jsonFragment.find(raw)?.range?.first ?: raw.length).trim()

    private fun useful(raw: String): Boolean {
        val text = raw.trim()
        return text.isNotEmpty() && text.length <= 4096 &&
            !jsonFragment.containsMatchIn(text) &&
            !text.startsWith("<LyricContent", ignoreCase = true) &&
            !text.startsWith("[offset:", ignoreCase = true)
    }

    private fun decodeJsonText(input: String): String = jsonEscape.replace(input) { match ->
        when (val code = match.groupValues[1]) {
            "\\\"" -> "\""
            "\\" -> "\\"
            "/" -> "/"
            "b" -> "\b"
            "f" -> "\u000c"
            "n" -> "\n"
            "r" -> "\r"
            "t" -> "\t"
            else -> if (code.startsWith('u')) code.substring(1).toInt(16).toChar().toString() else code
        }
    }

    /** LX's NetEase YRC parseHeaderInfo: timed JSON records are valid, but raw JSON is not. */
    private fun headerLine(raw: String, offset: Long): LyricLine? {
        if (!raw.trimStart().startsWith('{')) return null
        val section = raw.indexOf("\"c\"").takeIf { it >= 0 } ?: return null
        val time = jsonTime.find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        val text = jsonWord.findAll(raw.substring(section)).joinToString("") {
            decodeJsonText(it.groupValues[1])
        }.trim()
        return if (useful(text)) LyricLine((time + offset).coerceIn(0L, 86_400_000L), text) else null
    }

    private val ttmlRoot = Regex("""<(?:[A-Za-z0-9_-]+:)?tt(?:\s|>)""")
    fun parse(text: String, format: LyricFormat = LyricFormat.LRC): List<LyricLine> {
        if (ttmlRoot.containsMatchIn(text.take(8192))) return parseTtml(text)
        val input = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val offset = offsetTag.find(input)?.groupValues?.get(1)?.toLongOrNull()
            ?.coerceIn(-600_000L, 600_000L) ?: 0L
        val out = ArrayList<LyricLine>()
        for (raw in input.lineSequence()) {
            if (format == LyricFormat.YRC) headerLine(raw, offset)?.let { out.add(it) }
            val isLrc = format == LyricFormat.LRC || format == LyricFormat.LRCX
            val labels = (if (isLrc) lrcTime else msTime).findAll(raw).toList()
            if (labels.isEmpty()) continue
            val repeated = ArrayList<MatchResult>()
            labels.forEachIndexed { index, label ->
                val nextStart = labels.getOrNull(index + 1)?.range?.first ?: raw.length
                val segment = raw.substring(label.range.last + 1, nextStart)
                val body = if (format == LyricFormat.LRC) cleanBody(segment) else
                    segment.substring(0, jsonFragment.find(segment)?.range?.first ?: segment.length).trimStart()
                if (format == LyricFormat.LRC) {
                    val plainBody = clockAngle.replace(angle.replace(body, ""), "").trim()
                    if (useful(plainBody)) {
                        val clocks = clockAngle.findAll(body).take(4096).toList()
                        val timedWords = clocks.zipWithNext().mapNotNull { (from, to) ->
                            val value = body.substring(from.range.last + 1, to.range.first)
                            val duration = lrcMs(to) - lrcMs(from)
                            LyricWord(value, (lrcMs(from) + offset).coerceAtLeast(0), duration)
                                .takeIf { value.isNotEmpty() && duration > 0L }
                        }.takeIf { it.joinToString("") { word -> word.text } == plainBody }.orEmpty()
                        (repeated + label).forEach { tag ->
                            val shift = lrcMs(tag) - lrcMs(label)
                            out.add(LyricLine((lrcMs(tag) + offset).coerceIn(0L, 86_400_000L), plainBody,
                                timedWords.map { it.copy(startMs = (it.startMs + shift).coerceAtLeast(0L)) }))
                        }
                        repeated.clear()
                    } else if (segment.isBlank()) repeated.add(label)
                    else repeated.clear() // A JSON payload is not an empty repeated-time tag.
                    return@forEachIndexed
                }
                if (format == LyricFormat.LRCX && body.isBlank() && segment.isBlank()) {
                    repeated.add(label)
                    return@forEachIndexed
                }
                if (!useful(body)) { repeated.clear(); return@forEachIndexed }
                val start = if (format == LyricFormat.LRCX) lrcMs(label)
                    else label.groupValues[1].toLongOrNull() ?: return@forEachIndexed
                val tagPattern = if (format == LyricFormat.KRC || format == LyricFormat.LRCX) angle else round
                val tags = tagPattern.findAll(body).take(4096).toList()
                val suffixTiming = format == LyricFormat.QRC || format == LyricFormat.MRC
                val words = tags.mapIndexedNotNull { i, tag ->
                    val from = if (suffixTiming) (tags.getOrNull(i - 1)?.range?.last ?: -1) + 1
                        else tag.range.last + 1
                    val until = if (suffixTiming) tag.range.first else tags.getOrNull(i + 1)?.range?.first ?: body.length
                    if (from > until) return@mapIndexedNotNull null
                    val value = body.substring(from, until)
                    val time = tag.groupValues[1].toLongOrNull() ?: return@mapIndexedNotNull null
                    val duration = tag.groupValues[2].toLongOrNull()?.coerceIn(0L, 86_400_000L) ?: 0L
                    val absolute = if (format == LyricFormat.KRC || format == LyricFormat.LRCX)
                        start + time.coerceIn(-86_400_000L, 86_400_000L) else time
                    if (!(useful(value) || (value.isNotEmpty() && value.all(Char::isWhitespace))) || duration <= 0L) null else LyricWord(value,
                        (absolute + offset).coerceIn(0L, 86_400_000L), duration)
                }
                val plain = tagPattern.replace(body, "")
                // Word highlighting must use the exact same text as the lyric row; a
                // mismatch falls back to normal text without losing the rest of the line.
                val rendered = if (words.isNotEmpty() && words.joinToString("") { it.text } == plain)
                    plain else plain.trim()
                if (!useful(rendered)) { repeated.clear(); return@forEachIndexed }
                val timedLabels = if (format == LyricFormat.LRCX) repeated + label else listOf(label)
                timedLabels.forEach { tag ->
                    val lineStart = if (format == LyricFormat.LRCX) lrcMs(tag) else start
                    // LRCX repeated tags require the same relative word offsets.
                    val shift = lineStart - start
                    val completeWords = words.takeIf { it.joinToString("") { word -> word.text } == rendered }.orEmpty()
                    out.add(LyricLine((lineStart + offset).coerceIn(0L, 86_400_000L), rendered,
                        if (shift == 0L) completeWords else completeWords.map { it.copy(startMs = (it.startMs + shift).coerceAtLeast(0L)) }))
                }
                repeated.clear()
            }
        }
        // A duet may have two different lines at the same instant. Deduplicate exact
        // duplicates, NOT all timestamps; the UI uses index-based stable list keys.
        return out.sortedWith(compareBy<LyricLine> { it.startMs }.thenByDescending { it.words.size })
            .distinctBy { it.startMs to it.text }
    }

    /**
     * TTML media-clock cues. A paragraph can have no direct text at all: the
     * actual line is the exact concatenation of its span textContent values,
     * including whitespace-only spans. No synthetic separators are inserted.
     * Clock timestamps are absolute; offset expressions (s/ms) are relative to
     * the enclosing paragraph. Unsupported expressions fall back to line timing.
     */
    private fun parseTtml(text: String): List<LyricLine> {
        if (text.length > 1_500_000 || text.contains("<!DOCTYPE", true) || text.contains("<!ENTITY", true))
            return emptyList()
        fun timestamp(raw: String, parent: Long): Long? {
            val value = raw.trim()
            val ms = when {
                value.endsWith("ms") -> value.dropLast(2).toDoubleOrNull()?.let { parent + it }
                value.endsWith("s") -> value.dropLast(1).toDoubleOrNull()?.let { parent + it * 1000.0 }
                else -> {
                    val parts = value.split(':')
                    if (parts.size !in 2..3) null else {
                        val numbers = parts.map { it.toDoubleOrNull() ?: return null }
                        numbers.fold(0.0) { a, b -> a * 60 + b } * 1000.0
                    }
                }
            } ?: return null
            return ms.takeIf { it.isFinite() && it in 0.0..86_400_000.0 }?.toLong()
        }
        return runCatching {
            val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            val builder = factory.newDocumentBuilder()
            builder.setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
            val xml = builder.parse(org.xml.sax.InputSource(java.io.StringReader(text)))
            val paragraphs = xml.getElementsByTagNameNS("*", "p")
            (0 until minOf(paragraphs.length, 4096)).mapNotNull { i ->
                val p = paragraphs.item(i) as? org.w3c.dom.Element ?: return@mapNotNull null
                val begin = timestamp(p.getAttribute("begin"), 0L) ?: return@mapNotNull null
                val main = StringBuilder()
                val trans = StringBuilder()
                val roman = StringBuilder()
                val words = mutableListOf<LyricWord>()
                var complete = true
                val children = p.childNodes
                for (index in 0 until minOf(children.length, 4096)) {
                    val node = children.item(index)
                    val content = node.textContent.orEmpty()
                    if (node is org.w3c.dom.Element && node.localName == "span") {
                        val role = node.getAttributeNS("http://www.w3.org/ns/ttml#metadata", "role")
                            .ifBlank { node.getAttribute("role") }.lowercase(java.util.Locale.ROOT)
                        when {
                            role.contains("translation") -> trans.append(content)
                            role.contains("roman") || role.contains("transliteration") -> roman.append(content)
                            else -> {
                                main.append(content)
                                val start = timestamp(node.getAttribute("begin"), begin)
                                val end = timestamp(node.getAttribute("end"), begin)
                                if (start != null && end != null && end > start)
                                    words.add(LyricWord(content, start, end - start))
                                else if (content.isNotEmpty()) complete = false
                            }
                        }
                    } else if (node.nodeType == org.w3c.dom.Node.TEXT_NODE || node.nodeType == org.w3c.dom.Node.CDATA_SECTION_NODE) {
                        // Preserve explicitly supplied spaces, but not pretty-printed XML indentation.
                        if (!content.contains('\n') || content.isNotBlank()) {
                            main.append(content)
                            if (content.isNotEmpty()) complete = false
                        }
                    }
                }
                val line = main.toString()
                if (!useful(line)) null else LyricLine(begin, line,
                    words.takeIf { complete && it.joinToString("") { w -> w.text } == line }.orEmpty(),
                    trans.toString(), roman.toString())
            }.sortedBy { it.startMs }
        }.getOrDefault(emptyList())
    }

    /** Use the complete regular LRC timeline as a safety net for incomplete word-timed YRC/QRC/MRC. */
    fun completeWithBase(timed: List<LyricLine>, base: List<LyricLine>): List<LyricLine> {
        if (timed.isEmpty()) return base
        if (base.isEmpty()) return timed
        val used = BooleanArray(timed.size)
        val indexed = timed.indices.sortedBy { timed[it].startMs }
        val out = ArrayList<LyricLine>(timed.size + base.size)
        base.forEach { baseLine ->
            // Each line only examines timed rows inside ±179 ms, not the entire
            // song. This stays responsive for very long LRC files and duplicate times.
            var low = 0
            var high = indexed.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (timed[indexed[mid]].startMs < baseLine.startMs - 179L) low = mid + 1
                else high = mid
            }
            var match = -1
            var bestTextPenalty = 2
            var bestDistance = Long.MAX_VALUE
            var cursor = low
            while (cursor < indexed.size) {
                val candidate = indexed[cursor++]
                val distance = abs(timed[candidate].startMs - baseLine.startMs)
                if (timed[candidate].startMs > baseLine.startMs + 179L) break
                if (used[candidate] || distance >= 180L) continue
                val penalty = if (timed[candidate].text == baseLine.text) 0 else 1
                if (penalty < bestTextPenalty || (penalty == bestTextPenalty && distance < bestDistance)) {
                    match = candidate
                    bestTextPenalty = penalty
                    bestDistance = distance
                }
            }
            if (match < 0) out.add(baseLine)
            else {
                used[match] = true
                val enriched = timed[match]
                out.add(enriched.copy(
                    translation = enriched.translation.ifBlank { baseLine.translation },
                    romanization = enriched.romanization.ifBlank { baseLine.romanization }))
            }
        }
        timed.indices.filterNot { used[it] }.forEach { out.add(timed[it]) }
        return out.sortedWith(compareBy<LyricLine> { it.startMs }.thenByDescending { it.words.size })
            .distinctBy { it.startMs to it.text }
    }

    private fun align(lines: List<LyricLine>, other: String, roman: Boolean): List<LyricLine> {
        val values = parse(other)
        if (values.isEmpty()) return lines
        return lines.map { line ->
            val found = values.binarySearchBy(line.startMs) { it.startMs }
            val at = if (found >= 0) found else -found - 1
            val closest = listOfNotNull(values.getOrNull(at), values.getOrNull(at - 1))
                .minByOrNull { abs(it.startMs - line.startMs) }
            val value = closest?.takeIf { abs(it.startMs - line.startMs) < 200L }?.text.orEmpty()
            // A sparse auxiliary track must not erase text already carried by the line.
            val usable = value.takeUnless { it.trim() in setOf("//", "null", "NULL") }.orEmpty()
            if (roman) line.copy(romanization = usable.ifBlank { line.romanization })
            else line.copy(translation = usable.ifBlank { line.translation })
        }
    }

    fun translated(lines: List<LyricLine>, translation: String): List<LyricLine> = align(lines, translation, false)
    fun romanized(lines: List<LyricLine>, roman: String): List<LyricLine> = align(lines, roman, true)

    /** Upper-bound search is deterministic even when two valid lyric rows share a timestamp. */
    fun activeIndex(lines: List<LyricLine>, positionMs: Long): Int {
        var low = 0
        var high = lines.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (lines[mid].startMs <= positionMs) low = mid + 1 else high = mid
        }
        return low - 1
    }
}
