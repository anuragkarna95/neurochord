package com.neurochord.deeplink

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

sealed interface NeuroDeepLink {
    data class Track(val videoId: String) : NeuroDeepLink
    data class Playlist(val playlistId: String) : NeuroDeepLink
}

/**
 * Phase 5.5 Deep-Link Priority, `neurochord://` custom scheme, `ACTION_SEND` hijack,
 * Smart Share Sheet helper, and 1-tap "Default Link Handler" Settings Intent.
 */
object DeepLinkRouter {

    private val VIDEO_ID_REGEX = Regex("(?:v=|youtu\\.be/|shorts/|neurochord://track/)([A-Za-z0-9_-]{6,16})")
    private val PLAYLIST_ID_REGEX = Regex("(?:list=|neurochord://playlist/)([A-Za-z0-9_-]{6,64})")

    fun parseIntent(intent: Intent?): NeuroDeepLink? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> parseUrl(intent.dataString)
            Intent.ACTION_SEND -> parseUrl(intent.getStringExtra(Intent.EXTRA_TEXT))
            else -> null
        }
    }

    fun parseUrl(raw: String?): NeuroDeepLink? {
        if (raw.isNullOrBlank()) return null
        val text = raw.trim()

        // Custom zero-prompt scheme: neurochord://track/{id} or neurochord://playlist/{id}
        if (text.startsWith("neurochord://", ignoreCase = true)) {
            val uri = runCatching { Uri.parse(text) }.getOrNull()
            val host = uri?.host?.lowercase()
            val seg = uri?.lastPathSegment
            if (host == "track" && !seg.isNullOrBlank()) return NeuroDeepLink.Track(seg)
            if (host == "playlist" && !seg.isNullOrBlank()) return NeuroDeepLink.Playlist(seg)
        }

        // Standard YouTube / YouTube Music URLs (including text shared via ACTION_SEND)
        VIDEO_ID_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { vid ->
            return NeuroDeepLink.Track(vid)
        }
        PLAYLIST_ID_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { listId ->
            return NeuroDeepLink.Playlist(listId)
        }
        return null
    }

    /**
     * Smart Share Sheet URL builder:
     * Defaults to `https://music.youtube.com/watch?v={id}` (universal for friends, routes back
     * into NeuroChord on your device once set as default handler), with toggle for `neurochord://track/{id}`.
     */
    fun buildShareUrl(videoId: String, directNeuroChordScheme: Boolean = false): String =
        if (directNeuroChordScheme) {
            "neurochord://track/$videoId"
        } else {
            "https://music.youtube.com/watch?v=$videoId"
        }

    fun createSmartShareIntent(
        title: String,
        artist: String,
        videoId: String,
        directNeuroChordScheme: Boolean = false,
    ): Intent {
        val url = buildShareUrl(videoId, directNeuroChordScheme)
        val shareText = "$title — $artist\n$url"
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "$title — $artist")
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
    }

    /**
     * 1-Tap "Open Music Links in NeuroChord" Settings Intent opening Android's
     * "Open by default" domain-approval screen for NeuroChord.
     */
    fun createOpenByDefaultSettingsIntent(context: Context): Intent {
        val action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS
        } else {
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }
        return Intent(action, Uri.parse("package:${context.packageName}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
