package com.jarvis.assistant.screen

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.jarvis.assistant.security.SensitiveTextRedactor
import com.jarvis.assistant.vision.ImageVisionAnalyzer
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * On-device English + Devanagari OCR fallback used ONLY when Accessibility returns no readable text.
 * - Reuses cached ML Kit recognizers and runs Latin + Devanagari IN PARALLEL for lower latency.
 * - Processes frames strictly in memory, checks for blank/FLAG_SECURE frames first.
 * - Redacts OTPs, passwords, PINs, and API keys before returning recognized text.
 * - Never writes screenshots to disk and never logs recognized screen text.
 */
object ScreenOcrHelper {

    data class OcrResult(
        val text: String,
        val isProtectedOrBlank: Boolean,
        val failed: Boolean = false
    )

    private val latinClient: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val devanagariClient: TextRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    suspend fun recognizeEnglishAndDevanagari(bitmap: Bitmap): OcrResult = coroutineScope {
        if (ImageVisionAnalyzer.isFrameProtectedOrBlank(bitmap)) {
            return@coroutineScope OcrResult(text = "", isProtectedOrBlank = true)
        }

        val input = InputImage.fromBitmap(bitmap, 0)
        val latinDeferred = async { runRecognizer(latinClient, input) }
        val devanagariDeferred = async { runRecognizer(devanagariClient, input) }
        val latinLines = latinDeferred.await()
        val devanagariLines = devanagariDeferred.await()

        if (latinLines == null && devanagariLines == null) {
            return@coroutineScope OcrResult(text = "", isProtectedOrBlank = false, failed = true)
        }

        val merged = linkedSetOf<String>()
        latinLines?.forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty()) merged.add(trimmed)
        }
        devanagariLines?.forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty() && (trimmed.any { it.code in 0x0900..0x097F } || merged.isEmpty())) {
                merged.add(trimmed)
            }
        }
        val safeText = SensitiveTextRedactor.redact(merged.joinToString("\n").take(MAX_OCR_CHARS))
        OcrResult(
            text = safeText,
            isProtectedOrBlank = false
        )
    }

    private suspend fun runRecognizer(
        client: TextRecognizer,
        image: InputImage
    ): List<String>? = suspendCancellableCoroutine { cont ->
        client.process(image)
            .addOnSuccessListener { result ->
                val lines = result.textBlocks
                    .flatMap { block -> block.lines.map { it.text } }
                    .filter { it.isNotBlank() }
                if (cont.isActive) cont.resume(lines)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
    }

    private const val MAX_OCR_CHARS = 6_000
}
