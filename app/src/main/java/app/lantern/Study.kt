package app.lantern

import android.content.Context
import android.icu.text.Transliterator
import io.github.yinvoker.foxlet.ExternalModel
import io.github.yinvoker.foxlet.Foxlet
import io.github.yinvoker.foxlet.LanguagePair
import io.github.yinvoker.foxlet.ModelFiles
import java.io.Closeable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/** Own one instance per listening worker. All calls, including close, run serially off the UI thread. */
class Study(context: Context) : Closeable {
    private val app = context.applicationContext
    private val engine = lazy { runBlocking { Foxlet.create(app) } }
    private val models = mutableMapOf<String, ExternalModel>()
    private val dictionary = Lexicon(app.assets.open("study/words.lex").use { it.readBytes() })
    private val dialogue = Dialogue(app.assets.open("study/dialogue.tsv").bufferedReader().use { it.readLines() })
    private val simplified by lazy { Transliterator.getInstance("Traditional-Simplified") }
    private val romanizer by lazy { Transliterator.getInstance("Han-Latin") }

    private val pipeline = CaptionTranslation(dialogue, ::translate) { name ->
        dictionary.words(name, "") { key -> romanizer.transliterate(key) }
            .joinToString(" ") { it.pinyin }
    }

    fun render(utterance: Utterance): Caption {
        if (!utterance.continuous) reset()
        return render(utterance.source, null, utterance.language)
    }

    fun render(source: String, english: String?, language: String): Caption {
        val original = source.trim()
        val text = if (language == "zh") simplified.transliterate(original) else original
        val line = pipeline.render(text, english, language)
        // Segment once, after every direct and model-translated turn is in place.
        val words = dictionary.words(line.chinese, line.english) { key ->
            romanizer.transliterate(key).lowercase().takeUnless { it == key }.orEmpty()
        }
        return Caption(language, line.chinese, line.english, words)
    }

    fun reset() = pipeline.reset()

    private fun translate(text: String, source: String, target: String): String {
        if (text.isBlank()) return ""
        val model = models.getOrPut("$source-$target") { install(source, target) }
        return runBlocking { engine.value.translator.translate(text, model) }.trim()
    }

    /**
     * Foxlet loads ordinary files. The only files written here are the model weights,
     * never the input or output. Verify the private copy again on each session's first use.
     */
    private fun install(source: String, target: String): ExternalModel {
        val pair = "$source-$target"
        val manifest = app.assets.open("study/models.json").bufferedReader().use { JSONObject(it.readText()) }
        val files = manifest.getJSONObject(pair)
        val directory = File(app.noBackupFilesDir, "models/$pair")
        check(directory.isDirectory || directory.mkdirs()) { "Could not prepare the offline translator" }
        for (name in files.keys()) {
            val expected = files.getJSONObject(name).getString("sha256")
            val dest = File(directory, name)
            if (dest.isFile && dest.sha256() == expected) continue
            val pending = File.createTempFile("pack", ".tmp", directory)
            try {
                app.assets.open("study/$pair/$name").use { input ->
                    pending.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                }
                check(pending.sha256() == expected) { "Offline translation data damaged" }
                Files.move(pending.toPath(), dest.toPath(), ATOMIC_MOVE)
            } finally {
                pending.delete()
            }
        }
        return ExternalModel(LanguagePair(source, target), ModelFiles.fromDirectory(directory))
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val block = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(block)
                if (read < 0) break
                digest.update(block, 0, read)
            }
        }
        return digest.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }

    override fun close() {
        reset()
        if (engine.isInitialized()) runBlocking { engine.value.shutdown() }
    }
}
