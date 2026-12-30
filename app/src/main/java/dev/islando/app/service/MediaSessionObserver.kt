package dev.islando.app.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import dev.islando.app.core.IslandImage
import dev.islando.app.core.MediaSnapshot
import dev.islando.app.data.RawMedia
import dev.islando.app.data.SessionCandidate
import dev.islando.app.data.accentOf
import dev.islando.app.data.isPlayingState
import dev.islando.app.data.mapMedia
import dev.islando.app.data.selectSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Follows the media session worth showing. Main thread only; art is decoded elsewhere. */
internal class MediaSessionObserver(
    private val context: Context,
    private val listener: ComponentName,
) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener {
        syncSessions(it.orEmpty())
    }

    private var sessions = emptyList<Session>()
    private var selected: Session? = null
    private var lastId = 0

    /** Reports the current media, and every change to it, until cancelled. */
    suspend fun run(onMedia: (MediaSnapshot?) -> Unit) {
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, listener, handler)
        } catch (_: SecurityException) {
            return // Access was revoked in the meantime.
        }
        try {
            syncSessions(activeSessions())
            for (change in changes) {
                delay(MERGE_MS)
                changes.tryReceive()
                val session = selected
                val metadata = session?.metadata
                val art = session?.artFor(metadata)
                // Decoding suspends. If anything moved on meanwhile, a newer change is waiting.
                if (session !== selected || metadata !== session?.metadata) continue
                onMedia(session?.toRawMedia(art)?.let(::mapMedia))
            }
        } finally {
            manager.removeOnActiveSessionsChangedListener(sessionsListener)
            sessions.forEach(Session::release)
            sessions = emptyList()
            selected = null
        }
    }

    fun controls(sessionId: String): MediaController.TransportControls? =
        find(sessionId)?.controller?.transportControls

    fun openApp(sessionId: String) {
        val controller = find(sessionId)?.controller ?: return
        val activity = controller.sessionActivity
        if (activity != null) {
            activity.sendFromIsland(context)
        } else {
            context.packageManager.getLaunchIntentForPackage(controller.packageName)
                ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    private fun find(sessionId: String) = sessions.find { it.id == sessionId }

    private fun activeSessions(): List<MediaController> = try {
        manager.getActiveSessions(listener)
    } catch (_: SecurityException) {
        emptyList()
    }

    private fun syncSessions(active: List<MediaController>) {
        val previous = sessions
        sessions = active.map { controller ->
            previous.find { it.controller.sessionToken == controller.sessionToken }
                ?: Session("${controller.packageName}#${++lastId}", controller)
        }
        previous.filterNot { it in sessions }.forEach(Session::release)

        val id = selectSession(sessions.map { SessionCandidate(it.id, it.isPlaying) }, selected?.id)
        val next = sessions.find { it.id == id }
        if (next !== selected) {
            selected?.metadata = null
            next?.let { it.metadata = it.controller.metadata }
            selected = next
        }
        changes.trySend(Unit)
    }

    /**
     * Every active session is watched for the moment it starts playing, because the system does not
     * report that as a change of the session list. Everything else is ignored unless selected.
     */
    private inner class Session(val id: String, val controller: MediaController) :
        MediaController.Callback() {

        var metadata: MediaMetadata? = null
        private var playback: PlaybackState? = controller.playbackState
        private var artSource: MediaMetadata? = null
        private var art: Art? = null

        val isPlaying: Boolean get() = playback?.let { isPlayingState(it.state) } == true

        init {
            controller.registerCallback(this, handler)
        }

        fun release() = controller.unregisterCallback(this)

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val wasPlaying = isPlaying
            playback = state
            if (isPlaying != wasPlaying) {
                syncSessions(activeSessions())
            } else if (this === selected) {
                changes.trySend(Unit)
            }
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            if (this !== selected) return
            this.metadata = metadata
            changes.trySend(Unit)
        }

        override fun onSessionDestroyed() = syncSessions(activeSessions())

        suspend fun artFor(metadata: MediaMetadata?): Art? {
            if (metadata !== artSource) {
                art = withContext(Dispatchers.Default) { metadata?.let(::decodeArt) }
                artSource = metadata
            }
            return art
        }

        fun toRawMedia(art: Art?): RawMedia {
            val state = playback
            return RawMedia(
                sessionId = id,
                packageName = controller.packageName,
                title = metadata.text(
                    MediaMetadata.METADATA_KEY_TITLE,
                    MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
                ),
                artist = metadata.text(
                    MediaMetadata.METADATA_KEY_ARTIST,
                    MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                    MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                ),
                durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0,
                playbackState = state?.state ?: PlaybackState.STATE_NONE,
                positionMs = state?.position ?: 0,
                positionUpdatedAtMs = state?.lastPositionUpdateTime ?: 0,
                speed = state?.playbackSpeed ?: 0f,
                actions = state?.actions ?: 0,
                art = art?.image,
                accentArgb = art?.accentArgb,
            )
        }
    }

    private companion object {
        const val MERGE_MS = 100L
    }
}

private const val MAX_ART_PX = 256

private class Art(val image: IslandImage, val accentArgb: Int)

private fun MediaMetadata?.text(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { key -> this?.getText(key)?.toString()?.takeIf(String::isNotBlank) }

private fun decodeArt(metadata: MediaMetadata): Art? {
    val source = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
        ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
        ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        ?: return null
    val factor = MAX_ART_PX.toFloat() / maxOf(source.width, source.height)
    val scaled = if (factor < 1f) {
        source.scale(
            (source.width * factor).toInt().coerceAtLeast(1),
            (source.height * factor).toInt().coerceAtLeast(1),
        )
    } else {
        source
    }
    val pixels = scaled.readPixels()
    return Art(
        // Players resend identical art with every metadata update, so the key follows the content.
        image = IslandImage("art:${pixels.contentHashCode()}", scaled.asImageBitmap()),
        accentArgb = accentOf(pixels, scaled.width, scaled.height),
    )
}

private fun Bitmap.readPixels(): IntArray {
    val readable = if (config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) else this
    val pixels = IntArray(width * height)
    readable.getPixels(pixels, 0, width, 0, 0, width, height)
    return pixels
}
