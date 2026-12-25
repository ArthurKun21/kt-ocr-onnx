package com.github.arthurkun.koo

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@InternalKtOcrONNXApi
public suspend fun readOcrInput(read: () -> ByteArray): ByteArray = withContext(Dispatchers.IO) {
    try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: OCRException) {
        throw e
    } catch (e: Exception) {
        throw OCRIOException("Failed to read image input", e)
    }
}
