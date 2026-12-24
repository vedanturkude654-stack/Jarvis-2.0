package com.jarvis.assistant.wake

import android.content.Context
import android.content.res.AssetManager
import com.jarvis.assistant.service.ServiceLogBuffer
import org.vosk.Model
import java.io.File
import java.io.FileOutputStream

/**
 * Unpacks the bundled Vosk model once into filesDir with a version marker,
 * reassembles split asset chunks (e.g. Gr.fst.part0 + Gr.fst.part1 -> Gr.fst),
 * verifies required files before loading, and logs exact diagnostics.
 */
object VoskModelLoader {
    private const val ASSET_MODEL_DIR = "model-en-us"
    private const val TARGET_DIR_NAME = "vosk-model-en-us"
    private const val MARKER_FILE = ".unpacked_v2"
    private val PART_REGEX = Regex("^(.+)\\.part(\\d+)$")

    private val REQUIRED_FILES = listOf(
        "am/final.mdl",
        "conf/mfcc.conf",
        "conf/model.conf",
        "graph/HCLr.fst",
        "graph/Gr.fst",
        "graph/disambig_tid.int",
        "graph/phones/word_boundary.int",
        "ivector/final.dubm",
        "ivector/final.ie",
        "ivector/final.mat"
    )

    fun loadModel(context: Context): Model? {
        val appContext = context.applicationContext
        val targetDir = File(appContext.filesDir, TARGET_DIR_NAME)
        val marker = File(targetDir, MARKER_FILE)

        return try {
            val needsUnpack = !marker.exists() || hasMissingRequiredFile(targetDir)
            if (needsUnpack) {
                ServiceLogBuffer.log("vosk", "unpacking offline model assets...")
                if (targetDir.exists()) targetDir.deleteRecursively()
                targetDir.mkdirs()
                copyAssetFolder(appContext.assets, ASSET_MODEL_DIR, targetDir)
                val missing = findMissingRequiredFile(targetDir)
                if (missing != null) {
                    ServiceLogBuffer.log("error", "vosk missing required file: $missing")
                    return null
                }
                marker.writeText("ok")
                ServiceLogBuffer.log("vosk", "model assets unpacked and verified")
            }
            Model(targetDir.absolutePath)
        } catch (t: Throwable) {
            ServiceLogBuffer.log("error", "vosk load failed: ${t.javaClass.simpleName}: ${t.message.orEmpty()}")
            null
        }
    }

    private fun hasMissingRequiredFile(dir: File): Boolean = findMissingRequiredFile(dir) != null

    private fun findMissingRequiredFile(dir: File): String? {
        for (rel in REQUIRED_FILES) {
            val file = File(dir, rel)
            if (!file.exists() || file.length() <= 0L) return rel
        }
        return null
    }

    private fun copyAssetFolder(assets: AssetManager, assetPath: String, destDir: File) {
        val entries = assets.list(assetPath) ?: return
        if (entries.isEmpty()) {
            copyAssetFile(assets, assetPath, destDir)
            return
        }
        if (!destDir.exists()) destDir.mkdirs()

        // Group split files (e.g. Gr.fst.part0, Gr.fst.part1) so they reassemble into Gr.fst.
        val groupedParts = mutableMapOf<String, MutableList<Pair<Int, String>>>()
        val regularEntries = mutableListOf<String>()
        for (entry in entries) {
            val match = PART_REGEX.matchEntire(entry)
            if (match != null) {
                val baseName = match.groupValues[1]
                val partIndex = match.groupValues[2].toIntOrNull() ?: 0
                groupedParts.getOrPut(baseName) { mutableListOf() }
                    .add(partIndex to "$assetPath/$entry")
            } else {
                regularEntries.add(entry)
            }
        }

        for (entry in regularEntries) {
            val childAsset = "$assetPath/$entry"
            val childEntries = assets.list(childAsset)
            val childDest = File(destDir, entry)
            if (childEntries.isNullOrEmpty()) {
                copyAssetFile(assets, childAsset, childDest)
            } else {
                copyAssetFolder(assets, childAsset, childDest)
            }
        }

        for ((baseName, parts) in groupedParts) {
            val sortedParts = parts.sortedBy { it.first }
            val outFile = File(destDir, baseName)
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { output ->
                val buffer = ByteArray(32 * 1024)
                for ((_, partAsset) in sortedParts) {
                    assets.open(partAsset).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
        }
    }

    private fun copyAssetFile(assets: AssetManager, assetPath: String, destFile: File) {
        destFile.parentFile?.mkdirs()
        assets.open(assetPath).use { input ->
            FileOutputStream(destFile).use { output ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
    }
}
