package com.jarvis.assistant.screen

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.jarvis.assistant.vision.ImageVisionAnalyzer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * On-device English + Devanagari OCR fallback used ONLY when Accessibility returns no readable text.
 * Processes frames strictly in memory, checks for blank/FLAG_SECURE frames first, never writes
 * screenshots to disk, and never logs recognized screen text.
 */
object ScreenOcrHelper {

    data class OcrResult(
        val text: String,
        val isProtectedOrBlank: Boolean,
        val failed: Boolean = false
    )

    suspend fun recognizeEnglishAndDevanagari(bitmap: Bitmap): OcrResult {
        if (ImageVisionAnalyzer.isFrameProtectedOrBlank(bitmap)) {
            return OcrResult(text = "", isProtectedOrBlank = true)
        }

        val input = InputImage.fromBitmap(bitmap, 0)
        val latinLines = runRecognizer(
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS),
            input
        )
        val devanagariLines = runRecognizer(
            TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()),
            input
        )

        if (latinLines == null && devanagariLines == null) {
            return OcrResult(text = "", isProtectedOrBlank = false, failed = true)
        }

        val merged = linkedSetOf<String>()
        latinLines?.forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty()) merged.add(trimmed)
        }
        devanagariLines?.forEach { line ->
            val trimmed = line.trim()
            // Keep Devanagari lines (or lines containing non-ASCII characters not already captured).
            if (trimmed.isNotEmpty() && (trimmed.any { it.code in 0x0900..0x097F } || merged.isEmpty())) {
                merged.add(trimmed)
            }
        }
        return OcrResult(
            text = merged.joinToString("\n").take(MAX_OCR_CHARS),
            isProtectedOrBlank = false
        )
    }

    private suspend fun runRecognizer(
        client: com.google.mlkit.vision.text.TextRecognizer,
        image: InputImage
    ): List<String>? = suspendCancellableCoroutine { cont ->
        client.process(image)
            .addOnSuccessListener { result ->
                val lines = result.textBlocks
                    .flatMap { block -> block.lines.map { it.text } }
                    .filter { it.isNotBlank() }
                client.close()
                if (cont.isActive) cont.resume(lines)
            }
            .addOnFailureListener {
                client.close()
                if (cont.isActive) cont.resume(null)
            }
        cont.invokeOnCancellation {
            runCatching { client.close() }
        }
    }

    private const val MAX_OCR_CHARS = 6_000
}
