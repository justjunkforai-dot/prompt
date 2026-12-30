package com.transformer.anyformat

import com.transformer.anyformat.music.Haul
import com.transformer.anyformat.music.ListReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Playlists from other apps. */
class ListReaderTest {
    private fun read(name: String, text: String) = ListReader.read(text.encodeToByteArray(), name)
    private fun names(list: Haul.ListOfSongs?) = list?.tunes.orEmpty().map { it.title + " / " + (it.artist ?: "-") }

    @Test fun spotifysOwnFiles() {
        val lists = read("Playlist1.json", """{"playlists":[{"name":"Gym","items":[{"track":{"trackName":"Till I Collapse","artistName":"Eminem","albumName":"The Eminem Show","trackUri":"spotify:track:1"},"episode":null},{"track":null,"episode":{"name":"x"}}]},{"name":"Gym","items":[{"track":{"trackName":"One","artistName":"U2"}}]},{"name":"Empty","items":[]}]}""")
        assertEquals(listOf("Gym", "Gym"), lists.lists.map { it.name })
        assertEquals("two playlists may have the same name", 2, lists.lists.map { it.id }.toSet().size)
        assertEquals("spotify:track:1", lists.lists[0].tunes[0].key)
        assertEquals("The Eminem Show", lists.lists[0].tunes[0].album)

        val mine = read("YourLibrary.json", """{"tracks":[{"artist":"Adele","album":"25","track":"Hello","uri":"spotify:track:2"}],"albums":[{"artist":"Daft Punk","album":"Discovery"}],"artists":[{"name":"Queen"}],"shows":[],"bannedTracks":[]}""")
        assertEquals(listOf(true), mine.lists.map { it.isLiked })
        assertEquals(listOf("Discovery"), mine.albums.map { it.title })
        assertEquals("album discovery daft punk", mine.albums[0].key)
        assertEquals(listOf("artist"), mine.artists.map { it.kind })

        val history = read("StreamingHistory_music_0.json", """[{"endTime":"2024-05-01 10:22","artistName":"Queen","trackName":"Bohemian Rhapsody","msPlayed":354000},{"endTime":"2024-05-01 10:23","artistName":"X","trackName":"Skip","msPlayed":3000},{"endTime":"2024-05-01 10:25","artistName":"Y","trackName":"Half","msPlayed":25000}]""")
        assertEquals(listOf("Bohemian Rhapsody", "Half"), history.listens.map { it.tune.title })
        assertEquals(listOf(false, true), history.listens.map { it.skipped })
        assertEquals(1_714_558_920_000, history.listens[0].date)
        val long = read("Streaming_History_Audio_2023_1.json", """[{"ts":"2023-02-01T08:00:00Z","ms_played":200000,"master_metadata_track_name":"T","master_metadata_album_artist_name":"A","reason_end":"trackdone","skipped":false},{"ts":"2023-02-01T08:00:00Z","ms_played":20000,"master_metadata_track_name":null,"episode_name":"P"}]""")
        assertEquals(listOf("A"), long.listens.map { it.tune.artist })
        assertEquals(1_675_238_400_000, long.listens[0].date)
        assertTrue(read("Userdata.json", """{"username":"x","country":"IN"}""").isEmpty)
        assertTrue(read("SearchQueries.json", """[{"platform":"IPHONE","searchQuery":"x"}]""").isEmpty)
        // Liked songs in two files are one list, playlists with one name are two.
        val both = mine + read("YourLibrary1.json", """{"tracks":[{"artist":"A","track":"B"}]}""") + lists
        assertEquals(listOf(2, 1, 1), both.lists.map { it.tunes.size })
    }

    @Test fun tablesAndLists() {
        val table = read("liked_songs.csv", "\"Track URI\",\"Track Name\",\"Artist URI(s)\",\"Artist Name(s)\",\"Album Name\",\"Track Duration (ms)\"\n\"spotify:track:5\",\"Say \"\"Hi\"\", now\",\"x\",\"A, B\",\"L\",\"215000\"\r\n\"spotify:track:6\",\"Two\",\"x\",\"C\",\"\",\"61000\"\n").lists.single()
        assertEquals(listOf("Say \"Hi\", now / A, B", "Two / C"), names(table))
        assertEquals(listOf(215.0, 61.0), table.tunes.map { it.duration })
        assertTrue(table.isLiked)
        val several = read("my music.csv", "Track name,Artist name,Album,Playlist name,Type\nOne,U2,X,Rock,Playlist\nHello,Adele,25,Soft,Playlist\nTwo,U2,,Rock,Playlist\n")
        assertEquals(listOf("Rock", "Soft"), several.lists.map { it.name })
        assertEquals(listOf("One / U2", "Two / U2"), names(several.lists[0]))
        val summer = read("Summer.m3u8", "#EXTM3U\n#EXTINF:215,Adele - Hello\nhttp://x/1.mp3\n#EXTINF:-1,\nMusic/Blur%20-%20Song%202.mp3\nC:\\Music\\A+B - 100%.mp3\n").lists.single()
        assertEquals(listOf("Hello / Adele", "Song 2 / Blur", "100% / A+B"), names(summer))
        assertEquals(listOf(215.0, null, null), summer.tunes.map { it.duration })
        assertEquals(listOf("Hello / Adele", "Song 2 / Blur", "One Vision / Queen", "Bohemian Rhapsody / Queen", "99 Luftballons / -", "Lukas Graham / 7 Years"),
            names(read("list.txt", "1. Adele - Hello\n2) Blur – Song 2\n03 - Queen - One Vision\nBohemian Rhapsody by Queen\n99 Luftballons\n7 Years - Lukas Graham\n").lists.single()))
        assertEquals(listOf("A & B / C"), names(read("x.xspf", "<?xml version=\"1.0\"?><playlist version=\"1\"><trackList><track><title>A &amp; B</title><creator>C</creator></track></trackList></playlist>").lists.single()))
        assertEquals("a file that breaks off still gives what came before", listOf("A / C"), names(read("x.xspf", "<playlist><trackList><track><title>A</title><creator>C</creator></track><track><tit").lists.single()))
        assertEquals(listOf("One / U2", "Two / -"), names(read("radio.pls", "[playlist]\nFile1=http://x/1\nTitle1=U2 - One\nLength1=-1\nFile2=http://x/2\nTitle2=Two\n").lists.single()))
        assertEquals(listOf("Ärger / Rosenstolz"), names(ListReader.read("Name\tArtist\tTime\nÄrger\tRosenstolz\t200\n".toByteArray(Charsets.UTF_16), "it.txt").lists.single()))
        assertEquals("other languages have other titles", listOf("Titel / Artiest", "Ärger / Rosenstolz"), names(read("nl.txt", "Titel\tArtiest\nÄrger\tRosenstolz\n").lists.single()))
        assertEquals("songs in brackets aren't JSON", listOf("[Intro] / Queen"), names(read("a.txt", "Queen - [Intro]\n").lists.single()))
        assertEquals(1, read("b.txt", "[Intro] by Queen\n").lists.single().tunes.size)
        assertTrue(read("empty.txt", "").isEmpty)
        assertTrue(ListReader.read(byteArrayOf(0x62, 0x70, 0x6c, 0x69, 0x73, 0x74, 0x30, 0x30, 1, 2), "Library.plist").isEmpty)
    }

