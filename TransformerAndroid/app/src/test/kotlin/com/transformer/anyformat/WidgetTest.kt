package com.transformer.anyformat

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.util.SizeF
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.music.Board
import com.transformer.anyformat.music.ExoDeck
import com.transformer.anyformat.music.FeelTile
import com.transformer.anyformat.music.ForYou
import com.transformer.anyformat.music.MusicHaptics
import com.transformer.anyformat.music.MusicStore
import com.transformer.anyformat.music.NowWidget
import com.transformer.anyformat.music.PlayTile
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.PlayerService
import com.transformer.anyformat.music.Press
import com.transformer.anyformat.music.Quick
import com.transformer.anyformat.music.QuickWidget
import com.transformer.anyformat.music.Tiles
import com.transformer.anyformat.music.Tune
import com.transformer.anyformat.music.WidgetFeed
import com.transformer.anyformat.music.VinylWidget
import com.transformer.anyformat.music.Widgets
import java.io.File
import kotlin.reflect.KClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Widgets on a home screen that isn't there: what they show when something happens, and what their buttons do. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = QuietApp::class)
class WidgetTest {
    private lateinit var folder: File
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val home get() = shadowOf(AppWidgetManager.getInstance(app))
    private val told = ArrayList<Set<Widgets.Kind>>()

