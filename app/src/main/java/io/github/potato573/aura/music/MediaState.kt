package io.github.potato573.aura.music

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import io.github.potato573.aura.badge.BadgeService
import java.util.concurrent.Executors

/**
 * What is playing right now, read from the active media sessions. Needs the same notification
 * access as the badges; without it [hasSession] is simply false. Nothing is stored.
 */
object MediaState {

    data class Track(
        val pkg: String,
        val title: String,
        val artist: String,
        val art: Bitmap?,
        val playing: Boolean,
        val position: Long,
        val duration: Long,
    ) {
        /** 0..1, or 0 when the length is unknown. */
        val progress: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val listeners = LinkedHashSet<() -> Unit>()
    private var manager: MediaSessionManager? = null
    private var component: ComponentName? = null
    private var appContext: Context? = null
    private var controller: MediaController? = null
    private var artKey: String? = null
    private var artUriTried: String? = null
    private var artBitmap: Bitmap? = null

    var track: Track? = null
        private set

    val hasSession: Boolean get() = track != null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { pick(it.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = rebuild()
        override fun onMetadataChanged(metadata: MediaMetadata?) = rebuild()
        override fun onSessionDestroyed() { main.post { appContext?.let { attach(it) } } }
    }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    /** Starts watching. Safe to call again; does nothing without notification access. */
    fun attach(context: Context) {
        val app = context.applicationContext
        appContext = app
        val cn = ComponentName(app, BadgeService::class.java)
        component = cn
        val mgr = manager ?: app.getSystemService(MediaSessionManager::class.java).also { manager = it } ?: return
        try {
            mgr.removeOnActiveSessionsChangedListener(sessionsListener)
            mgr.addOnActiveSessionsChangedListener(sessionsListener, cn)
            pick(mgr.getActiveSessions(cn))
        } catch (e: SecurityException) {
            clear()
        }
    }

    fun detach() {
        try { manager?.removeOnActiveSessionsChangedListener(sessionsListener) } catch (e: Exception) { }
        controller?.unregisterCallback(callback)
        controller = null
    }

    private fun clear() {
        controller?.unregisterCallback(callback)
        controller = null
        if (track != null) { track = null; notifyListeners() }
    }

    /** The playing session wins; otherwise the first one that still has a title. */
    private fun pick(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull { it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) != null }
        if (best?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = best
            best?.registerCallback(callback, main)
        }
        rebuild()
    }

    /** Re-reads the playback position (for the progress bar) without any new event. */
    fun refreshPosition() = rebuild()

    private fun rebuild() {
        val c = controller
        val md = c?.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
        if (c == null || title.isNullOrBlank()) {
            if (track != null) { track = null; notifyListeners() }
            return
        }
        val st = c.playbackState
        val playing = st?.state == PlaybackState.STATE_PLAYING
        var pos = st?.position ?: 0L
        if (playing && st != null) {
            val elapsed = android.os.SystemClock.elapsedRealtime() - st.lastPositionUpdateTime
            pos += (elapsed * st.playbackSpeed).toLong()
        }
        val dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val key = c.packageName + "|" + title + "|" + artist
        if (key != artKey) {
            artKey = key
            artUriTried = null
            artBitmap = null
        }
        // Players such as Spotify publish the title first and the cover a moment later under the
        // same title, so keep looking until a cover shows up instead of deciding once per track.
        if (artBitmap == null) {
            artBitmap = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            if (artBitmap == null) loadArtFromUri(md, key)
        }
        track = Track(c.packageName, title, artist, artBitmap, playing, pos.coerceAtLeast(0), if (dur > 0) dur else 0)
        notifyListeners()
    }

    private fun loadArtFromUri(md: MediaMetadata, key: String) {
        val uri = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI) ?: md.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI) ?: return
        if (uri == artUriTried) return
        artUriTried = uri
        val ctx = appContext ?: return
        io.execute {
            val bmp = try {
                ctx.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { s ->
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeStream(s, null, opts)
                }
            } catch (e: Exception) { null }
            if (bmp != null) main.post { if (artKey == key) { artBitmap = bmp; rebuild() } }
        }
    }

    private fun notifyListeners() = listeners.toList().forEach { it() }

    // ---- Controls ---------------------------------------------------------------------

    fun playPause() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }
    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }

    /** Opens the player app on its own screen (falls back to its launch intent). */
    fun open(context: Context) {
        val c = controller ?: return
        try {
            c.sessionActivity?.send()
            return
        } catch (e: Exception) { }
        context.packageManager.getLaunchIntentForPackage(c.packageName)?.let {
            try { context.startActivity(it) } catch (e: Exception) { }
        }
    }
}
