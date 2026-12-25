package com.github.arthurkun.koo

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.ceil

internal fun recognitionResizeWidth(width: Int, height: Int): Int {
    val ratio = width.toDouble() / height
    return minOf(ceil(TARGET_HEIGHT * ratio).toInt(), TARGET_WIDTH)
}

/** Direct buffers are zero-filled, including the right-hand padding in normalized space. */
internal inline fun recognitionTensor(env: OrtEnvironment, fill: (FloatBuffer) -> Unit): OnnxTensor {
    val bytes = CHANNELS * TARGET_HEIGHT * TARGET_WIDTH * Float.SIZE_BYTES
    val buffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).asFloatBuffer()
    fill(buffer)
    return OnnxTensor.createTensor(
        env,
        buffer,
        longArrayOf(1, CHANNELS.toLong(), TARGET_HEIGHT.toLong(), TARGET_WIDTH.toLong()),
    )
}

internal inline fun FloatBuffer.putRecognitionRow(y: Int, width: Int, pixel: (x: Int, channel: Int) -> Float) {
    for (x in 0 until width) {
        for (c in 0 until CHANNELS) {
            val normalized = (pixel(x, c) / 255.0f - 0.5f) / 0.5f
            put(c * TARGET_HEIGHT * TARGET_WIDTH + y * TARGET_WIDTH + x, normalized)
        }
    }
}
