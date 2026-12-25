package com.github.arthurkun.koo.imaging

import com.github.arthurkun.koo.OCRInitializationException
import org.opencv.android.OpenCVLoader

private val openCvReady: Unit by lazy {
    if (!OpenCVLoader.initLocal()) throw OCRInitializationException("Could not load the OpenCV Android runtime")
}

/**
 * Initializes OpenCV library.
 */
public actual fun initializeOpenCvRuntime() {
    openCvReady
}
