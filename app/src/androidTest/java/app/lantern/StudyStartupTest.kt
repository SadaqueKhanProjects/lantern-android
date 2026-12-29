package app.lantern

import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt in with -e studyStartup true. No audio, production model files or viewer text. */
class StudyStartupTest {
    @Test fun compareFirstUseAndRestart() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("studyStartup") == "true")
        compare("en", "en-zh-Hans", "The red suitcase weighs seventeen kilograms.")
        compare("zh", "zh-Hans-en", "红色的行李箱重十七公斤。")
        compare("ko", "ko-en", "빨간 여행 가방의 무게는 십칠 킬로그램이에요.")
    }

    private fun compare(language: String, pair: String, phrase: String) {
        val runner = InstrumentationRegistry.getInstrumentation()
        val app = runner.targetContext
        val root = Files.createTempDirectory(app.cacheDir.toPath(), "study-startup-").toFile()
        val isolated = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = root
        }
        // Microseconds inside render only, in order: empty directory, warm repeat,
        // new Study with installed files, new Study with a damaged private copy.
        val times = mutableListOf<Long>()
        fun timed(study: Study): Caption {
            study.reset()
            val start = SystemClock.elapsedRealtimeNanos()
            val caption = study.render(phrase, null, language)
            times.add((SystemClock.elapsedRealtimeNanos() - start) / 1_000)
            return caption
        }
        try {
            val first = Study(isolated).use { study ->
                val line = timed(study)
                assertTrue(line.chinese.isNotBlank() && line.english.isNotBlank())
                assertTrue(line == timed(study))
                line
            }
            assertTrue(first == Study(isolated).use { timed(it) })

            // Both sessions are closed. Change one byte without changing the file length.
            val model = File(root, "models/$pair").listFiles()!!.single { it.name.startsWith("model.") }
            val original = RandomAccessFile(model, "rw").use { file ->
                val byte = file.readUnsignedByte()
                file.seek(0)
                file.writeByte(byte xor 1)
                byte
            }
            assertTrue(first == Study(isolated).use { timed(it) })
            assertTrue(model.inputStream().use { it.read() } == original)
            // Korean can require both translation steps, so label the complete path.
            val route = if (language == "ko") "ko-en-zh-Hans" else pair
            runner.sendStatus(2, Bundle().apply { putString("studyUs", "$route,${times.joinToString(",")}") })
        } finally {
            assertTrue(root.deleteRecursively())
        }
    }
}
