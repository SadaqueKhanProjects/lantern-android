package app.lantern

import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.Closeable

/** The decoder knows when speech was adjacent even if processing took longer than playback. */
data class Utterance(val source: String, val language: String, val continuous: Boolean)

/** Create, use and close on one background worker. No recording or file storage. */
class Speech(private val assets: AssetManager) : Closeable {
    private val detector = Vad(
        assets, VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(model = "speech/silero_vad.onnx"),
            sampleRate = SpeechFrames.RATE,
            numThreads = 1,
        )
    )
    private val frames = SpeechFrames(detector::compute)
    private val whisper = lazy {
        OfflineRecognizer(
            assets, OfflineRecognizerConfig(
                modelConfig = OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = "speech/small-encoder.int8.onnx",
                        decoder = "speech/small-decoder.int8.onnx",
                        language = "", // Detect anew for each phrase.
                        task = "transcribe",
                        tailPaddings = 450,
                    ),
                    tokens = "speech/small-tokens.txt",
                    modelType = "whisper",
                    numThreads = 3,
                ),
            )
        )
    }
    // X-ASR covers English and Mandarin. Korean-only sessions never load this model.
    private val bilingual = lazy {
        OnlineRecognizer(
            assets, OnlineRecognizerConfig(
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = "speech/encoder.int8.onnx",
                        decoder = "speech/decoder.onnx",
                        joiner = "speech/joiner.int8.onnx",
                    ),
                    tokens = "speech/tokens.txt",
                    modelType = "zipformer2",
                    numThreads = 2,
                ),
                enableEndpoint = false,
                decodingMethod = "modified_beam_search",
                maxActivePaths = 4,
            )
        )
    }
    private val tail = FloatArray(35_200) // 2.2 s of lookahead, supplied without waiting for playback.
    private var previous: String? = null
    private var closed = false

    fun accept(samples: FloatArray, emit: (Utterance) -> Unit) {
        check(!closed)
        frames.accept(samples) { audio, adjacent, pace -> recognize(audio, adjacent, pace, emit) }
        // Load Whisper on this same worker while the first phrase is still being
        // spoken. Silence and short clicks should never pay the model's startup cost.
        if (!whisper.isInitialized() && frames.hasSpeech()) whisper.value
    }

    fun finish(emit: (Utterance) -> Unit) {
        check(!closed)
        frames.finish { audio, adjacent, pace -> recognize(audio, adjacent, pace, emit) }
        resetRecognition()
    }

    /** A gap in audio must not join words or language hints across the break. */
    fun reset() {
        check(!closed)
        frames.reset()
        resetRecognition()
    }

    private fun resetRecognition() {
        detector.reset()
        previous = null
    }

    private fun recognize(
        audio: FloatArray, adjacent: Boolean, pace: SpeechPace, emit: (Utterance) -> Unit
    ) {
        // Keep X-ASR on the original samples. Expanding its input cost English words.
        val normalized = SpeechTempo.forWhisper(audio, pace)
        val multi = whisper.value
        val stream = multi.createStream()
        val result = try {
            // Only carry the language of a nearby reply when there is too little
            // speech to identify a fresh language. Never prompt with prior words.
            val hint = previous?.takeIf { adjacent && pace.shortReply(audio.size) && it != "en" }
            if (hint != null) stream.setOption("language", hint)
            else stream.setOption("language_candidates", "en,zh,ko")
            stream.setOption("max_tokens_per_second", "10")
            stream.acceptWaveform(normalized, SpeechFrames.RATE)
            multi.decode(stream)
            multi.getResult(stream)
        } finally {
            stream.release()
        }
        val prior = previous
        previous = null
        val source = chooseTranscript(result.lang, result.text.trim()) {
            val decoder = bilingual.value
            val speech = decoder.createStream()
            try {
                speech.acceptWaveform(audio, SpeechFrames.RATE)
                speech.acceptWaveform(tail, SpeechFrames.RATE)
                speech.inputFinished()
                while (decoder.isReady(speech)) decoder.decode(speech)
                decoder.getResult(speech).text.trim()
            } finally {
                speech.release()
            }
        }
        val language = speechLanguage(source) ?: return
        previous = language
        // Translation runs downstream. Keep the exact Korean words for the ko→en model.
        emit(Utterance(source, language, adjacent && prior == language))
    }

    override fun close() {
        if (closed) return
        closed = true
        frames.reset()
        detector.release()
        if (whisper.isInitialized()) whisper.value.release()
        if (bilingual.isInitialized()) bilingual.value.release()
    }
}

/**
 * Whisper detects the language and transcribes Korean. Prefer the bilingual
 * decoder on English to avoid repetition loops, but keep the first pass if the
 * second one is empty or substitutes Chinese sounds for English words.
 */
internal fun chooseTranscript(detected: String, firstPass: String, decodeBilingual: () -> String): String =
    when (detected) {
        "zh" -> decodeBilingual().ifBlank { firstPass }
        "en" -> decodeBilingual().takeIf { speechLanguage(it) == "en" } ?: firstPass
        else -> firstPass
    }

/** A short utterance may be labelled Mandarin while the actual text is English. */
internal fun speechLanguage(text: String): String? = when {
    text.isBlank() || text.startsWith('[') || text.startsWith('(') -> null
    text.any { it in '가'..'힣' } -> "ko"
    text.any { it in '㐀'..'鿿' } -> "zh"
    text.any { it in 'a'..'z' || it in 'A'..'Z' || it.isDigit() } -> "en"
    else -> null
}
