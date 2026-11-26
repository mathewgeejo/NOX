package music.nox.android

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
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
    private val appearance by lazy { getSharedPreferences("appearance", MODE_PRIVATE) }
    private lateinit var root: LinearLayout
    private var collections = JSONArray()
    private var selection: String? = null
    private var selectedRow = 0
    private var busy = false
    private var message = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        selection = state?.getString("selection")
        selectedRow = state?.getInt("row") ?: 0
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
            textSize = size * (if (appearance.getBoolean("large", false)) 1.15f else 1f)
            setTextColor(Color.WHITE)
            setPadding(0, dp(4), 0, dp(if (appearance.getBoolean("compact", false)) 2 else 8))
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
        root.setBackgroundColor(if (appearance.getBoolean("graphite", false)) 0xff151515.toInt() else Color.BLACK)
        val groups = (0 until collections.length()).map { collections.getJSONObject(it) }
        val selected = groups.find { it.getString("id") == selection }
        label(selected?.getString("title") ?: "Your library", 30f)
        if (selected == null) {
            action("Open player") { startActivity(Intent(this, PlayerActivity::class.java)) }
            val menu = Button(this).apply {
                text = "Library options"
                isAllCaps = false
                isEnabled = !busy
                setOnClickListener {
                    val options = arrayOf("Search library", "Sync coverage", "Appearance", "Export appearance", "Import appearance", "Reset appearance")
                    AlertDialog.Builder(this@LibraryActivity).setItems(options) { _, selectedOption ->
                        when (selectedOption) {
                            0 -> searchLibrary(groups)
                            1 -> coverage(groups)
                            2 -> configureAppearance()
                            3 -> startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT)
                                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "NOX-appearance.json"), 3)
                            4 -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
                                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 4)
                            5 -> { Appearance().save(appearance); render() }
                        }
                    }.show()
                }
            }
            root.addView(menu)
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
                    selectedRow = 0
                    render()
                } else {
                    val track = tracks.getJSONObject(position)
                    AlertDialog.Builder(this@LibraryActivity).setTitle(track.getString("title"))
                        .setMessage("YouTube ID: ${track.getString("videoId")}\n\nFull-track streaming is unavailable in this prototype.")
                        .setPositiveButton("Close", null).show()
                }
            }
            if (tracks != null) setSelection(selectedRow.coerceAtMost((tracks.length() - 1).coerceAtLeast(0)))
        })
    }

    private fun coverage(groups: List<JSONObject>) {
        val lines = groups.map { "${it.getString("title")} · ${it.getJSONArray("tracks").length()} entries" }
        val timestamp = cache.getLong("syncedAt", 0L)
        val lastSync = if (timestamp > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(timestamp)) else "No recorded sync"
        val details = listOf("Last Google refresh: $lastSync", "Google supplies owned playlists and liked videos. Saved songs use the CSV export.",
            cache.getString("importReport", "").orEmpty(), lines.joinToString("\n")).filter { it.isNotBlank() }
        AlertDialog.Builder(this).setTitle("Library coverage").setMessage(details.joinToString("\n\n"))
            .setPositiveButton("Close", null).show()
    }

    private fun configureAppearance() {
        val keys = listOf("large", "graphite", "compact")
        val values = keys.map { appearance.getBoolean(it, false) }.toBooleanArray()
        AlertDialog.Builder(this).setTitle("Appearance")
            .setMultiChoiceItems(arrayOf("Larger headings", "Graphite background", "Compact spacing"), values) { _, index, checked -> values[index] = checked }
            .setPositiveButton("Apply") { _, _ ->
                Appearance(values[0], values[1], values[2]).save(appearance)
                render()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun searchLibrary(groups: List<JSONObject>) {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val query = EditText(this).apply { hint = "Title, artist, album, or playlist"; isSingleLine = true }
        val list = ListView(this)
        panel.addView(query)
        panel.addView(list)
        val dialog = AlertDialog.Builder(this).setTitle("Search library").setView(panel).setNegativeButton("Close", null).create()
        data class SearchHit(val label: String, val collectionId: String, val position: Int)
        val entries = buildList<SearchHit> {
            for (group in groups) {
                val id = group.getString("id")
                val name = group.getString("title")
                add(SearchHit(name, id, 0))
                val tracks = group.getJSONArray("tracks")
                for (i in 0 until tracks.length()) {
                    val track = tracks.getJSONObject(i)
                    val detail = listOf(track.optString("title"), track.optString("channel"), track.optString("album"), name)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    add(SearchHit(detail, id, i))
                }
            }
        }
        fun filter(text: String) {
            val hits = entries.filter { it.label.contains(text.trim(), ignoreCase = true) }
            list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, hits.map { it.label })
            list.setOnItemClickListener { _, _, i, _ ->
                selection = hits[i].collectionId
                selectedRow = hits[i].position
                dialog.dismiss()
                render()
            }
        }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = filter(s.toString())
            override fun afterTextChanged(s: Editable?) {}
        })
        filter("")
        dialog.show()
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
            check(cache.edit().putString("google", data.toString()).putLong("syncedAt", System.currentTimeMillis()).commit()) { "Could not save library." }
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
            3 -> data.data?.let { uri -> work("Exporting appearance…") {
                val output = contentResolver.openOutputStream(uri, "wt") ?: error("Could not open export.")
                output.bufferedWriter().use { it.write(Appearance.load(appearance).json()) }
            } }
            4 -> data.data?.let { uri -> work("Importing appearance…") {
                val input = contentResolver.openInputStream(uri) ?: error("Could not open preset.")
                val text = input.bufferedReader().use { reader ->
                    val chars = CharArray(8193)
                    var used = 0
                    while (used < chars.size) {
                        val n = reader.read(chars, used, chars.size - used)
                        if (n < 0) break
                        used += n
                    }
                    require(used < chars.size) { "Preset is too large." }
                    String(chars, 0, used)
                }
                Appearance.parse(text).save(appearance)
            } }
            1 -> runCatching { Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data) }
                .onSuccess { sync(it) }.onFailure { finishAction("Google authorization failed.") }
            2 -> {
                val uri = data.data ?: return
                work("Importing saved songs…") {
                    val imported = contentResolver.openInputStream(uri)?.bufferedReader()?.use(::readLibraryCsv)
                        ?: error("Could not open that file.")
                    val report = "CSV import: ${imported.tracks.length()} accepted · ${imported.rejected.size} rejected" +
                        imported.rejected.take(20).joinToString(separator = "\n", prefix = "\n")
                    require(imported.tracks.length() > 0 || imported.rejected.isEmpty()) { "No valid songs in export. " + imported.rejected.first() }
                    check(cache.edit().putString("export", imported.tracks.toString()).putString("importReport", report.trim()).commit()) { "Could not save import." }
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
        outState.putInt("row", selectedRow)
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
