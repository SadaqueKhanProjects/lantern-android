package app.lantern

import android.content.res.AssetManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

internal fun AssetManager.pcm16(path: String): ShortBuffer {
    val bytes = open(path).use { it.readBytes() }
    require(bytes.isNotEmpty() && bytes.size % Short.SIZE_BYTES == 0) { "Incomplete PCM fixture: $path" }
    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
}

internal fun ShortBuffer.readSamples(count: Int = remaining()) = FloatArray(count) { get().pcmFloat() }
