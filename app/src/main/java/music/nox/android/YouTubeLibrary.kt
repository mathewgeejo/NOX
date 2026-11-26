package music.nox.android

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal class YouTubeLibrary(private val token: String) {
    private fun items(endpoint: String, vararg filters: Pair<String, String>): Sequence<JSONObject> = sequence {
        var page = ""
        do {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val url = Uri.parse("https://www.googleapis.com/youtube/v3/$endpoint").buildUpon()
                .appendQueryParameter("maxResults", "50")
            for ((name, value) in filters) url.appendQueryParameter(name, value)
            if (page.isNotEmpty()) url.appendQueryParameter("pageToken", page)
            val connection = URL(url.toString()).openConnection() as HttpsURLConnection
            val result = try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.setRequestProperty("Authorization", "Bearer $token")
                val status = connection.responseCode
                if (status != 200) throw IOException("YouTube returned HTTP $status.")
                connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            } finally {
                connection.disconnect()
            }
            val rows = result.getJSONArray("items")
            for (index in 0 until rows.length()) yield(rows.getJSONObject(index))
            page = result.optString("nextPageToken")
        } while (page.isNotEmpty())
    }

    fun read(): JSONArray {
        val collections = JSONArray()
        val likes = items("videos", "part" to "snippet", "myRating" to "like")
        collections.put(collection("liked", "Liked on YouTube", likes, true))
        for (playlist in items("playlists", "part" to "snippet", "mine" to "true")) {
            val id = playlist.getString("id")
            val tracks = items("playlistItems", "part" to "snippet", "playlistId" to id)
            collections.put(collection(id, playlist.getJSONObject("snippet").getString("title"), tracks, false))
        }
        return collections
    }

    private fun collection(id: String, title: String, entries: Sequence<JSONObject>, liked: Boolean): JSONObject {
        val tracks = JSONArray()
        for (entry in entries) {
            val snippet = entry.getJSONObject("snippet")
            val video = if (liked) entry.getString("id") else snippet.getJSONObject("resourceId").optString("videoId")
            tracks.put(JSONObject().put("videoId", video).put("title", snippet.getString("title"))
                .put("channel", snippet.optString(if (liked) "channelTitle" else "videoOwnerChannelTitle")))
        }
        return JSONObject().put("id", id).put("title", title).put("tracks", tracks)
    }
}
