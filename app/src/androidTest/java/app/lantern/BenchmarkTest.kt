package app.lantern

import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in reference replay in the isolated test APK. Never opens a recorder or writes dialogue. */
class BenchmarkTest {
    // A concept check can accept synonyms. It cannot grade fluency or rule out added details.
    private class Checks(chinese: String, english: String) {
        private fun patterns(value: String) = if (value == "-") emptyList() else value.split(';').map {
            require(it.isNotBlank())
            Regex(it, RegexOption.IGNORE_CASE)
        }
        private val zh = patterns(chinese)
        private val en = patterns(english)
        init {
            require(zh.isNotEmpty() || en.isNotEmpty()) { "Provide at least one concept" }
        }

        fun score(lines: List<Caption>): List<Int> {
            if (lines.isEmpty()) return listOf(0, zh.size, 0, en.size)
            val han = lines.joinToString("") { it.chinese }
            val english = lines.joinToString(" ") { it.english }
            return listOf(zh.count { it.containsMatchIn(han) }, zh.size,
                en.count { it.containsMatchIn(english) }, en.size)
        }
    }

    private fun units(text: String, lang: String): List<String> {
        val pattern = when (lang) {
            "en" -> Regex("[a-z0-9']+")
            "ko" -> Regex("[가-힣a-z0-9]")
            else -> Regex("[一-鿿a-z0-9]")
        }
        return pattern.findAll(text.lowercase().replace('’', '\'')).map { it.value }.toList()
    }

    private fun edits(left: List<String>, right: List<String>): Int {
        var row = IntArray(left.size + 1) { it }
        for ((i, token) in right.withIndex()) {
            val next = IntArray(row.size)
            next[0] = i + 1
            for (j in left.indices) {
                next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (left[j] == token) 0 else 1)
            }
            row = next
        }
        return row.last()
    }

    @Test fun compare() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("benchmark") == "true")
        val inst = InstrumentationRegistry.getInstrumentation()
        val files = inst.context.assets
        val rows = files.open("bench.tsv").bufferedReader().use { it.readLines() }
        // Bound short, paired replays without repackaging the source clips between runs.
        val limit = args.getString("limit")?.toInt() ?: rows.size
        require(limit > 0)
        val selected = rows.filter { it.startsWith(args.getString("group").orEmpty()) }.take(limit)
        assertTrue(selected.isNotEmpty())
        val checks = if (args.getString("checks") == "true") {
            buildMap<String, Checks> {
                files.open("checks.tsv").bufferedReader().forEachLine {
                    val fields = it.split('\t')
                    require(fields.size == 3) { "Expected ID and two concept fields" }
                    val (id, chinese, english) = fields
                    require(put(id, Checks(chinese, english)) == null) { "Duplicate concept ID" }
                }
            }
        } else null
        val speed = args.getString("playbackSpeed")?.toInt() ?: 100
        require(speed in PlaybackSpeed.rates)
        Speech(inst.targetContext.assets, speed).use { speech ->
            Study(inst.targetContext).use { study ->
                for (row in selected) {
                    val (id, lang, reference) = row.split('\t', limit = 3)
                    val raw = files.open("bench/$id.pcm").use { it.readBytes() }
                    val input = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                    val samples = FloatArray(raw.size / 2) { input.short / 32768f }
                    val heard = mutableListOf<String>()
                    val captions = mutableListOf<Caption>()
                    val sink: (String, String?, String) -> Unit = { text, en, detected ->
                        val line = study.render(text, en, detected)
                        if (detected == lang) heard.add(if (lang == "zh") line.chinese else text)
                        captions.add(line)
                    }
                    val start = SystemClock.elapsedRealtime()
                    study.reset()
                    speech.accept(samples, sink)
                    speech.finish(sink)
                    val elapsed = SystemClock.elapsedRealtime() - start
                    val ref = units(reference, lang)
                    val distance = edits(ref, units(heard.joinToString(" "), lang))
                    val full = captions.isNotEmpty() && captions.all {
                        it.english.isNotBlank() && it.chinese.any { ch -> ch in '一'..'鿿' } &&
                            it.words.any { word -> word.pinyin.isNotBlank() && word.meaning.isNotBlank() }
                    }
                    val correct = captions.isNotEmpty() && captions.all { it.language == lang }
                    val values = listOf(id, distance, ref.size, correct, captions.size, full, samples.size, elapsed)
                    inst.sendStatus(2, Bundle().apply { putString("lantern", values.joinToString(",")) })
                    if (checks != null) {
                        val check = checks.getValue(id)
                        study.reset()
                        val clean = study.render(reference, null, lang)
                        val scores = listOf(id) + check.score(listOf(clean)) +
                            check.score(captions.filter { it.language == lang })
                        inst.sendStatus(2, Bundle().apply { putString("concepts", scores.joinToString(",")) })
                    }
                }
            }
        }
    }
}
