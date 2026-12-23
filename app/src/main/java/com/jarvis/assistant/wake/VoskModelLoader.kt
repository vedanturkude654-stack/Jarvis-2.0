package com.jarvis.assistant.wake

import android.content.Context
import android.content.res.AssetManager
import org.vosk.Model
import java.io.File
import java.io.FileOutputStream

/** Unpacks the bundled Vosk model once into filesDir with a version marker and loads org.vosk.Model. */
object VoskModelLoader {
    private const val ASSET_MODEL_DIR = "model-en-us"
    private const val TARGET_DIR_NAME = "vosk-model-en-us"
    private const val MARKER_FILE = ".unpacked_v1"

    fun loadModel(context: Context): Model? {
        val targetDir = File(context.applicationContext.filesDir, TARGET_DIR_NAME)
        val marker = File(targetDir, MARKER_FILE)

        return runCatching {
            if (!marker.exists()) {
                if (targetDir.exists()) targetDir.deleteRecursively()
                targetDir.mkdirs()
                copyAssetFolder(context.applicationContext.assets, ASSET_MODEL_DIR, targetDir)
                marker.writeText("ok")
            }
            Model(targetDir.absolutePath)
        }.getOrNull()
    }

    private fun copyAssetFolder(assets: AssetManager, assetPath: String, destDir: File) {
        val entries = assets.list(assetPath) ?: return
        if (entries.isEmpty()) {
            copyAssetFile(assets, assetPath, destDir)
            return
        }
        if (!destDir.exists()) destDir.mkdirs()
        for (entry in entries) {
            val childAsset = "$assetPath/$entry"
            val childEntries = assets.list(childAsset)
            val childDest = File(destDir, entry)
            if (childEntries.isNullOrEmpty()) {
                copyAssetFile(assets, childAsset, childDest)
            } else {
                copyAssetFolder(assets, childAsset, childDest)
            }
        }
    }

    private fun copyAssetFile(assets: AssetManager, assetPath: String, destFile: File) {
        destFile.parentFile?.mkdirs()
        assets.open(assetPath).use { input ->
            FileOutputStream(destFile).use { output ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
    }
}
