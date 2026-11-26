package music.nox.android

import org.apache.commons.csv.CSVFormat
import org.json.JSONArray
import org.json.JSONObject
import java.io.Reader

internal fun readLibraryCsv(input: Reader): JSONArray {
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
        for (row in csv) tracks.put(JSONObject().put("videoId", row["Video ID"])
            .put("title", row["Song Title"]).put("channel", row["Artist Name"]))
        tracks
    }
}
