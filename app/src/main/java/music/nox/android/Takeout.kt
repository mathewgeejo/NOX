package music.nox.android

import org.apache.commons.csv.CSVFormat
import org.json.JSONArray
import org.json.JSONObject
import java.io.Reader

internal data class LibraryImport(val tracks: JSONArray, val rejected: List<String>)

internal fun readLibraryCsv(input: Reader): LibraryImport {
    val reader = input.buffered()
    reader.mark(1)
    if (reader.read() != 0xFEFF) reader.reset()
    val format = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true)
        .setIgnoreEmptyLines(true).build()
    return format.parse(reader).use { csv ->
        require(csv.headerNames.containsAll(listOf("Video ID", "Song Title", "Artist Name"))) {
            "Choose the music library songs CSV from your Google export."
        }
        val tracks = JSONArray()
        val rejected = mutableListOf<String>()
        for (row in csv) {
            if (!row.isConsistent || row["Video ID"].isBlank() || row["Song Title"].isBlank()) {
                rejected.add("Record ${row.recordNumber}: missing ID, title, or column.")
                continue
            }
            tracks.put(JSONObject().put("videoId", row["Video ID"].trim())
                .put("title", row["Song Title"]).put("channel", row["Artist Name"])
                .put("album", if (row.isMapped("Album Title")) row["Album Title"] else ""))
        }
        LibraryImport(tracks, rejected)
    }
}
