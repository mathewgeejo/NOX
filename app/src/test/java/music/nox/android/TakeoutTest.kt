package music.nox.android

import org.junit.Assert.assertEquals
import org.junit.Test

class TakeoutTest {
    @Test fun preservesRecordingNamesAndOrder() {
        val csv = "\uFEFFArtist Name,Video ID,Song Title\r\nArtist,first,\"Song, Live\"\r\nArtist,second,Song\r\n"
        val tracks = readLibraryCsv(csv.reader()).tracks
        assertEquals(2, tracks.length())
        assertEquals("Song, Live", tracks.getJSONObject(0).getString("title"))
        assertEquals("second", tracks.getJSONObject(1).getString("videoId"))
    }

    @Test fun keepsDuplicateEntriesAndReportsInvalidRecords() {
        val csv = "Video ID,Song Title,Artist Name\nx,First,A\n,Invalid,B\nx,First,A\n"
        val result = readLibraryCsv(csv.reader())
        assertEquals(2, result.tracks.length())
        assertEquals(1, result.rejected.size)
        assertEquals("x", result.tracks.getJSONObject(1).getString("videoId"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnrelatedGoogleExports() {
        readLibraryCsv("Video ID,Playlist ID\na,b".reader())
    }
}
