package app.lantern

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decoder smoke test with the upstream X-ASR sample. Does not record or open a player. */
class SpeechDeviceTest {
    @Test fun firstPlaybackBlockAfterUnloadingStillReachesBothModels() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val data = runner.context.assets.open("bilingual.pcm").use { it.readBytes() }
        val audio = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val queue = AudioBacklog()
        val activity = AudioActivity(0, CheckIn(0))
        var now = 0L
        // Retain only flags, never the recognised lines.
        val languages = mutableListOf<String>()
        CaptionDecoder(runner.targetContext, queue::isCurrent) { _, caption ->
            assertTrue(caption.words.any { it.pinyin.isNotBlank() })
            assertTrue(caption.english.isNotBlank())
            languages.add(caption.language)
        }.use { decoder ->
            fun feed(samples: ShortArray) {
                now += 80
                if (activity.accept(now, samples)) {
                    assertTrue(!queue.offer(FloatArray(samples.size) { samples[it] / 32768f }))
                    decoder.accept(checkNotNull(queue.poll()))
                }
            }
            fun play(): List<String> {
                languages.clear()
                audio.rewind()
                while (audio.hasRemaining()) {
                    val block = ShortArray(1280)
                    audio.get(block, 0, minOf(block.size, audio.remaining()))
                    feed(block)
                }
                repeat(15) { feed(ShortArray(1280)) }
                assertTrue("Missing bilingual output", languages.containsAll(listOf("en", "zh")))
                return languages.toList()
            }
            val first = play()
            now += AudioActivity.RELEASE
            assertTrue(!activity.accept(now, null) && activity.quiet)
            queue.breakStream()
            assertTrue(activity.releaseModels(now))
            decoder.unload()
            decoder.unload()
            assertTrue(first == play())
        }
    }

    @Test fun packagedRuntimeRecognizesSpeechAndIgnoresSilence() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val data = runner.context.assets.open("bilingual.pcm").use { it.readBytes() }
        val pcm = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val captions = mutableListOf<Pair<String, String>>()
        val emit: (String, String?, String) -> Unit = { source, _, lang -> captions.add(lang to source) }
        Speech(runner.targetContext.assets).use { speech ->
            speech.accept(FloatArray(16_000), emit)
            assertTrue(captions.isEmpty())
            speech.reset()
            while (pcm.hasRemaining()) {
                val samples = FloatArray(minOf(1280, pcm.remaining())) { pcm.get() / 32768f }
                speech.accept(samples, emit)
            }
            assertTrue("No captions before stop", captions.isNotEmpty())
            speech.finish(emit)
            val count = captions.size
            speech.finish(emit)
            assertEquals(count, captions.size)
            assertTrue("Missing Mandarin", captions.any { it.first == "zh" && "昨天" in it.second })
            assertTrue("Missing English", captions.any { "tomorrow" in it.second.lowercase() })
        }
    }
}