    @Before fun begin() {
        folder = runBlocking { Paths.temporary() }
        Prefs.set("autoplay", false); Prefs.set("crossfade", null); Prefs.set("tiles", null)
        MusicStore.replace(MusicStore.Contents()); ForYou.forget()
        File(Paths.support, "queue.json").delete()
        Widgets.changed(); told.clear()
        // So that nothing changes while a test looks at it.
        Widgets.place = Dispatchers.Main
        Player.reset(); Player.start()
        WidgetFeed.draw = { _, size -> Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2070A0.toInt()) } }
        WidgetFeed.tell = { board, kinds -> told += kinds; Widgets.show(board, kinds) }
    }
    @After fun end() {
        Player.reset(); idle(500)
        WidgetFeed.tell = { board, kinds -> Widgets.show(board, kinds) }; WidgetFeed.move = { Widgets.move(it) }
        MusicHaptics.isOn = false; Prefs.set("tiles", null)
        idle(500)
        Widgets.place = Dispatchers.Default; Player.makeDeck = { ExoDeck() }
        folder.deleteRecursively(); Downloader.stub = null
    }
    private fun song(title: String) = Tune.file(File(folder, "$title.wav").apply { writeBytes(Samples.tone(300.0, 300.0)) }).copy(title = title, artist = "Artist of $title", duration = 300.0)
    /** Puts one on the home screen, as big as it's told. */
    private fun put(kind: KClass<out AppWidgetProvider>, size: SizeF): Int {
        val name = ComponentName(app, kind.java)
        home.addInstalledProvider(AppWidgetProviderInfo().apply { provider = name; minWidth = 40; minHeight = 40 })
        val id = home.createWidget(kind.java, R.layout.widget_room)
        AppWidgetManager.getInstance(app).updateAppWidgetOptions(id, Bundle().apply { putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(size)) })
        idle(1000)
        return id
    }
    private fun <T : View> look(id: Int, part: Int): T? = home.getViewFor(id)?.findViewById(part)
    private fun text(id: Int, part: Int) = look<TextView>(id, part)?.takeIf { it.isShown || it.visibility == View.VISIBLE }?.text?.toString()

    private fun tap(id: Int, part: Int) = assertTrue(look<View>(id, part)!!.performClick())

    @Test fun itShowsWhatPlaysAndTheButtonsWork() {
        val id = put(NowWidget::class, SizeF(360f, 400f))
        wait("the empty one") { text(id, R.id.title) == "Nothing is playing" }
        val songs = listOf("One", "Two", "Three").map(::song)
        Player.play(songs)
        wait("the song") { text(id, R.id.title) == "One" && text(id, R.id.artist) == "Artist of One" && look<View>(id, R.id.toggle)?.contentDescription == "Pause" }
        wait("the cover's colour") { WidgetFeed.board.now?.song?.tint?.let { it != Board.TINT } == true }
        assertEquals(listOf("Two", "Three"), WidgetFeed.board.next.map { it.title })
        tap(id, R.id.next)
        wait("the next song") { Player.tune == songs[1] && text(id, R.id.title) == "Two" }
        tap(id, R.id.toggle)
        wait("it's paused") { !Player.isPlaying && look<View>(id, R.id.toggle)?.contentDescription == "Play" }
        tap(id, R.id.like)
        wait("it's liked") { MusicStore.likes(songs[1]) && look<View>(id, R.id.like)?.contentDescription == "Remove from liked songs" }
        tap(id, R.id.toggle)
        wait("it goes on") { Player.isPlaying }
        // The first line under "Coming up".
        tap(id, R.id.song)
        wait("the one that was tapped") { Player.tune == songs[2] && text(id, R.id.title) == "Three" }
    }

    /** The layout is what moves. As long as it stays the same one, the record goes on turning while everything else changes. */
    @Test fun theRecordPlayer() {
        Player.makeDeck = { FakeDeck("fake", SystemClock::elapsedRealtime, App.scope) }
        val id = put(VinylWidget::class, SizeF(360f, 170f))
        wait("the empty one") { text(id, R.id.title) == "Nothing is playing" }
        val songs = listOf("One", "Two", "Three").map(::song)
        Player.play(songs)
        wait("the song") { text(id, R.id.title) == "One" && look<View>(id, R.id.toggle)?.contentDescription == "Pause" }
        wait("the cover's colour") { WidgetFeed.board.now?.song?.tint?.let { it != Board.TINT } == true }
        idle(1000)
        val record = look<View>(id, R.id.disc)!!
        tap(id, R.id.like)
        wait("it's liked") { look<View>(id, R.id.like)?.contentDescription == "Remove from liked songs" }
        idle(45_000)
        assertTrue("the same record all the time", look<View>(id, R.id.disc) === record)
        tap(id, R.id.toggle)
        wait("it's paused") { look<View>(id, R.id.toggle)?.contentDescription == "Play" }
        assertTrue("it runs out", look<View>(id, R.id.disc) !== record)
        tap(id, R.id.toggle); wait("it goes on") { look<View>(id, R.id.toggle)?.contentDescription == "Pause" }
        for (title in listOf("Two", "Three")) {
            tap(id, R.id.next)
            wait(title) { text(id, R.id.title) == title }
            assertEquals("the other one rolls away", View.VISIBLE, look<View>(id, R.id.leaving)!!.visibility)
        }
        idle(2000); tap(id, R.id.like); idle(1000)
        assertEquals("and isn't sent any more", View.GONE, look<View>(id, R.id.leaving)!!.visibility)
    }

    @Test fun nothingIsSaidWithoutAReason() {
        // Songs that keep exact time: real sound is played in fits and starts in here.
        Player.makeDeck = { FakeDeck("fake", SystemClock::elapsedRealtime, App.scope) }
        Player.play(listOf(song("One"), song("Two")))
        wait("it plays") { Player.isPlaying && !Player.isBuffering }
        idle(3000)
        assertEquals("no widgets, no work", emptyList<Set<Widgets.Kind>>(), told)
        val id = put(NowWidget::class, SizeF(360f, 170f)); put(QuickWidget::class, SizeF(360f, 90f))
        idle(4000); told.clear()
        // Time alone is no news.
        repeat(5) { WidgetFeed.soon(); idle(400) }
        assertEquals(emptyList<Set<Widgets.Kind>>(), told)
        // Only the line goes on.
        val moves = ArrayList<Double>()
        WidgetFeed.move = { moves += it.now!!.time }
        idle(60_000)
        assertTrue("$moves", moves.size in 5..7 && moves.zipWithNext().all { (a, b) -> b - a in 9.0..11.0 })
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(false)
        moves.clear(); idle(60_000)
        assertEquals("nobody is looking", emptyList<Double>(), moves)
        assertEquals("One", text(id, R.id.title)); assertEquals(emptyList<Set<Widgets.Kind>>(), told)
        Player.pause(); idle(1000)
        assertEquals("only the one that shows it", setOf(Widgets.Kind.now, Widgets.Kind.vinyl, Widgets.Kind.play), told.single())
    }

    @Test fun quickButtonsPlayOrOpen() {
        val song = song("Liked one")
        MusicStore.toggleLike(song)
        val id = put(QuickWidget::class, SizeF(360f, 90f))
        wait("the buttons") { text(id, R.id.title) == "Search" }
        // Another choice shows after the next look.
        Quick.choose(id, listOf(Quick.liked, Quick.files, Quick.mix, Quick.link))
        done { WidgetFeed.publish(setOf(Widgets.Kind.quick)) }
        wait("the other button") { text(id, R.id.title) == "Liked" }
        tap(id, R.id.tile)
        wait("liked songs play") { Player.tune?.id == song.id && Player.isPlaying }
        // Without songs the button opens the app instead of doing nothing.
        Quick.choose(id, listOf(Quick.files, Quick.liked, Quick.mix, Quick.link))
        done { WidgetFeed.publish(setOf(Widgets.Kind.quick)) }
        tap(id, R.id.tile); idle(200)
        assertEquals("transformer:files", shadowOf(app).nextStartedActivity?.dataString)
    }

    /** The app was closed. A tap on the widget brings back what was playing. */
    @Test fun aTapWakesTheMusic() {
        val songs = listOf(song("One"), song("Two"))
        songs.forEach(MusicStore::toggleLike)
        Player.play(songs, at = 1)
        wait("it plays") { Player.isPlaying && !Player.isBuffering }
        Player.pause(); Player.save(); idle(2000)
        Player.reset(); Player.start()
        app.sendBroadcast(Intent(app, Press::class.java).setAction("press").setData(Uri.fromParts("press", "toggle", null)))
        wait("the song from before") { Player.tune?.title == "Two" && Player.isPlaying }
    }

    @Test fun theTiles() {
        val play = Robolectric.setupService(PlayTile::class.java); val feel = Robolectric.setupService(FeelTile::class.java)
        play.onTileAdded(); feel.onTileAdded()
        assertTrue(Tiles.areThere && Tiles.has(Tiles.Kind.play) && !Tiles.has(Tiles.Kind.mix))
        play.onStartListening(); feel.onStartListening(); idle(300)
        assertEquals(Tile.STATE_INACTIVE, play.qsTile.state); assertEquals(Tile.STATE_INACTIVE, feel.qsTile.state)
        Player.play(listOf(song("One"))); idle(500)
        play.onStartListening(); idle(300)
        assertEquals(Tile.STATE_ACTIVE, play.qsTile.state); assertEquals("One", play.qsTile.subtitle.toString())
        play.onClick(); idle(1500)
        assertFalse(Player.isPlaying); assertEquals(Tile.STATE_INACTIVE, play.qsTile.state)
        feel.onClick(); idle(1500)
        assertTrue(MusicHaptics.isOn); assertEquals(Tile.STATE_ACTIVE, feel.qsTile.state); assertEquals("On", feel.qsTile.subtitle.toString())
        play.onTileRemoved(); feel.onTileRemoved()
        assertFalse(Tiles.areThere)
    }

    /** Names, descriptions, pictures and the settings screen: everything the launcher's list and the app's own page ask for. */
    @Test fun theLauncherFindsThem() {
        val manager = app.packageManager
        val found = manager.queryBroadcastReceivers(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(app.packageName), android.content.pm.PackageManager.GET_META_DATA)
        assertEquals(Widgets.Kind.entries.map { it.provider.java.name }.toSet(), found.map { it.activityInfo.name }.toSet())
        for (one in found) {
            assertTrue(one.loadLabel(manager).length > 5)
            val look = app.resources.getXml(one.activityInfo.metaData.getInt("android.appwidget.provider"))
            while (look.name != "appwidget-provider") look.next()
            val space = "http://schemas.android.com/apk/res/android"
            assertTrue(app.getString(look.getAttributeResourceValue(space, "description", 0)).endsWith("."))
            assertNotNull(app.getDrawable(look.getAttributeResourceValue(space, "previewImage", 0)))
            look.getAttributeValue(space, "configure")?.let { assertNotNull(manager.getActivityInfo(ComponentName(app, it), 0)) }
        }
        assertEquals(PlayerService::class.java.name, manager.getServiceInfo(ComponentName(app, PlayerService::class.java), 0).name)
    }
}
