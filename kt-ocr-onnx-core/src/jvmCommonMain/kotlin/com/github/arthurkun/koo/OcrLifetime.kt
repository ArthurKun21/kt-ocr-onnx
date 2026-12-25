package com.github.arthurkun.koo

/**
 * Stops admission immediately on close. The last request releases resources synchronously, even
 * on cancellation. Never hold the monitor across a suspension, native call or user callback:
 * close may run on the same thread that an active request needs to resume.
 */
@InternalKtOcrONNXApi
public class OcrLifetime(private val release: () -> Unit) : AutoCloseable {
    private val lock = Any()
    private var active = 0
    private var closed = false

    public fun checkOpen(): Unit = synchronized(lock) {
        if (closed) throw OCRClosedException("OCR service is already closed")
    }

    public suspend fun <T> withRequest(block: suspend () -> T): T {
        synchronized(lock) {
            if (closed) throw OCRClosedException("OCR service is already closed")
            active++
        }
        return try {
            block()
        } finally {
            val dispose = synchronized(lock) {
                active--
                closed && active == 0
            }
            if (dispose) release()
        }
    }

    public override fun close() {
        val dispose = synchronized(lock) {
            if (closed) return
            closed = true
            active == 0
        }
        if (dispose) release()
    }
}
