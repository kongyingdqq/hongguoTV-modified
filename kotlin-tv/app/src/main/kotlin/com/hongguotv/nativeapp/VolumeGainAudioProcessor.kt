// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * 播放音量增强：在 PCM 输出阶段按倍率放大样本，突破 Media3 `Player.setVolume` 的 [0,1] 上限。
 *
 * 增益通过 [gain] 实时读取，因此用户在设置里调整后立即生效，无需重建播放器。为此本处理器
 * 在 PCM 音轨上始终处于激活状态（configure 只在音轨切换时发生，不能依赖动态增益判定激活），
 * 倍率 <= 1 时退化为纯拷贝，开销可忽略。仅处理 16-bit / float PCM；对 16-bit 与 float 分别
 * 限幅，避免放大后溢出产生爆音。Media3 的处理器链只跑 PCM 直通，透传/离Load不受影响。
 *
 * 样本读写采用逐字节方式，显式按 little-endian 组装，避免依赖视图 ByteBuffer 的 order 状态。
 */
@UnstableApi
internal class VolumeGainAudioProcessor(
    private val gain: () -> Float,
) : BaseAudioProcessor() {
    private var encoding = C.ENCODING_INVALID

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        encoding = inputAudioFormat.encoding
        // 仅处理常见 PCM 编码；其他编码保持原样交给后续处理器。
        return if (encoding == C.ENCODING_PCM_16BIT || encoding == C.ENCODING_PCM_FLOAT) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    // 只在支持的 PCM 编码上激活；一旦激活便恒定，这样播放中改增益不会因错过 configure 而失效。
    override fun isActive(): Boolean =
        encoding == C.ENCODING_PCM_16BIT || encoding == C.ENCODING_PCM_FLOAT

    override fun queueInput(inputBuffer: ByteBuffer) {
        val position = inputBuffer.position()
        val limit = inputBuffer.limit()
        val size = limit - position
        if (size == 0) return
        val factor = gain()
        val output = replaceOutputBuffer(size)
        if (factor <= 1f) {
            for (i in position until limit) output.put(inputBuffer.get(i))
        } else if (encoding == C.ENCODING_PCM_16BIT) {
            // 16-bit little endian：低字节在前，按 int16 放大后夹回范围再写回。
            var i = position
            while (i < limit) {
                val sample = (inputBuffer.get(i).toInt() and 0xFF) or
                    ((inputBuffer.get(i + 1).toInt() and 0xFF) shl 8)
                val signed = sample.toShort().toInt()
                val amplified = (signed * factor).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                output.put((amplified and 0xFF).toByte())
                output.put(((amplified shr 8) and 0xFF).toByte())
                i += 2
            }
        } else {
            // float32 little endian：按位组装 IEEE-754，放大后夹到 [-1, 1]。
            var i = position
            while (i < limit) {
                val bits = (inputBuffer.get(i).toInt() and 0xFF) or
                    ((inputBuffer.get(i + 1).toInt() and 0xFF) shl 8) or
                    ((inputBuffer.get(i + 2).toInt() and 0xFF) shl 16) or
                    ((inputBuffer.get(i + 3).toInt() and 0xFF) shl 24)
                val amplified = (Float.fromBits(bits) * factor).coerceIn(-1f, 1f)
                val outBits = amplified.toBits()
                output.put((outBits and 0xFF).toByte())
                output.put(((outBits shr 8) and 0xFF).toByte())
                output.put(((outBits shr 16) and 0xFF).toByte())
                output.put(((outBits shr 24) and 0xFF).toByte())
                i += 4
            }
        }
        inputBuffer.position(limit)
        output.flip()
    }

    override fun onReset() {
        encoding = C.ENCODING_INVALID
    }
}
