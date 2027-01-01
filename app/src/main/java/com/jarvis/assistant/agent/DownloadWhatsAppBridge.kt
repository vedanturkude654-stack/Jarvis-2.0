package com.jarvis.assistant.agent

import android.app.DownloadManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.File

data class DownloadedFileInfo(
    val id: Long,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedAtMs: Long,
    val contentUri: Uri
)

/**
 * Monitors DownloadManager / MediaStore.Downloads for newly completed task files, resolves a safe
 * shareable URI (MediaStore or FileProvider), and hands off via `Intent.ACTION_SEND` to WhatsApp
 * (standard or Business) with explicit read URI permission grants.
 */
object DownloadWhatsAppBridge {

    private const val WHATSAPP_PKG = "com.whatsapp"
    private const val WHATSAPP_BUSINESS_PKG = "com.whatsapp.w4b"

    /** Lists recent downloads from MediaStore.Downloads (API 29+) with legacy Downloads dir fallback. */
    fun queryRecentDownloads(
        context: Context,
        sinceMs: Long = 0L,
        nameContains: String = "",
        limit: Int = 10
    ): List<DownloadedFileInfo> {
        val filter = nameContains.trim().lowercase()
        val capped = limit.coerceIn(1, 30)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val found = mutableListOf<DownloadedFileInfo>()
            val projection = arrayOf(
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.MIME_TYPE,
                MediaStore.Downloads.SIZE,
                MediaStore.Downloads.DATE_MODIFIED
            )
            val sortOrder = "${MediaStore.Downloads.DATE_MODIFIED} DESC"
            runCatching {
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    sortOrder
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
                    val modIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DATE_MODIFIED)
                    while (cursor.moveToNext() && found.size < capped) {
                        val modMs = cursor.getLong(modIdx) * 1_000L
                        if (sinceMs > 0L && modMs < sinceMs) continue
                        val displayName = cursor.getString(nameIdx).orEmpty()
                        if (filter.isNotEmpty() && !displayName.lowercase().contains(filter)) continue
                        val id = cursor.getLong(idIdx)
                        val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                        found.add(
                            DownloadedFileInfo(
                                id = id,
                                displayName = displayName,
                                mimeType = cursor.getString(mimeIdx)?.takeIf { it.isNotBlank() } ?: "*/*",
                                sizeBytes = cursor.getLong(sizeIdx),
                                modifiedAtMs = modMs,
                                contentUri = uri
                            )
                        )
                    }
                }
            }
            if (found.isNotEmpty()) return found
        }

        // Fallback: DownloadManager query for recent completed downloads.
        val dmResults = mutableListOf<DownloadedFileInfo>()
        runCatching {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val query = DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_SUCCESSFUL)
            dm.query(query)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
                val titleIdx = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
                val mimeIdx = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE)
                val sizeIdx = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val modIdx = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
                while (cursor.moveToNext() && dmResults.size < capped) {
                    val modMs = cursor.getLong(modIdx)
                    if (sinceMs > 0L && modMs < sinceMs) continue
                    val title = cursor.getString(titleIdx).orEmpty()
                    if (filter.isNotEmpty() && !title.lowercase().contains(filter)) continue
                    val id = cursor.getLong(idIdx)
                    val uri = dm.getUriForDownloadedFile(id) ?: continue
                    dmResults.add(
                        DownloadedFileInfo(
                            id = id,
                            displayName = title,
                            mimeType = cursor.getString(mimeIdx)?.takeIf { it.isNotBlank() } ?: "*/*",
                            sizeBytes = cursor.getLong(sizeIdx),
                            modifiedAtMs = modMs,
                            contentUri = uri
                        )
                    )
                }
            }
        }
        if (dmResults.isNotEmpty()) return dmResults.sortedByDescending { it.modifiedAtMs }

        // Final fallback: app-private exports directory via FileProvider.
        val exportDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "jarvis_exports")
        return exportDir.listFiles()
            ?.filter { it.isFile && (sinceMs <= 0L || it.lastModified() >= sinceMs) }
            ?.filter { filter.isEmpty() || it.name.lowercase().contains(filter) }
            ?.sortedByDescending { it.lastModified() }
            ?.take(capped)
            ?.mapIndexedNotNull { idx, file ->
                resolveFileProviderUri(context, file)?.let { uri ->
                    DownloadedFileInfo(
                        id = idx.toLong() + 1L,
                        displayName = file.name,
                        mimeType = guessMimeType(file.name),
                        sizeBytes = file.length(),
                        modifiedAtMs = file.lastModified(),
                        contentUri = uri
                    )
                }
            }
            .orEmpty()
    }

    fun resolveFileProviderUri(context: Context, file: File): Uri? = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()

    fun queryDownloadsJson(
        context: Context,
        sinceMs: Long = 0L,
        nameContains: String = "",
        limit: Int = 10
    ): JsonObject {
        val items = queryRecentDownloads(context, sinceMs, nameContains, limit)
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("count", items.size)
            add("files", JsonArray().apply {
                items.forEach { f ->
                    add(JsonObject().apply {
                        addProperty("id", f.id)
                        addProperty("name", f.displayName)
                        addProperty("mime_type", f.mimeType)
                        addProperty("size_bytes", f.sizeBytes)
                        addProperty("modified_at_ms", f.modifiedAtMs)
                        addProperty("uri", f.contentUri.toString())
                        addProperty("sensitive_document", AgentRiskPolicy.isSensitiveDocument(f.displayName))
                    })
                }
            })
        }
    }

    /**
     * Launches `Intent.ACTION_SEND` targeting WhatsApp with [fileUri] (and optional caption).
     * Verifies WhatsApp is installed and grant flags are attached before reporting success.
     */
    fun shareFileToWhatsApp(
        context: Context,
        fileUri: Uri,
        mimeType: String = "*/*",
        caption: String = "",
        preferBusiness: Boolean = false
    ): JsonObject {
        val pm = context.packageManager
        val targetPkg = when {
            preferBusiness && isPackageInstalled(pm, WHATSAPP_BUSINESS_PKG) -> WHATSAPP_BUSINESS_PKG
            isPackageInstalled(pm, WHATSAPP_PKG) -> WHATSAPP_PKG
            isPackageInstalled(pm, WHATSAPP_BUSINESS_PKG) -> WHATSAPP_BUSINESS_PKG
            else -> null
        } ?: return JsonObject().apply {
            addProperty("ok", false)
            addProperty("error", "whatsapp_not_installed")
            addProperty("message", "WhatsApp is not installed on this device.")
        }

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, fileUri)
            if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption.trim())
            setPackage(targetPkg)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val resolved = sendIntent.resolveActivity(pm) != null
        if (!resolved) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "whatsapp_share_unavailable")
                addProperty("message", "Could not resolve a WhatsApp share target for this file.")
            }
        }

        return runCatching {
            context.startActivity(sendIntent)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("status", "whatsapp_handoff_launched")
                addProperty("target_package", targetPkg)
                addProperty("uri", fileUri.toString())
                addProperty("verified_handoff", true)
                addProperty("message", "Opened WhatsApp with the file attached. Choose the chat and confirm send.")
            }
        }.getOrElse { err ->
            JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "whatsapp_launch_failed")
                addProperty("message", err.message ?: "Could not open WhatsApp.")
            }
        }
    }

    /** Resolves the newest matching file and shares it to WhatsApp (or returns a clean failure). */
    fun shareLatestDownloadToWhatsApp(
        context: Context,
        nameContains: String = "",
        sinceMs: Long = 0L,
        caption: String = "",
        userConfirmed: Boolean = false
    ): JsonObject {
        val file = queryRecentDownloads(context, sinceMs = sinceMs, nameContains = nameContains, limit = 1)
            .firstOrNull()
            ?: return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "download_not_found")
                addProperty("message", "No matching completed download was found.")
            }

        val sensitive = AgentRiskPolicy.isSensitiveDocument(file.displayName)
        if (sensitive && !userConfirmed) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "confirmation_required")
                addProperty("sensitive_document", true)
                addProperty("filename", file.displayName)
                addProperty("message", AgentRiskPolicy.confirmationPromptFor("send_downloaded_file_whatsapp", file.displayName, sensitiveDoc = true))
            }
        }

        return shareFileToWhatsApp(
            context = context,
            fileUri = file.contentUri,
            mimeType = file.mimeType,
            caption = caption
        ).apply {
            addProperty("filename", file.displayName)
            addProperty("size_bytes", file.sizeBytes)
        }
    }

    private fun isPackageInstalled(pm: android.content.pm.PackageManager, pkg: String): Boolean =
        runCatching { pm.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    private fun guessMimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "txt" -> "text/plain"
        "csv" -> "text/csv"
        "json" -> "application/json"
        "doc", "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        else -> "*/*"
    }
}
