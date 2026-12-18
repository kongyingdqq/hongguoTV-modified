// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

/** 验证音量增强处理器在 16-bit / float PCM 上的放大、限幅与降级拷贝行为。 */
class VolumeGainAudioProcessorTest {
    private fun format(encoding: Int) = AudioProcessor.AudioFormat(48_000, 2, encoding)

    private fun le16(vararg samples: Int): ByteBuffer {
        val b = ByteBuffer.allocate(samples.size * 2)
        samples.forEach {
            b.put((it and 0xFF).toByte())
            b.put(((it shr 8) and 0xFF).toByte())
        }
        b.flip()
        return b
    }

    private fun read16(buffer: ByteBuffer): List<Int> {
        val out = mutableListOf<Int>()
        while (buffer.hasRemaining()) {
            val lo = buffer.get().toInt() and 0xFF
            val hi = buffer.get().toInt() and 0xFF
            out += ((hi shl 8) or lo).toShort().toInt()
        }
        return out
    }

    @Test
    fun pcm16_amplifiesLittleEndianSamples() {
        val p = VolumeGainAudioProcessor({ 1.5f })
        p.configure(format(C.ENCODING_PCM_16BIT))
        p.queueInput(le16(1000, -2000, 0, 4000))
        p.queueEndOfStream()
        assertEquals(listOf(1500, -3000, 0, 6000), read16(p.getOutput()))
    }

    @Test
    fun pcm16_clampsToInt16Range() {
        val p = VolumeGainAudioProcessor({ 3f })
        p.configure(format(C.ENCODING_PCM_16BIT))
        p.queueInput(le16(20000, -20000))
        p.queueEndOfStream()
        assertEquals(listOf(Short.MAX_VALUE.toInt(), Short.MIN_VALUE.toInt()), read16(p.getOutput()))
    }

    @Test
    fun pcm16_passthroughAtUnityGain() {
        val p = VolumeGainAudioProcessor({ 1f })
        p.configure(format(C.ENCODING_PCM_16BIT))
        p.queueInput(le16(1234, -5678, 0))
        p.queueEndOfStream()
        assertEquals(listOf(1234, -5678, 0), read16(p.getOutput()))
    }

    @Test
    fun float_amplifiesAndClamps() {
        val p = VolumeGainAudioProcessor({ 2f })
        val fmt = format(C.ENCODING_PCM_FLOAT)
        p.configure(fmt)
        val input = ByteBuffer.allocate(4 * 3)
        listOf(0.2f, -0.3f, 0.9f).forEach { f ->
            val bits = f.toBits()
            input.put((bits and 0xFF).toByte())
            input.put(((bits shr 8) and 0xFF).toByte())
            input.put(((bits shr 16) and 0xFF).toByte())
            input.put(((bits shr 24) and 0xFF).toByte())
        }
        input.flip()
        p.queueInput(input)
        p.queueEndOfStream()
        val out = p.getOutput()
        fun nextFloatLe(): Float {
            val b0 = out.get().toInt() and 0xFF
            val b1 = out.get().toInt() and 0xFF
            val b2 = out.get().toInt() and 0xFF
            val b3 = out.get().toInt() and 0xFF
            return Float.fromBits((b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0)
        }
        assertEquals(0.4f, nextFloatLe(), 0.0001f)
        assertEquals(-0.6f, nextFloatLe(), 0.0001f)
        assertEquals(1f, nextFloatLe(), 0.0001f)
    }

    @Test
    fun unsupportedEncoding_isInactive() {
        val p = VolumeGainAudioProcessor({ 1.5f })
        val configured = p.configure(format(C.ENCODING_PCM_24BIT))
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, configured)
        assertFalse(p.isActive())
    }
}
