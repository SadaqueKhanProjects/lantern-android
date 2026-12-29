package app.lantern

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decoder smoke test with the upstream X-ASR sample. Does not record or open a player. */
class SpeechDeviceTest {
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