    @Test fun whatIsPasted() {
        assertEquals(listOf("https://open.spotify.com/playlist/abc", "https://open.spotify.com/playlist/def"), ListReader.pasted("Look: https://open.spotify.com/playlist/abc\nspotify:playlist:def https://open.spotify.com/playlist/abc").links)
        assertEquals(listOf("https://music.apple.com/x", "https://youtu.be/y"), ListReader.pasted("music.apple.com/x,youtu.be/y").links)
        assertEquals(listOf("Hello / Adele", "One / U2"), names(ListReader.pasted("Adele - Hello\nU2 - One").lists.single()))
        assertTrue(ListReader.pasted("  \n ").isEmpty)
    }

    @Test fun anITunesLibrary() {
        val song = "<key>12</key><dict><key>Track ID</key><integer>12</integer><key>Name</key><string>N &amp; M</string><key>Artist</key><string>A</string><key>Total Time</key><integer>200000</integer><key>Play Count</key><integer>9</integer><key>Play Date UTC</key><date>2023-11-14T22:13:20Z</date><key>Artwork</key><data>AAAA</data></dict>"
        val talk = "<key>13</key><dict><key>Name</key><string>Talk</string><key>Podcast</key><true/></dict>"
        fun list(name: String, more: String = "") = "<dict><key>Name</key><string>$name</string>$more<key>Playlist Items</key><array><dict><key>Track ID</key><integer>12</integer></dict><dict><key>Track ID</key><integer>13</integer></dict></array></dict>"
        val haul = read("Library.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple Computer//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n<plist version=\"1.0\"><dict><key>Major Version</key><integer>1</integer><key>Tracks</key><dict>$song$talk</dict><key>Playlists</key><array>${list("Library", "<key>Master</key><true/>")}${list("Mine", "<key>Playlist Persistent ID</key><string>AB12</string>")}</array></dict></plist>")
        assertEquals(listOf("Mine"), haul.lists.map { it.name })
        assertEquals("AB12", haul.lists[0].id)
        assertEquals(listOf("N & M / A"), names(haul.lists[0]))
        assertEquals(200.0, haul.lists[0].tunes[0].duration!!, 0.0)
        assertEquals(listOf(0, 9, 18, 27), haul.listens.map { ((1_700_000_000_000 - it.date) / 86_400_000).toInt() })
    }

    @Test fun whatWasPlayedMost() {
        fun rows(songs: Int) = "[" + (0 until songs).joinToString(",") { n -> List(3 + n % 3) { """{"endTime":"2024-05-01 10:2$it","artistName":"A$n","trackName":"T$n","msPlayed":200000}""" }.joinToString(",") } + "]"
        assertNull("too little to tell", read("StreamingHistory0.json", rows(9)).favourites("Most"))
        val best = read("StreamingHistory0.json", rows(30)).favourites("Most", 20)!!
        assertEquals(20, best.tunes.size)
        assertEquals("T11", best.tunes[0].title)
        assertEquals(10, best.tunes.count { it.title.drop(1).toInt() % 3 == 2 })
    }

    @Test fun longHistoriesAreQuick() {
        val text = (0 until 60_000).joinToString(",", "[", "]") { """{"ts":"2023-02-01T08:00:00Z","username":"x","platform":"ios","ms_played":${it % 300_000},"conn_country":"DE","master_metadata_track_name":"Track $it","master_metadata_album_artist_name":"Artist ${it % 500}","master_metadata_album_album_name":"Album","spotify_track_uri":"spotify:track:$it","episode_name":null,"reason_start":"trackdone","reason_end":"trackdone","shuffle":false,"skipped":false,"offline":false,"incognito_mode":false}""" }
        val start = System.nanoTime()
        val haul = read("Streaming_History_Audio.json", text)
        val took = (System.nanoTime() - start) / 1_000_000
        assertEquals(60_000, haul.listens.size)
        println("CHECKED a history with 60000 lines, ${text.length shr 20} MB: $took ms")
        assertTrue("far too slow: $took ms", took < 8000)
    }
}
