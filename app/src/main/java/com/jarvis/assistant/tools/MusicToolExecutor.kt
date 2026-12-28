package com.jarvis.assistant.tools

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.data.AppPreferencesStore

data class InstalledMusicApp(
    val packageName: String,
    val label: String,
    val supportsPlayFromSearch: Boolean
)

/**
 * Smart music playback & app preference executor:
 * - Uses saved music app preference; if unset, lists installed apps so Jarvis asks once and remembers.
 * - Targets MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH at the chosen app.
 * - Falls back to official deep links/search pages for YouTube or unsupported apps WITHOUT claiming playback started.
 */
class MusicToolExecutor(
    context: Context,
    private val appPrefs: AppPreferencesStore
) {
    private val appContext = context.applicationContext

    fun listInstalledMusicApps(): List<InstalledMusicApp> {
        val pm = appContext.packageManager
        val result = linkedMapOf<String, InstalledMusicApp>()

        // 1. Check all apps explicitly supporting MEDIA_PLAY_FROM_SEARCH
        val searchIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
        val searchHandlers = pm.queryIntentActivities(searchIntent, PackageManager.MATCH_DEFAULT_ONLY)
        val playFromSearchPkgs = searchHandlers.map { it.activityInfo.packageName }.toSet()

        for (ri in searchHandlers) {
            val pkg = ri.activityInfo.packageName
            val label = ri.loadLabel(pm).toString().trim().ifEmpty { pkg }
            result[pkg] = InstalledMusicApp(pkg, label, supportsPlayFromSearch = true)
        }

        // 2. Check well-known music/video apps installed on the device
        for ((pkg, fallbackLabel) in KNOWN_MUSIC_APPS) {
            if (result.containsKey(pkg)) continue
            val installed = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
            val label = pm.getApplicationLabel(installed).toString().trim().ifEmpty { fallbackLabel }
            result[pkg] = InstalledMusicApp(
                packageName = pkg,
                label = label,
                supportsPlayFromSearch = pkg in playFromSearchPkgs && pkg != PKG_YOUTUBE
            )
        }
        return result.values.sortedBy { it.label.lowercase() }
    }

    fun listMusicAppsJson(): JsonObject {
        val apps = listInstalledMusicApps()
        val arr = JsonArray().apply {
            apps.forEach { app ->
                add(JsonObject().apply {
                    addProperty("package", app.packageName)
                    addProperty("name", app.label)
                    addProperty("auto_play_supported", app.supportsPlayFromSearch)
                })
            }
        }
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("saved_music_app", appPrefs.musicAppLabel.value ?: "")
            add("apps", arr)
        }
    }

    fun setPreferredMusicApp(nameOrPkg: String): JsonObject {
        val q = nameOrPkg.trim().lowercase()
        if (q.isBlank()) return err("missing_app_name")
        val apps = listInstalledMusicApps()
        val match = apps.firstOrNull {
            it.packageName.equals(q, true) || it.label.equals(q, true)
        } ?: apps.firstOrNull {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        } ?: KNOWN_MUSIC_APPS.entries.firstOrNull { (pkg, lbl) ->
            pkg.lowercase().contains(q) || lbl.lowercase().contains(q)
        }?.let { (pkg, lbl) ->
            val installed = runCatching { appContext.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
            if (installed != null) InstalledMusicApp(pkg, lbl, pkg != PKG_YOUTUBE) else null
        } ?: return JsonObject().apply {
            addProperty("ok", false)
            addProperty("error", "music_app_not_installed")
            addProperty("available_apps", apps.joinToString(", ") { it.label })
        }

        appPrefs.setMusicApp(match.packageName, match.label)
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("status", "preferred_music_app_saved")
            addProperty("app_name", match.label)
            addProperty("package", match.packageName)
        }
    }

    fun playSong(query: String, requestedApp: String? = null): JsonObject {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return err("missing_song_query")

        val installed = listInstalledMusicApps()
        // If user named an app explicitly in this command, match it (without overwriting unless they ask).
        val chosen: InstalledMusicApp? = if (!requestedApp.isNullOrBlank()) {
            val rq = requestedApp.trim().lowercase()
            installed.firstOrNull { it.label.equals(rq, true) || it.packageName.equals(rq, true) }
                ?: installed.firstOrNull { it.label.lowercase().contains(rq) || it.packageName.lowercase().contains(rq) }
        } else {
            val savedPkg = appPrefs.musicAppPackage.value
            if (!savedPkg.isNullOrBlank()) {
                installed.firstOrNull { it.packageName == savedPkg }
                    ?: InstalledMusicApp(savedPkg, appPrefs.musicAppLabel.value ?: savedPkg, savedPkg != PKG_YOUTUBE)
            } else {
                null
            }
        }

        if (chosen == null) {
            val arr = JsonArray().apply { installed.forEach { add(it.label) } }
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "music_app_not_set")
                add("installed_music_apps", arr)
                addProperty(
                    "message",
                    if (installed.isEmpty()) {
                        "No music app was found on this phone."
                    } else {
                        "Ask the user once which music app they want to use (${installed.joinToString(", ") { it.label }}), then call set_music_app and play again."
                    }
                )
            }
        }

        // YouTube does not reliably auto-start via MEDIA_PLAY_FROM_SEARCH; use official search deep link honestly.
        if (chosen.packageName == PKG_YOUTUBE) {
            val ytUrl = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(cleanQuery)}")
            val ytIntent = Intent(Intent.ACTION_VIEW, ytUrl).apply {
                setPackage(PKG_YOUTUBE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opened = runCatching { appContext.startActivity(ytIntent); true }.getOrDefault(false)
            return if (opened) {
                JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("auto_started", false)
                    addProperty("app", chosen.label)
                    addProperty("status", "results_opened_in_${chosen.label}")
                    addProperty(
                        "message",
                        "Opened search results for \"$cleanQuery\" in YouTube. Tell the user to tap a song to play. Do NOT claim it is playing."
                    )
                }
            } else {
                err("could_not_open_youtube")
            }
        }

        // Primary: targeted MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH
        if (chosen.supportsPlayFromSearch) {
            val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                setPackage(chosen.packageName)
                putExtra(SearchManager.QUERY, cleanQuery)
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val started = runCatching { appContext.startActivity(playIntent); true }.getOrDefault(false)
            if (started) {
                val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
                val playingNow = audio?.isMusicActive == true
                return JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("auto_started", playingNow)
                    addProperty("verified", playingNow)
                    addProperty("app", chosen.label)
                    addProperty("status", if (playingNow) "playing_in_${chosen.label}" else "play_requested_in_${chosen.label}")
                    addProperty(
                        "message",
                        if (playingNow) {
                            "Playback appears active in ${chosen.label} for \"$cleanQuery\"."
                        } else {
                            "Sent play request for \"$cleanQuery\" to ${chosen.label}. Confirm on screen — do NOT claim it is playing yet."
                        }
                    )
                }
            }
        }

        // One safe alternative: official deep link / app search results (honestly tell user to tap!).
        val fallbackOpened = openOfficialSearchDeepLink(chosen.packageName, cleanQuery)
        return if (fallbackOpened) {
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("auto_started", false)
                addProperty("app", chosen.label)
                addProperty("status", "results_opened_in_${chosen.label}")
                addProperty(
                    "message",
                    "Couldn't start \"$cleanQuery\" automatically, so I opened search results in ${chosen.label}. Tell the user to tap the song to play. Do NOT claim it is playing."
                )
            }
        } else {
            JsonObject().apply {
                addProperty("ok", false)
                addProperty("auto_started", false)
                addProperty("error", "playback_not_supported")
                addProperty("message", "Could not start or open search in ${chosen.label}.")
            }
        }
    }

    private fun openOfficialSearchDeepLink(pkg: String, query: String): Boolean {
        val enc = Uri.encode(query)
        val uri = when (pkg) {
            PKG_SPOTIFY -> Uri.parse("spotify:search:$enc")
            PKG_YT_MUSIC -> Uri.parse("https://music.youtube.com/search?q=$enc")
            PKG_JIOSAAVN -> Uri.parse("https://www.jiosaavn.com/search/$enc")
            PKG_GAANA -> Uri.parse("https://gaana.com/search/$enc")
            PKG_YOUTUBE -> Uri.parse("https://www.youtube.com/results?search_query=$enc")
            else -> null
        }
        if (uri != null) {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { appContext.startActivity(intent); true }.getOrDefault(false)) return true
        }
        // Final fallback: generic ACTION_SEARCH targeted at that app
        val search = Intent(Intent.ACTION_SEARCH).apply {
            setPackage(pkg)
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { appContext.startActivity(search); true }.getOrDefault(false)
    }

    private fun err(code: String): JsonObject = JsonObject().apply {
        addProperty("ok", false)
        addProperty("error", code)
    }

    companion object {
        const val PKG_SPOTIFY = "com.spotify.music"
        const val PKG_YT_MUSIC = "com.google.android.apps.youtube.music"
        const val PKG_YOUTUBE = "com.google.android.youtube"
        const val PKG_JIOSAAVN = "com.jio.media.jiobeats"
        const val PKG_GAANA = "com.gaana"
        const val PKG_WYNK = "com.bsbportal.music"
        const val PKG_APPLE_MUSIC = "com.apple.android.music"
        const val PKG_AMAZON_MUSIC = "com.amazon.mp3"

        private val KNOWN_MUSIC_APPS = linkedMapOf(
            PKG_SPOTIFY to "Spotify",
            PKG_YT_MUSIC to "YouTube Music",
            PKG_YOUTUBE to "YouTube",
            PKG_JIOSAAVN to "JioSaavn",
            PKG_GAANA to "Gaana",
            PKG_WYNK to "Wynk Music",
            PKG_APPLE_MUSIC to "Apple Music",
            PKG_AMAZON_MUSIC to "Amazon Music"
        )
    }
}
