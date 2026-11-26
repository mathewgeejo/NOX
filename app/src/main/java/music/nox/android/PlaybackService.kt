package music.nox.android

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import org.json.JSONArray
import org.json.JSONObject

class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var history: ListeningHistory
    private val handler = Handler(Looper.getMainLooper())
    private val saved by lazy { getSharedPreferences("transport", MODE_PRIVATE) }
    private var measuredAt = 0L
    private var measuredItem: MediaItem? = null
    private val privacyChanged = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "private") recordInterval()
    }
    private val checkpoint = object : Runnable {
        override fun run() {
            recordInterval()
            savePosition()
            if (player.isPlaying) handler.postDelayed(this, 5000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        history = ListeningHistory(this)
        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setHandleAudioBecomingNoisy(true)
        }
        val queue = JSONArray(saved.getString("queue", "[]"))
        val items = (0 until queue.length()).map { i ->
            val entry = queue.getJSONObject(i)
            deviceItem(entry.getString("uri"), entry.getString("title"))
        }
        if (items.isNotEmpty()) {
            player.setMediaItems(items, saved.getInt("index", 0).coerceIn(items.indices),
                saved.getLong("position", 0L))
            player.repeatMode = saved.getInt("repeat", Player.REPEAT_MODE_OFF)
            player.shuffleModeEnabled = saved.getBoolean("shuffle", false)
        }
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                recordInterval()
                handler.removeCallbacks(checkpoint)
                if (player.isPlaying) handler.postDelayed(checkpoint, 5000)
                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                    val snapshot = JSONArray()
                    for (index in 0 until player.mediaItemCount) {
                        val item = player.getMediaItemAt(index)
                        snapshot.put(JSONObject().put("uri", item.mediaId)
                            .put("title", item.mediaMetadata.title.toString()))
                    }
                    saved.edit().putString("queue", snapshot.toString()).apply()
                }
                savePosition()
            }
        })
        session = MediaSession.Builder(this, player).setCallback(object : MediaSession.Callback {
            override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo,
                mediaItems: List<MediaItem>): com.google.common.util.concurrent.ListenableFuture<List<MediaItem>> {
                val resolved = mediaItems.filter { android.net.Uri.parse(it.mediaId).scheme == "content" }
                    .map { deviceItem(it.mediaId, it.mediaMetadata.title?.toString() ?: "Audio") }
                return com.google.common.util.concurrent.Futures.immediateFuture(resolved)
            }
        }).build()
        saved.registerOnSharedPreferenceChangeListener(privacyChanged)
    }

    private fun recordInterval() {
        val now = SystemClock.elapsedRealtime()
        measuredItem?.let { previous ->
            val duration = now - measuredAt
            if (duration > 0)
                history.add(previous.mediaId, previous.mediaMetadata.title.toString(), duration)
        }
        measuredAt = now
        measuredItem = player.currentMediaItem.takeIf { player.isPlaying && !saved.getBoolean("private", false) }
    }

    private fun savePosition() {
        saved.edit().putInt("index", player.currentMediaItemIndex)
            .putLong("position", player.currentPosition.coerceAtLeast(0))
            .putInt("repeat", player.repeatMode).putBoolean("shuffle", player.shuffleModeEnabled).apply()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        handler.removeCallbacks(checkpoint)
        saved.unregisterOnSharedPreferenceChangeListener(privacyChanged)
        recordInterval()
        savePosition()
        session.release()
        player.release()
        history.close()
        super.onDestroy()
    }
}

internal fun deviceItem(uri: String, title: String): MediaItem = MediaItem.Builder()
    .setMediaId(uri).setUri(uri)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build()).build()
