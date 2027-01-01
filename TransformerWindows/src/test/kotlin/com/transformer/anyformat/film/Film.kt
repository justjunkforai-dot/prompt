package com.transformer.anyformat.film

import com.transformer.anyformat.MusicSamples
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.Lyrics
import com.transformer.anyformat.music.Mix
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Replay
import com.transformer.anyformat.music.Taste
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.pc.Walk
import com.transformer.anyformat.ui.Dust
import com.transformer.anyformat.ui.Keys
import com.transformer.anyformat.ui.Opening
import com.transformer.anyformat.ui.Words
import java.awt.event.KeyEvent
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The way through the app that's filmed, see scripts/film.sh. The songs in it don't exist, and the music was made for this. */
object Film {
    @JvmStatic fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }; val music = File(args[1])
        val from = System.getProperty("film.from")?.toDoubleOrNull() ?: 0.0
        Walk.guide = { window ->
            val (wide, high) = System.getProperty("film.size").split('x').map { it.toInt() }
            window.setBounds(0, 0, wide, high)
            listened()
            Walk.pretend(MusicSamples.mixes.take(2).map(::named))
            MusicStore.replace(MusicStore.all.let { all -> all.copy(liked = all.liked.map(::named), recent = all.recent.map(::named), playlists = all.playlists.map { it.copy(tunes = it.tunes.map(::named)) }) })
            val songs = MusicSamples.songs(60)
            val to = File(Paths.documents, "Songs").apply { mkdirs() }
            for (name in listOf("film-a.wav", "film-b.wav")) File(music, name).copyTo(File(to, name), true)
            songs.take(12).forEachIndexed { n, tune -> Words.keep(tune, if (n % 2 == 0) words else others) }
            MusicStore.replace(MusicStore.all.copy(downloads = songs.associate { it.id to MusicStore.Download(it, "Songs/film-${if (it.key.removePrefix("song").toInt() % 2 == 0) "a" else "b"}.wav", "wav", "original") }))
            Keys.zoomBy(4)
            delay(6000)
            withContext(Dispatchers.IO) {
                val studio = Studio(window, out, System.getProperty("film.pace").toInt()) { it >= from }
                try { if (System.getProperty("film.part") == "effects") studio.effects() else studio.scene() } catch (e: Throwable) { e.printStackTrace() } finally { studio.end() }
            }
        }
        com.transformer.anyformat.main(arrayOf("--walk", out.path))
    }

    /** Every song of the samples is from "First Songs", which looks odd in a row. */
    private fun named(tune: Tune) = if (tune.kind != "song" || tune.source != "youtube") tune else tune.copy(album = MusicSamples.album(tune.key.removePrefix("song").toIntOrNull() ?: 0).title)
    private fun named(mix: Mix) = mix.copy(tunes = mix.tunes.map(::named))

    /** Two months of listening that nobody did, for the look back. */
    private fun listened() {
        val songs = MusicSamples.songs(24); val days = Replay.Days(); val today = days.day(System.currentTimeMillis())
        val listens = (0..62).filter { it % 11 != 8 }.flatMap { day -> (0 until 9 + day % 5).map { n -> Taste.Listen(songs[(n * n + day) % (9 + day % 15)], days.begin(today.minusDays(day.toLong())) + 3_600_000L * (if (n % 4 == 0) 0 else -6) + n * 220_000L, 1.0, false, false) } }
        val all = Taste(listens.filter { it.date < System.currentTimeMillis() }.sortedBy { it.date })
        ForYou.javaClass.declaredMethods.first { it.name.startsWith("setTaste") }.apply { isAccessible = true }.invoke(ForYou, all)
    }

    private const val BAR = 4 * 60 / 94.0
    private val words = Lyrics(listOf("City lights are folding into morning", "Every street is humming out of tune", "You and I, we never needed warning", "Chasing down the shadow of the moon",
        "So turn it up, let the night come closer", "Turn it up until the windows glow", "We could be the last ones under neon", "Nowhere we should be, nowhere to go", "", "Hold on to the sound", "Hold on to the sound", "All the quiet roads are running homeward", "All the radios are singing low",
        "I can hear the summer in the static", "I can hear you everywhere I go", "", "So turn it up, let the night come closer", "Turn it up until the windows glow").mapIndexed { n, line -> Lyrics.Line(BAR * (n + 1.5), line) }, true, "the film")

    private val others = Lyrics(listOf("Meet me where the harbour lights are burning", "Salt upon the air and on your sleeve", "All the little boats are slowly turning", "No one in the world would have to leave", "Stay until the tide", "Stay until the tide", "", "Every wave is carrying a story", "Every story ends beside the sea").mapIndexed { n, line -> Lyrics.Line(0.9 + n * 4, line) }, true, "the film")

    /** Only what's new and wild: how it opens, the wave, the record, and dust. */
    private fun Studio.effects() {
        note("opening"); java.awt.EventQueue.invokeLater { Opening.again() }; wait(1.9)
        note("play"); click("button-Play"); wait(0.9); click("mini-player"); wait(1.5)
        note("pause, and on"); click("now-toggle"); wait(0.8); click("now-toggle"); wait(1.1)
        note("record"); click("now-record"); wait(2.4)
        note("next record"); click("now-next"); wait(2.2)
        note("dust"); click("now-queue"); wait(1.2)
        java.awt.EventQueue.invokeLater { val ids = Player.comingUp.drop(1).take(3).map { it.id }; Dust.away(ids) { Player.remove(Player.comingUp.indices.filter { Player.comingUp[it].id in ids }.toSet()) } }
        wait(1.8); note("end")
    }

    private fun Studio.scene() {
        wait(0.5); note("home")
        move("mix-weekly", 0.5f, 0.4f); wait(0.45); move("mix-daily2", 0.5f, 0.45f); wait(0.45); move("mix-repeat", 0.5f, 0.4f); wait(0.35)
        note("down the page"); roll(5); wait(0.55); roll(5); wait(0.8); roll(-10, 0.05); wait(0.9)
        note("play"); click("button-Play"); wait(1.7)
        note("queue"); click("now-queue"); wait(1.5)
        note("lyrics beside"); click("now-lyrics"); wait(1.8); click("now-lyrics"); wait(0.5)
        note("player"); click("mini-player"); wait(2.2)
        note("lyrics"); click("now-lyrics"); wait(0.25); move(1010.0, 1035.0); wait(5.6)
        note("next"); click("now-next"); wait(0.5); move(1010.0, 1035.0); wait(3.0)
        click("now-lyrics"); wait(1.2)
        note("record"); move(1920 * 0.5, 1080 * 0.36); down(); wait(0.75); up(); wait(3.2)
        note("back"); press(KeyEvent.VK_ESCAPE); wait(0.9)
        note("palette"); press(KeyEvent.VK_K, ctrl = true); wait(0.5); type("mila"); wait(0.9)
        note("artist"); click("offer-Mila Storm"); wait(1.6)
        move(1100.0, 640.0); roll(6); wait(0.9)
        note("album"); click("card-The Distance Between Two Cities at Night"); wait(1.8)
        note("files"); click("side-files"); wait(1.2)
        click("Holiday.zip"); wait(1.8)
        note("replay"); click("side-replay"); wait(1.0); click("All time"); wait(1.8); move(1100.0, 640.0); roll(6); wait(1.2)
        note("mini"); press(KeyEvent.VK_M, ctrl = true); wait(0.9); move(1740.0, 930.0); wait(1.3)
        note("home again"); click("side-home"); wait(1.5); note("end")
    }
}
