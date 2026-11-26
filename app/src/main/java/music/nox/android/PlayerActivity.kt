package music.nox.android

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.widget.*
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor

class PlayerActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var title: TextView
    private lateinit var elapsed: TextView
    private lateinit var progress: SeekBar
    private lateinit var play: Button
    private lateinit var queue: ListView
    private var controller: MediaController? = null
    private var connection: ListenableFuture<MediaController>? = null
    private val handler = Handler(Looper.getMainLooper())
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }
    private val tick = object : Runnable {
        override fun run() {
            position()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = (16 * resources.displayMetrics.density).toInt()
            setBackgroundColor(if (getSharedPreferences("appearance", MODE_PRIVATE).getBoolean("graphite", false)) 0xff151515.toInt() else Color.BLACK)
            setOnApplyWindowInsetsListener { v, i ->
                v.setPadding(inset, i.systemWindowInsetTop + inset, inset, i.systemWindowInsetBottom)
                i
            }
        }
        setContentView(root)
        title = TextView(this).apply { textSize = 26f; setTextColor(Color.WHITE) }
        root.addView(title)
        elapsed = TextView(this)
        root.addView(elapsed)
        progress = SeekBar(this).apply {
            max = 1000
            contentDescription = "Playback position"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) = Unit
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) {
                    controller?.let { if (it.duration > 0) it.seekTo(it.duration * bar.progress / 1000) }
                }
            })
        }
        root.addView(progress)
        val transport = LinearLayout(this)
        root.addView(transport)
        button(transport, "Previous") { controller?.seekToPrevious() }
        play = button(transport, "Play") { controller?.let {
            if (it.playWhenReady) it.pause()
            else {
                if (it.playbackState == Player.STATE_ENDED) it.seekToDefaultPosition(0)
                it.prepare()
                it.play()
            }
        } }
        button(transport, "Next") { controller?.seekToNext() }
        val actions = LinearLayout(this)
        root.addView(actions)
        button(actions, "Add audio") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).addCategory(Intent.CATEGORY_OPENABLE), 10)
        }
        button(actions, "Options") { options() }
        queue = ListView(this)
        queue.setOnItemClickListener { _, _, index, _ -> controller?.let {
            it.seekToDefaultPosition(index)
            it.prepare()
            it.play()
        } }
        queue.setOnItemLongClickListener { _, _, i, _ ->
            AlertDialog.Builder(this).setItems(arrayOf("Move up", "Move down", "Remove")) { _, action ->
                controller?.let {
                    when (action) {
                        0 -> if (i > 0) it.moveMediaItem(i, i - 1)
                        1 -> if (i + 1 < it.mediaItemCount) it.moveMediaItem(i, i + 1)
                        2 -> it.removeMediaItem(i)
                    }
                }
            }.show()
            true
        }
        root.addView(queue)
        refresh()
    }

    private fun button(row: LinearLayout, label: String, click: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { click() }
            row.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
        }

    private fun options() {
        val player = controller ?: return
        val prefs = getSharedPreferences("transport", MODE_PRIVATE)
        val modes = arrayOf("Off", "One", "All")
        val entries = arrayOf("Shuffle · " + if (player.shuffleModeEnabled) "On" else "Off",
            "Repeat · " + modes[player.repeatMode], "Listening stats",
            "Private listening · " + (if (prefs.getBoolean("private", false)) "On" else "Off"), "Device mixes",
            "Export listening history", "Delete listening history")
        AlertDialog.Builder(this).setItems(entries) { _, index ->
            when (index) {
                0 -> player.shuffleModeEnabled = !player.shuffleModeEnabled
                1 -> player.repeatMode = (player.repeatMode + 1) % 3
                2 -> AlertDialog.Builder(this).setTitle("Listening stats")
                    .setItems(arrayOf("Last 7 days", "Last 30 days", "Last 365 days", "All time")) { _, period ->
                        val stats = ListeningHistory(this).use { it.summary(listOf(7, 30, 365, null)[period]) }
                        AlertDialog.Builder(this).setTitle("Listening time").setMessage(stats)
                            .setPositiveButton("Close", null).show()
                    }.show()
                3 -> prefs.edit().putBoolean("private", !prefs.getBoolean("private", false)).apply()
                4 -> showMixes(player)
                5 -> startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/csv")
                    .putExtra(Intent.EXTRA_TITLE, "NOX-listening-history.csv"), 11)
                6 -> AlertDialog.Builder(this).setMessage("Delete the listening history on this phone?")
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                        ListeningHistory(this).use { it.clear() }
                        getSharedPreferences("mixes", MODE_PRIVATE).edit().clear().apply()
                    }.show()
            }
        }.show()
    }

    private fun showMixes(player: MediaController) {
        val names = arrayOf("Weekly discovery", "On repeat", "Rediscover")
        AlertDialog.Builder(this).setTitle("Mixes from device audio").setItems(names) { _, kind ->
            val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }.associateBy { it.mediaId }
            val today = java.time.LocalDate.now()
            val prefs = getSharedPreferences("mixes", MODE_PRIVATE)
            val monday = weekStart(today).toString()
            val mix = if (kind == 0 && prefs.getString("week", "") == monday) {
                val snapshot = org.json.JSONArray(prefs.getString("ids", "[]"))
                (0 until snapshot.length()).map { snapshot.getString(it) }.filter { it in items }
            } else {
                val totals = ListeningHistory(this).use { it.recordingTotals() }
                deviceMix(items.keys.toList(), totals, today, kind).also { tracks ->
                    if (kind == 0 && tracks.isNotEmpty()) prefs.edit().putString("week", monday)
                        .putString("ids", org.json.JSONArray(tracks).toString()).apply()
                }
            }
            if (mix.isEmpty() || (kind != 0 && mix.size < 10)) {
                AlertDialog.Builder(this).setMessage(if (kind == 0) "Add audio to your queue to make a weekly mix."
                    else "This mix needs ten eligible recordings with listening history.")
                    .setPositiveButton("Close", null).show()
            } else AlertDialog.Builder(this).setTitle(names[kind])
                .setItems(mix.map { items.getValue(it).mediaMetadata.title.toString() }.toTypedArray()) { _, index ->
                    player.setMediaItems(mix.map { items.getValue(it) }, index, 0L)
                    player.prepare()
                    player.play()
                }.setNegativeButton("Close", null).show()
        }.show()
    }

    private fun position() {
        val player = controller ?: return
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        val pos = player.currentPosition.coerceAtLeast(0L)
        fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
        elapsed.text = when {
            player.playerError != null -> "Playback failed · ${player.playerError?.errorCodeName}"
            player.playbackState == Player.STATE_BUFFERING -> "Buffering…"
            player.mediaItemCount == 0 -> "Choose audio on this phone to start a queue."
            else -> "${time(pos)} / ${time(duration)}"
        }
        progress.isEnabled = duration > 0 && player.isCurrentMediaItemSeekable
        if (!progress.isPressed) progress.progress = if (duration == 0L) 0 else (pos * 1000 / duration).toInt()
    }

    private fun refresh() {
        val player = controller
        title.text = player?.mediaMetadata?.title ?: "Now playing"
        play.text = if (player?.playWhenReady == true) "Pause" else "Play"
        play.isEnabled = (player?.mediaItemCount ?: 0) > 0
        val rows = (0 until (player?.mediaItemCount ?: 0)).map { i ->
            val item = requireNotNull(player).getMediaItemAt(i)
            "${if (i == player.currentMediaItemIndex) "▶ " else ""}${item.mediaMetadata.title}"
        }
        queue.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, rows)
        position()
    }

    private val pendingAudio = mutableListOf<Uri>()
    private fun addPendingAudio() {
        val player = controller ?: return
        for (uri in pendingAudio) {
            val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "Audio"
            player.addMediaItem(deviceItem(uri.toString(), name))
        }
        pendingAudio.clear()
    }

    @Deprecated("Platform result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 11 && resultCode == RESULT_OK && data?.data != null) {
            val uri = requireNotNull(data.data)
            Thread {
                val outcome = runCatching {
                    val output = contentResolver.openOutputStream(uri, "wt") ?: error("Could not open export.")
                    output.bufferedWriter().use { writer -> ListeningHistory(this).use { it.export(writer) } }
                }
                runOnUiThread {
                    Toast.makeText(this, if (outcome.isSuccess) "History exported" else "Export failed", Toast.LENGTH_SHORT).show()
                }
            }.start()
            return
        }
        if (requestCode != 10 || resultCode != RESULT_OK || data == null) return
        val clips = data.clipData
        val uris = if (clips == null) listOfNotNull(data.data) else (0 until clips.itemCount).map { clips.getItemAt(it).uri }
        for (uri in uris) {
            if (uri.scheme != "content") continue
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                .onSuccess { pendingAudio.add(uri) }
        }
        addPendingAudio()
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        connection = future
        future.addListener({
            if (connection === future) runCatching { future.get() }.onSuccess {
                controller = it
                it.addListener(listener)
                addPendingAudio()
                refresh()
                tick.run()
            }.onFailure { elapsed.text = "Player connection failed" }
        }, Executor { runOnUiThread(it) })
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
        controller?.removeListener(listener)
        connection?.let(MediaController::releaseFuture)
        connection = null
        controller = null
        super.onStop()
    }
}
