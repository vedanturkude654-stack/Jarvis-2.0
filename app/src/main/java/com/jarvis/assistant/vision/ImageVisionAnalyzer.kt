package com.jarvis.assistant.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.network.GeminiApiDiagnostics
import com.jarvis.assistant.network.GeminiApiError
import com.jarvis.assistant.network.GeminiErrorKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import kotlin.math.abs

data class VisionAnalysisResult(
    val ok: Boolean,
    val question: String,
    val answerText: String,
    val isProtectedOrUnreadable: Boolean = false,
    val error: String? = null
)

/**
 * On-demand Gemini multimodal image & screen analyzer (in-memory only — NEVER saves screenshots).
 * Reads text (Hindi, Marathi, English), objects, documents, and questions; explains, translates,
 * summarises, and guides without tapping or typing in other apps.
 */
class ImageVisionAnalyzer(
    private val preferences: JarvisPreferences,
    private val httpClient: OkHttpClient = GeminiApiDiagnostics.buildRestClient()
) {

    suspend fun analyzeUri(
        context: Context,
        uri: Uri,
        question: String = DEFAULT_PROMPT
    ): VisionAnalysisResult = withContext(Dispatchers.IO) {
        val bitmap = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull() ?: return@withContext VisionAnalysisResult(
            ok = false,
            question = question,
            answerText = "I couldn't read that image. Try another photo or screenshot.",
            isProtectedOrUnreadable = true,
            error = "decode_failed"
        )
        try {
            analyzeBitmap(bitmap, question, isScreenCapture = false)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun analyzeBitmap(
        bitmap: Bitmap,
        question: String = DEFAULT_PROMPT,
        isScreenCapture: Boolean = false
    ): VisionAnalysisResult = withContext(Dispatchers.IO) {
        val cleanQuestion = question.trim().ifEmpty { DEFAULT_PROMPT }

        if (isFrameProtectedOrBlank(bitmap)) {
            val msg = if (isScreenCapture) {
                "This screen appears protected or blank (for example FLAG_SECURE on a banking/DRM app), so I can't read its contents."
            } else {
                "This image looks blank or unreadable, so I can't extract useful text or details."
            }
            return@withContext VisionAnalysisResult(
                ok = false,
                question = cleanQuestion,
                answerText = msg,
                isProtectedOrUnreadable = true,
                error = "protected_or_blank"
            )
        }

        val apiKey = preferences.getApiKey()
        if (apiKey.isNullOrBlank()) {
            return@withContext VisionAnalysisResult(
                ok = false,
                question = cleanQuestion,
                answerText = "Add your Gemini API key in Settings so Jarvis can read images and screens.",
                error = "missing_api_key"
            )
        }

        val jpegBytes = compressDownscaled(bitmap)
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val langHint = preferences.getLanguage().let { lang ->
            when {
                lang.startsWith("hi", true) -> "Reply in natural Hindi."
                lang.startsWith("mr", true) -> "Reply in natural Marathi."
                else -> "Reply in the same language as the user's question (English, Hindi, Hinglish, or Marathi)."
            }
        }

        val prompt = buildString {
            append("You are Jarvis reading an ")
            append(if (isScreenCapture) "Android screen frame" else "image")
            append(". Read any Hindi, Marathi, or English text, objects, documents, or questions carefully. ")
            append("You can explain, translate, summarise, and guide the user. Never claim you tapped or typed anything. ")
            append("If the image is unreadable or protected, say so honestly. ")
            append(langHint).append("\nUser request: ").append(cleanQuestion)
        }

        val body = JsonObject().apply {
            add("contents", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "user")
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", prompt) })
                        add(JsonObject().apply {
                            add("inline_data", JsonObject().apply {
                                addProperty("mime_type", "image/jpeg")
                                addProperty("data", b64)
                            })
                        })
                    })
                })
            })
        }

        var lastError: GeminiApiError? = null
        for (model in GeminiApiDiagnostics.REST_MODELS) {
            val url = GeminiApiDiagnostics.generateContentUrl(model)
            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey.trim())
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val (text, err) = try {
                httpClient.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        GeminiApiDiagnostics.logHttpError("vision", model, res.code, raw)
                        return@use null to GeminiApiDiagnostics.classifyHttpError(res.code, raw, model)
                    }
                    val root = JsonParser.parseString(raw).asJsonObject
                    val parts = root.getAsJsonArray("candidates")?.firstOrNull()
                        ?.asJsonObject?.getAsJsonObject("content")?.getAsJsonArray("parts")
                    val answer = parts?.mapNotNull { it.asJsonObject.get("text")?.asString?.trim() }
                        ?.filter { it.isNotEmpty() }
                        ?.joinToString("\n")
                        ?.takeIf { it.isNotBlank() }
                    answer to (if (answer == null) GeminiApiError(GeminiErrorKind.UNKNOWN, "Gemini returned an empty vision response.", model = model) else null)
                }
            } catch (e: Throwable) {
                GeminiApiDiagnostics.logException("vision", model, e)
                null to GeminiApiDiagnostics.classifyThrowable(e, model)
            }

            if (!text.isNullOrBlank()) {
                return@withContext VisionAnalysisResult(
                    ok = true,
                    question = cleanQuestion,
                    answerText = text.trim()
                )
            }
            lastError = err
            if (err != null && !err.shouldTryFallbackModel) {
                return@withContext VisionAnalysisResult(
                    ok = false,
                    question = cleanQuestion,
                    answerText = err.userMessage,
                    error = err.kind.code
                )
            }
        }

        val finalErr = lastError ?: GeminiApiError(GeminiErrorKind.UNKNOWN, "Image analysis failed without a response from Gemini.")
        VisionAnalysisResult(
            ok = false,
            question = cleanQuestion,
            answerText = finalErr.userMessage,
            error = finalErr.kind.code
        )
    }

    private fun compressDownscaled(src: Bitmap): ByteArray {
        val maxSide = 1280
        val scale = maxOf(src.width, src.height).let { largest ->
            if (largest > maxSide) maxSide.toFloat() / largest.toFloat() else 1f
        }
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                src,
                (src.width * scale).toInt().coerceAtLeast(1),
                (src.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            src
        }
        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 76, out)
            if (scaled !== src) scaled.recycle()
            out.toByteArray()
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val DEFAULT_PROMPT = "Explain what is in this image. Read any text (Hindi, Marathi, or English) and answer any question shown."

        /**
         * Samples a grid of pixels across the frame to detect FLAG_SECURE (all black) or
         * blank/solid unreadable frames before sending anything to Gemini.
         */
        fun isFrameProtectedOrBlank(bitmap: Bitmap): Boolean {
            if (bitmap.width <= 4 || bitmap.height <= 4) return true
            val stepX = (bitmap.width / 16).coerceAtLeast(1)
            val stepY = (bitmap.height / 16).coerceAtLeast(1)
            var count = 0
            var sumLum = 0.0
            var firstLum = -1.0
            var maxDiff = 0.0
            var y = stepY / 2
            while (y < bitmap.height) {
                var x = stepX / 2
                while (x < bitmap.width) {
                    val p = bitmap.getPixel(x, y)
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val lum = 0.299 * r + 0.587 * g + 0.114 * b
                    if (firstLum < 0) firstLum = lum
                    val diff = abs(lum - firstLum)
                    if (diff > maxDiff) maxDiff = diff
                    sumLum += lum
                    count++
                    x += stepX
                }
                y += stepY
            }
            if (count == 0) return true
            val avgLum = sumLum / count
            // Completely black (FLAG_SECURE) or nearly flat solid color frame.
            return avgLum < 3.0 || maxDiff < 2.5
        }
    }
}
