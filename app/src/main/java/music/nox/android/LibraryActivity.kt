package music.nox.android

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.*
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class LibraryActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val cache by lazy { getSharedPreferences("library", MODE_PRIVATE) }
    private lateinit var root: LinearLayout
    private var collections = JSONArray()
    private var selection: String? = null
    private var busy = false
    private var message = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        selection = state?.getString("selection")
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(dp(20), insets.systemWindowInsetTop + dp(12), dp(20), insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(root)
        load()
    }

    private fun load() = work("Opening library…") {
        val data = JSONArray(cache.getString("google", "[]"))
        appendSavedSongs(data)
        runOnUiThread { collections = data }
    }

    private fun work(status: String, job: () -> Unit) {
        busy = true
        message = status
        render()
        worker.execute {
            val error = runCatching(job).exceptionOrNull()
            runOnUiThread {
                if (!isDestroyed) finishAction(error?.localizedMessage ?: "")
            }
        }
    }

    private fun finishAction(status: String) {
        busy = false
        message = status
        render()
    }

    private fun dp(value: Int) = (resources.displayMetrics.density * value).toInt()

    private fun label(value: String, size: Float) {
        root.addView(TextView(this).apply {
            text = value
            textSize = size
            setTextColor(Color.WHITE)
            setPadding(0, dp(4), 0, dp(8))
        })
    }

    private fun action(name: String, click: () -> Unit) {
        root.addView(Button(this).apply {
            text = name
            isAllCaps = false
            isEnabled = !busy
            setOnClickListener { click() }
        })
    }

    private fun render() {
        root.removeAllViews()
        val groups = (0 until collections.length()).map { collections.getJSONObject(it) }
        val selected = groups.find { it.getString("id") == selection }
        label(selected?.getString("title") ?: "Your library", 30f)
        if (selected == null) {
            action(if (cache.contains("google")) "Refresh from YouTube" else "Connect YouTube") { authorize() }
            action("Import saved songs CSV") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE), 2)
            }
            if (groups.isNotEmpty()) action("Clear imported library") {
                AlertDialog.Builder(this).setMessage("Remove the imported library from this phone?")
                    .setNegativeButton("Cancel", null).setPositiveButton("Clear") { _, _ ->
                        cache.edit().clear().apply()
                        collections = JSONArray()
                        finishAction("")
                    }.show()
            }
        } else action("Back to library") { selection = null; render() }
        if (message.isNotEmpty()) label(message, 15f)
        val tracks = selected?.getJSONArray("tracks")
        if (groups.isEmpty() && !busy) label("Connect to load your playlists and liked videos, or import your saved songs from Google Takeout.", 16f)
        if (tracks != null) label("${tracks.length()} tracks · Playback unavailable", 15f)
        val rows = tracks?.let { array -> (0 until array.length()).map { index ->
            val track = array.getJSONObject(index)
            listOf(track.getString("title"), track.getString("channel")).filter { it.isNotBlank() }.joinToString("\n")
        } } ?: groups.map { "${it.getString("title")}  ·  ${it.getJSONArray("tracks").length()}" }
        root.addView(ListView(this).apply {
            adapter = ArrayAdapter(this@LibraryActivity, android.R.layout.simple_list_item_1, rows)
            isEnabled = !busy
            setOnItemClickListener { _, _, position, _ ->
                if (tracks == null) {
                    selection = groups[position].getString("id")
                    render()
                } else {
                    val track = tracks.getJSONObject(position)
                    AlertDialog.Builder(this@LibraryActivity).setTitle(track.getString("title"))
                        .setMessage("YouTube ID: ${track.getString("videoId")}\n\nFull-track streaming is unavailable in this prototype.")
                        .setPositiveButton("Close", null).show()
                }
            }
        })
    }

    private fun authorize() {
        busy = true
        message = "Connecting to Google…"
        render()
        val request = AuthorizationRequest.builder().setRequestedScopes(
            listOf(Scope("https://www.googleapis.com/auth/youtube.readonly"))).build()
        Identity.getAuthorizationClient(this).authorize(request)
            .addOnSuccessListener(this) { result ->
                val pending = result.pendingIntent
                if (pending == null) sync(result)
                else runCatching { startIntentSenderForResult(pending.intentSender, 1, null, 0, 0, 0) }
                    .onFailure { finishAction("Could not open Google consent.") }
            }.addOnFailureListener(this) { finishAction("Google connection failed. ${it.localizedMessage}") }
    }

    private fun sync(result: AuthorizationResult) {
        val token = result.accessToken ?: return finishAction("Google did not grant library access.")
        work("Refreshing playlists and likes…") {
            val data = YouTubeLibrary(token).read()
            check(cache.edit().putString("google", data.toString()).commit()) { "Could not save library." }
            appendSavedSongs(data)
            runOnUiThread { collections = data }
        }
    }

    private fun appendSavedSongs(data: JSONArray) {
        cache.getString("export", null)?.let {
            data.put(JSONObject().put("id", "export").put("title", "Saved songs · Google export")
                .put("tracks", JSONArray(it)))
        }
    }

    @Deprecated("Platform result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return finishAction("")
        when (requestCode) {
            1 -> runCatching { Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data) }
                .onSuccess { sync(it) }.onFailure { finishAction("Google authorization failed.") }
            2 -> {
                val uri = data.data ?: return
                work("Importing saved songs…") {
                    val tracks = contentResolver.openInputStream(uri)?.bufferedReader()?.use(::readLibraryCsv)
                        ?: error("Could not open that file.")
                    check(cache.edit().putString("export", tracks.toString()).commit()) { "Could not save import." }
                    val updated = JSONArray(cache.getString("google", "[]"))
                    appendSavedSongs(updated)
                    runOnUiThread { collections = updated }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("selection", selection)
    }

    @Deprecated("Platform back callback")
    override fun onBackPressed() {
        if (selection == null) super.onBackPressed() else { selection = null; render() }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
