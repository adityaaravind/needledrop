package io.github.adityaaravind.needledrop

import io.github.adityaaravind.needledrop.spotify.challengeFor
import io.github.adityaaravind.needledrop.spotify.parseAlbum
import io.github.adityaaravind.needledrop.spotify.parseSavedTracks
import io.github.adityaaravind.needledrop.spotify.parseSearch
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotifyParsingTest {

    @Test
    fun challengeMatchesRfc7636Vector() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            challengeFor("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun searchTracksSkipsNullsAndPicksLargestCover() {
        val json = JSONObject(
            """{"tracks":{"items":[null,{"uri":"spotify:track:1","name":"Song","duration_ms":200000,
            "artists":[{"name":"A"},{"name":"B"}],
            "album":{"uri":"spotify:album:9","name":"Alb","images":[{"url":"small","width":64},{"url":"big","width":640}]}}]}}""",
        )
        val result = parseSearch(json, albums = false)
        assertEquals(1, result.size)
        val sleeve = result[0]
        assertEquals("spotify:album:9", sleeve.albumUri)
        assertEquals("Alb", sleeve.albumTitle)
        assertEquals("big", sleeve.coverUrl)
        assertEquals("A, B", sleeve.artist)
        assertEquals("spotify:track:1", sleeve.track?.uri)
        assertEquals(200000L, sleeve.track?.durationMs)
    }

    @Test
    fun searchAlbumsSkipsNullsAndEmptyImagesGiveNoCover() {
        val json = JSONObject(
            """{"albums":{"items":[null,{"uri":"spotify:album:9","name":"Alb","artists":[{"name":"A"}],"images":[]}]}}""",
        )
        val result = parseSearch(json, albums = true)
        assertEquals(1, result.size)
        assertNull(result[0].coverUrl)
        assertNull(result[0].track)
    }

    @Test
    fun albumJoinsTwoArtistsAndTakesYearFromReleaseDate() {
        val json = JSONObject(
            """{"uri":"spotify:album:9","name":"Alb","release_date":"1999-05-01",
            "artists":[{"name":"A"},{"name":"B"}],"images":[],
            "tracks":{"total":1,"items":[{"uri":"spotify:track:1","name":"T","duration_ms":1000,"artists":[{"name":"A"}]}]}}""",
        )
        val album = parseAlbum(json)
        assertEquals("A, B", album.artist)
        assertEquals("1999", album.year)
        assertNull(album.coverUrl)
        assertEquals(1, album.tracks.size)
        assertEquals("T", album.tracks[0].title)
    }

    @Test
    fun savedTracksSkipsLocalFiles() {
        val json = JSONObject(
            """{"items":[
            {"track":{"uri":"spotify:local:x","is_local":true,"name":"L","duration_ms":1,"artists":[],
              "album":{"uri":"spotify:album:x","name":"x","images":[]}}},
            {"track":{"uri":"spotify:track:2","name":"Real","duration_ms":2000,"artists":[{"name":"C"}],
              "album":{"uri":"spotify:album:2","name":"Two","images":[]}}}]}""",
        )
        val result = parseSavedTracks(json)
        assertEquals(1, result.size)
        assertEquals("spotify:track:2", result[0].track?.uri)
        assertEquals("spotify:album:2", result[0].albumUri)
    }
}
