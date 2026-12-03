// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

/** 播放音量增强档位，以百分比表示的 PCM 增益倍率（100% = 原样播放）。 */
object VolumeBoost {
    /** 电视上逐档试听的常用梯度；100 为默认，不放大。 */
    val options = listOf(100, 110, 120, 130, 140, 150, 175, 200)

    const val DEFAULT = 100

    fun normalize(value: Int): Int = value.takeIf { it in options } ?: DEFAULT

    /** 偏好文件里可能存着旧值或非档位值，取其最接近的合法档位。 */
    fun fromStored(value: Int): Int = options.minByOrNull { kotlin.math.abs(it - value) } ?: DEFAULT

    fun label(value: Int): String = "$value%"

    fun gain(value: Int): Float = normalize(value) / 100f
}
