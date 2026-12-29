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
        val selected = rows.filter { it.startsWith(args.getString("group").orEmpty()) }
        assertTrue(selected.isNotEmpty())
        Speech(inst.targetContext.assets).use { speech ->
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
                }
            }
        }
    }
}
