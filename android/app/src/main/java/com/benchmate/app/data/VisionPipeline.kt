package com.benchmate.app.data

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import androidx.camera.core.ImageProxy
import com.benchmate.app.domain.OcrContextExtractor
import com.benchmate.app.model.ActiveContext
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.imgproc.Imgproc
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class LiveSharpnessState(
    val laplacianVariance: Double = 0.0,
    val isSharp: Boolean = false
)

sealed interface ScanPipelineResult {
    data class SharpSuccess(
        val laplacianVariance: Double,
        val rawOcrText: String,
        val activeContext: ActiveContext,
        val jpegBytes: ByteArray,
        val processingMs: Long
    ) : ScanPipelineResult

    data class RejectedBlurry(
        val laplacianVariance: Double,
        val threshold: Double
    ) : ScanPipelineResult

    data class Error(val message: String) : ScanPipelineResult
}

class VisionPipeline(
    private val blurThreshold: Double = OcrContextExtractor.DEFAULT_BLUR_THRESHOLD
) {
    private val textRecognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    val isOpenCvReady: Boolean

    init {
        isOpenCvReady = ensureOpenCvLoaded()
    }

    /**
     * Calcola la varianza del Laplaciano direttamente dal piano Y (luminanza) di CameraX.
     * Rilascia esplicitamente tutte le Mat OpenCV; la chiusura di ImageProxy resta al chiamante.
     */
    fun analyzeSharpness(imageProxy: ImageProxy): LiveSharpnessState {
        if (!isOpenCvReady) return LiveSharpnessState()

        val yPlane = imageProxy.planes.firstOrNull() ?: return LiveSharpnessState()
        val width = imageProxy.width
        val height = imageProxy.height
        val rowStride = yPlane.rowStride
        val buffer = yPlane.buffer
        buffer.rewind()

        val yBytes = ByteArray(width * height)
        if (rowStride == width) {
            buffer.get(yBytes, 0, yBytes.size)
        } else {
            val rowBuffer = ByteArray(rowStride)
            for (row in 0 until height) {
                val remaining = buffer.remaining()
                val toRead = minOf(rowStride, remaining)
                buffer.get(rowBuffer, 0, toRead)
                System.arraycopy(rowBuffer, 0, yBytes, row * width, minOf(width, toRead))
            }
        }

        val grayMat = Mat(height, width, CvType.CV_8UC1)
        val laplacianMat = Mat()
        val mean = MatOfDouble()
        val stdDev = MatOfDouble()

        return try {
            grayMat.put(0, 0, yBytes)
            Imgproc.Laplacian(grayMat, laplacianMat, CvType.CV_64F)
            Core.meanStdDev(laplacianMat, mean, stdDev)
            val std = stdDev.get(0, 0)?.firstOrNull() ?: 0.0
            val variance = std * std
            LiveSharpnessState(
                laplacianVariance = variance,
                isSharp = OcrContextExtractor.isSharp(variance, blurThreshold)
            )
        } finally {
            grayMat.release()
            laplacianMat.release()
            mean.release()
            stdDev.release()
        }
    }

    /**
     * Valuta uno scatto fermo (ImageCapture): scarta in locale se sfocato, altrimenti esegue ML Kit OCR.
     */
    suspend fun processCapturedFrame(
        bitmap: Bitmap,
        rotationDegrees: Int,
        jpegQuality: Int = 85
    ): ScanPipelineResult = withContext(Dispatchers.Default) {
        val startMs = System.currentTimeMillis()
        val rotated = rotateBitmapIfNeeded(bitmap, rotationDegrees)

        try {
            val variance = computeBitmapLaplacianVariance(rotated)
            if (!OcrContextExtractor.isSharp(variance, blurThreshold)) {
                return@withContext ScanPipelineResult.RejectedBlurry(
                    laplacianVariance = variance,
                    threshold = blurThreshold
                )
            }

            val rawText = runMlKitOcr(rotated)
            val activeContext = OcrContextExtractor.extractActiveContext(
                rawOcrText = rawText,
                capturedAtMillis = System.currentTimeMillis()
            )
            val jpegBytes = compressToJpeg(rotated, jpegQuality)
            val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)

            ScanPipelineResult.SharpSuccess(
                laplacianVariance = variance,
                rawOcrText = rawText,
                activeContext = activeContext,
                jpegBytes = jpegBytes,
                processingMs = elapsedMs
            )
        } catch (e: Exception) {
            Log.e(TAG, "Vision pipeline failed", e)
            ScanPipelineResult.Error(e.message ?: "Errore analisi immagine")
        } finally {
            if (rotated !== bitmap) {
                rotated.recycle()
            }
        }
    }

    private fun computeBitmapLaplacianVariance(bitmap: Bitmap): Double {
        if (!isOpenCvReady) return blurThreshold

        val rgbaMat = Mat()
        val grayMat = Mat()
        val laplacianMat = Mat()
        val mean = MatOfDouble()
        val stdDev = MatOfDouble()

        return try {
            Utils.bitmapToMat(bitmap, rgbaMat)
            Imgproc.cvtColor(rgbaMat, grayMat, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.Laplacian(grayMat, laplacianMat, CvType.CV_64F)
            Core.meanStdDev(laplacianMat, mean, stdDev)
            val std = stdDev.get(0, 0)?.firstOrNull() ?: 0.0
            std * std
        } finally {
            rgbaMat.release()
            grayMat.release()
            laplacianMat.release()
            mean.release()
            stdDev.release()
        }
    }

    private suspend fun runMlKitOcr(bitmap: Bitmap): String =
        suspendCancellableCoroutine { continuation ->
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            textRecognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    if (continuation.isActive) {
                        continuation.resume(visionText.text)
                    }
                }
                .addOnFailureListener { e ->
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }
        }

    private fun rotateBitmapIfNeeded(source: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees == 0) return source
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun compressToJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    fun close() {
        textRecognizer.close()
    }

    companion object {
        private const val TAG = "BenchMateVision"

        @Volatile
        private var openCvLoaded = false

        private fun ensureOpenCvLoaded(): Boolean {
            if (openCvLoaded) return true
            synchronized(this) {
                if (!openCvLoaded) {
                    openCvLoaded = OpenCVLoader.initLocal()
                    Log.d(TAG, "OpenCVLoader.initLocal() = $openCvLoaded")
                }
            }
            return openCvLoaded
        }
    }
}