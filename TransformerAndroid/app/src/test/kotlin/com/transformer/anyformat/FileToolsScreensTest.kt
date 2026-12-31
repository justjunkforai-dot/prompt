package com.transformer.anyformat

import android.view.WindowManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.transformer.anyformat.core.Images
import com.transformer.anyformat.core.Media
import com.transformer.anyformat.core.Native
import com.transformer.anyformat.core.Prefs
import com.transformer.anyformat.core.Samples
import com.transformer.anyformat.core.Trash
import com.transformer.anyformat.core.Vault
import com.transformer.anyformat.ui.DeskModel
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.Owner
import com.transformer.anyformat.ui.Tool
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** The screens for single files, from the menus that lead to them. */
class FileToolsScreensTest : FilesWalk() {
    // MARK: Recently deleted

    @Test fun deletedAndBack() {
        fill(); show()
        for (name in listOf("Beach.jpg", "Projects", "Contract.pdf")) { reach(name, up = name == "Projects"); hold(name); reachInMenu("Delete"); tap("Delete"); find("It stays in Recently deleted for 30 days."); tap("Delete"); wait("$name is gone") { !File(home, name).exists() } }
        reach("Recently deleted"); find("3 items"); shoot("trash-door"); tap("Recently deleted")
        find("30 days left"); shoot("trash")
        tap("restore Beach.jpg"); wait("it's back") { File(home, "Beach.jpg").isFile }
        settle(); assertFalse(has("restore Beach.jpg"))
        tap("More for Contract.pdf"); shoot("trash-menu"); tap("Delete now"); find("Delete “Contract.pdf” for good?"); shoot("trash-question"); tap("Delete for good")
        wait("only one is left") { Trash.shared.items().size == 1 }
        settle(); tap("Empty"); tap("Delete for good"); find("There's nothing in here."); shoot("trash-empty")
        back(); settle(); assertFalse(has("Recently deleted")); assertTrue(has("Search"))
    }
    @Test @Config(fontScale = 1.5f) fun deletedInLargeLetters() {
        fill(); Trash.shared.put(File(home, "Projects/Old/Plan.txt")); Trash.shared.put(File(home, "Lake at night.jpg")); show()
        Library.path = listOf(Trash.shared.home); settle(60); shoot("trash-big")
    }

    // MARK: Copies, pins and facts

    @Test fun pinsGridAndInfo() {
        fill(); show()
        reach("Lake at night.jpg"); hold("Lake at night.jpg"); shoot("keep-menu"); reachInMenu("Pin to the top"); tap("Pin to the top")
        reach("Lake at night.jpg", up = true); assertTrue(has("Lake at night.jpg")); shoot("pinned")
        find("Holiday.zip").performTouchInput { down(center); repeat(11) { moveBy(Offset(30f, 0f)) }; advanceEventTime(300); up() }
        settle(); shoot("pin-swipe"); tap("Pin"); assertTrue(Library.isPinned(File(home, "Holiday.zip")))
        tap("More"); tap("Grid"); settle(60); shoot("grid")
        hold("Beach.jpg"); reachInMenu("Duplicate"); tap("Duplicate"); wait("a copy") { File(home, "Beach 2.jpg").isFile }
        Library.result = null; settle()
        hold("Beach.jpg"); reachInMenu("Info"); tap("Info"); find("info Name"); settle(); shoot("info"); tap("info-hash"); find("info SHA-256"); settle(10); shoot("info-hash")
        tap("info Picture"); back(); settle()
        tap("More"); tap("Select"); tap("Beach.jpg"); shoot("grid-select"); tap("Done")
        tap("More"); tap("List"); settle(); assertTrue(has("Search"))
    }
    @Test @Config(fontScale = 1.5f) fun gridAndInfoInLargeLetters() {
        fill(); Prefs.set("files-grid", true); Library.togglePin(File(home, "Beach.jpg")); show(); settle(60); shoot("grid-big")
        Library.informing = File(home, "Harbour.wav"); find("info Bit rate"); settle(60); shoot("info-big")
    }
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun gridLyingDown() { fill(); Prefs.set("files-grid", true); show(); settle(60); shoot("grid-land") }

    // MARK: Private

    @Test fun onlyForTheOwner() {
        fill(); show()
        // This phone has no lock.
        reach("Private"); shoot("private-door"); tap("Private"); find("Private opens with your finger, your face or the code of your phone. Set one of them up in the phone's settings first."); shoot("private-lockless")
        back(); settle()
        Owner.stub = { "" }
        tap("Private"); find("Only for you"); shoot("private-closed"); assertFalse(Vault.isOpen)
        Owner.stub = { null }
        tap("open-private"); find("Nothing private yet"); shoot("private-empty")

        assertTrue("no pictures of it", rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        back(); settle()
        hold("Report.docx"); reachInMenu("Move to Private"); shoot("private-menu"); tap("Move to Private"); wait("it's hidden") { File(Vault.home, "Report.docx").isFile && Library.jobs.isEmpty() }
        reach("Lake at night.jpg", up = true); hold("Lake at night.jpg"); tap("Move…"); shoot("private-move"); tap("to Private"); wait("so is this") { File(Vault.home, "Lake at night.jpg").isFile && Library.jobs.isEmpty() }
        settle(); assertFalse(has("Lake at night.jpg"))
        reach("Private"); tap("Private"); find("Report.docx"); settle(60); shoot("private-open")
        hold("Report.docx"); shoot("private-file-menu"); reachInMenu("Delete"); tap("Delete"); find("This can't be undone."); tap("Delete"); wait("it's gone") { !File(Vault.home, "Report.docx").exists() }
        assertTrue(Trash.shared.items().isEmpty())
        rule.runOnUiThread { Library.leavePrivate() }
        settle(); assertFalse(Vault.isOpen); shoot("private-left"); assertTrue(has("More")); assertFalse(has("Lake at night.jpg"))
        assertTrue(rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0)
    }
    @Test @Config(fontScale = 1.5f) fun closedInLargeLetters() { Owner.stub = { "" }; show(); Library.path = listOf(Vault.home); settle(60); shoot("private-big") }
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun closedLyingDown() { Owner.stub = { "" }; show(); Library.path = listOf(Vault.home); settle(60); shoot("private-land") }

    // MARK: Cutting

    private fun film(name: String, sound: Boolean = true) = File(home, name).also { film -> runBlocking {
        Media.ffmpeg(listOf("-filter_complex", "testsrc=s=640x360:d=12,format=yuv420p[v];sine=d=12[a]", "-map", "[v]") + (if (sound) listOf("-map", "[a]", "-c:a", "aac") else emptyList()) + listOf("-c:v", "libx264", "-g", "24", film.path))
    } }
    private fun text(tag: String) = find(tag).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString { it.text }

    @Test fun cutting() {
        film("Birthday.mp4"); show()
        hold("Birthday.mp4"); reachInMenu("Cut…"); shoot("cut-menu"); tap("Cut…"); find("cut-play"); settle(80); shoot("cut-film")
        find("cut-save").assertIsNotEnabled()
        // The handles, where a finger finds them.
        find("cut-handle-Start").performTouchInput { down(center); moveBy(Offset(150f, 0f)); moveBy(Offset(60f, 0f)); up() }; settle()
        find("cut-handle-End").performTouchInput { down(center); moveBy(Offset(-240f, 0f)); up() }; settle()
        assertTrue(text("cut-Start"), text("cut-Start") > "0:01.0")
        assertTrue(text("cut-End"), text("cut-End") < "0:11.0")
        val end = text("cut-End")
        tap("End a little later"); assertFalse(end == text("cut-End")); shoot("cut-film-part")
        reach("cut-save"); find("cut-save").performClick(); wait("it's cut") { File(home, "Birthday cut.mp4").isFile && Library.jobs.isEmpty() }
        settle(); shoot("cut-done")
        val long = Native.probe(File(home, "Birthday cut.mp4").path)!!.duration
        assertTrue("$long", long in 3.0..10.5)
        assertNull(Library.tool)
    }
    @Test fun cuttingASong() {
        val song = put("Voice.wav", Samples.song(20, 262.0)); show()
        settle(); rule.runOnUiThread { Library.tool = Tool.Cutting(song) }; find("cut-play"); settle(80); shoot("cut-sound")
        tap("cut-play"); settle(20); tap("Pause")
        tap("Make a ringtone"); find("Make it"); shoot("cut-ringtone"); tap("Make it"); wait("it's made") { File(home, "Voice ringtone.m4a").isFile && Library.jobs.isEmpty() }
        assertEquals(30.0, Native.probe(File(home, "Voice ringtone.m4a").path)!!.duration, 0.2)
    }
    private fun cutting(name: String, file: File) { show(); settle(); rule.runOnUiThread { Library.tool = Tool.Cutting(file) }; find("cut-play"); settle(80); shoot(name) }
    @Test @Config(fontScale = 1.5f) fun cuttingInLargeLetters() = cutting("cut-big", film("Birthday party.mp4"))
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun cuttingLyingDown() = cutting("cut-land", film("Birthday.mp4"))
    @Test @Config(qualifiers = "w1280dp-h800dp-land-240dpi") fun cuttingOnATablet() = cutting("cut-tablet", film("Birthday.mp4"))
    @Test fun nothingToCut() { val file = put("Broken.mp3", ByteArray(300)); show(); rule.runOnUiThread { Library.tool = Tool.Cutting(file) }; find("There's no sound or picture in this file."); settle(); shoot("cut-broken"); tap("Cancel"); settle(); assertNull(Library.tool) }

    // MARK: Pictures

    @Test fun editing() {
        put("Lake.jpg", picture(3)); show()
        hold("Lake.jpg"); reachInMenu("Edit…"); tap("Edit…"); find("edit-save"); settle(80); shoot("edit"); find("edit-save").assertIsNotEnabled()
        tap("16:9"); settle(); shoot("edit-wide"); assertTrue(text("edit-size"), text("edit-size").contains("1500 × 844"))
        // A corner, and then the whole frame.
        val stage = find("The picture").fetchSemanticsNode().size
        tap("Free")
        val high = stage.width * 844f / 1500
        find("The picture").performTouchInput { down(Offset(width.toFloat() - 4, center.y + high / 2 - 4)); repeat(5) { moveBy(Offset(-60f, -30f)) }; up() }; settle(); shoot("edit-corner")
        assertFalse(text("edit-size").contains("1500 ×"))
        val before = text("edit-size")
        find("The picture").performTouchInput { down(center); repeat(5) { moveBy(Offset(20f, 6f)) }; up() }; settle(); assertEquals("only moved", before, text("edit-size"))
        tap("Rotate"); settle(); tap("Mirror"); settle(); shoot("edit-turned")
        tap("Reset"); assertTrue(text("edit-size").contains("1500 × 1000"))
        find("edit-tilt").performTouchInput { click(Offset(width * 0.62f, center.y)) }; settle(); shoot("edit-tilt")
        reach("edit-width"); find("edit-width").performTextInput("600"); settle(); assertTrue(text("edit-size"), text("edit-size").contains("600 × 400"))
        reach("edit-clean"); tap("edit-clean"); reach("edit-save"); settle(); shoot("edit-below"); tap("Save over the original")
        wait("it's saved") { Library.jobs.isEmpty() && Trash.shared.items().size == 1 }
        settle(); assertEquals(600, runBlocking { Images.load(File(home, "Lake.jpg")) }[0].width); assertNull(Library.tool)
    }
    private fun editing(name: String) { val file = put("A picture with a long name of the lake.jpg", picture(3, 1000, 1500)); show(); settle(); rule.runOnUiThread { Library.tool = Tool.Editing(file) }; find("edit-save"); settle(80); shoot(name) }
    @Test @Config(fontScale = 1.5f) fun editingInLargeLetters() = editing("edit-big")
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun editingLyingDown() = editing("edit-land")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-240dpi") fun editingOnATablet() = editing("edit-tablet")

    // MARK: Pages

    @Test fun sorting() {
        booklet(File(home, "Manual.pdf"), 7); show()
        hold("Manual.pdf"); reachInMenu("Pages…"); tap("Pages…"); find("page 7"); settle(60); shoot("pages")
        // The first page goes to the fifth place: down a row, and to the middle.
        val from = find("page 1").fetchSemanticsNode().boundsInRoot
        val to = find("page 5").fetchSemanticsNode().boundsInRoot
        val way = to.center - from.center
        rule.onAllNodes(isRoot())[0].performTouchInput { down(from.center); advanceEventTime(700); repeat(12) { moveBy(way / 12f, 30) } }; settle(10); shoot("pages-dragged")
        rule.onAllNodes(isRoot())[0].performTouchInput { up() }; settle()
        val model = (Library.tool as Tool.Sorting).model
        assertEquals(listOf(1, 2, 3, 4, 0, 5, 6), model.stack.pages.map { it.number })
        assertTrue("dragging doesn't choose", model.selection.isEmpty())
        tap("page 1"); tap("page 3"); tap("Rotate"); settle(); shoot("pages-chosen")
        tap("Take out"); wait("a part of it is saved") { File(home, "Manual pages.pdf").isFile && Library.jobs.isEmpty() }; settle(); shoot("pages-out")
        tap("page 2"); tap("pages-Delete"); assertEquals(6, model.stack.pages.size)
        tap("More"); shoot("pages-menu"); tap("Lock with a password…"); find("New password").performTextInput("test 1"); shoot("pages-lock"); tap("Lock"); assertEquals("test 1", model.password)
        tap("Save"); shoot("pages-save"); tap("Save over the original"); wait("it's saved") { Trash.shared.items().size == 1 && Library.jobs.isEmpty() }; settle()
        assertNull(Library.tool)
        // And back into it.
        rule.runOnUiThread { Library.result = null; Library.tool = Tool.Sorting(File(home, "Manual.pdf")) }
        find("Password needed"); find("Password").performTextInput("wrong"); tap("Open"); find("That password didn't work. “Manual.pdf” is locked."); shoot("pages-wrong")
        find("Password").performTextInput("test 1"); tap("Open"); find("page 6"); assertFalse(has("page 7"))
        tap("Cancel"); settle(); assertNull(Library.tool)
    }
    @Test fun sortingBehindTheDoor() {
        Owner.stub = { null }
        Vault.open(); val file = booklet(File(Vault.home, "Secret.pdf"), 2); show(); Library.path = listOf(Vault.home); settle()
        rule.runOnUiThread { Library.tool = Tool.Sorting(file) }; find("page 2"); tap("page 1"); tap("pages-Delete"); settle()
        // The user goes to another app to choose more pages, and comes back.
        Owner.stub = { "" }
        rule.runOnUiThread { Vault.isExpectingFiles = true; Library.leavePrivate() }; settle(); find("Only for you"); assertFalse(has("page 1")); shoot("pages-private")
        Owner.stub = { null }; tap("open-private"); find("page 1"); assertFalse("nothing is lost", has("page 2"))
        // Simply leaving the app closes it.
        rule.runOnUiThread { Library.leavePrivate() }; settle(); assertNull(Library.tool); assertFalse(has("page 1"))
    }
    private fun sorting(name: String) { val file = booklet(File(home, "Manual.pdf"), 14); show(); settle(); rule.runOnUiThread { Library.tool = Tool.Sorting(file) }; find("page 5"); settle(60); tap("page 2"); shoot(name) }
    @Test @Config(fontScale = 1.5f) fun sortingInLargeLetters() = sorting("pages-big")
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun sortingLyingDown() = sorting("pages-land")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-240dpi") fun sortingOnATablet() = sorting("pages-tablet")

    // MARK: Send to a computer

    private fun visit(path: String, method: String = "GET", body: String? = null, cookie: String = "") = (URL(text("desk-address") + path).openConnection(Proxy.NO_PROXY) as HttpURLConnection).run {
        requestMethod = method
        setRequestProperty("Cookie", cookie)
        if (body != null) { doOutput = true; outputStream.use { it.write(body.encodeToByteArray()) } }
        responseCode to (getHeaderField("Set-Cookie") ?: "").substringBefore(';')
    }
    @Test fun sending() {
        DeskModel.stub = { null }
        fill(); show(); tap("More"); shoot("desk-menu"); tap("Send to a computer"); find("Connect this phone to the same Wi-Fi as your computer."); settle(); shoot("desk-offline")
        // The Wi-Fi comes.
        DeskModel.stub = { InetAddress.getByName("127.0.0.1") }
        find("desk-address"); settle(); shoot("desk")
        val code = text("desk-code").replace(" ", "")
        assertEquals(6, code.length)
        val wrong = if (code == "111111") "222222" else "111111"
        assertEquals(403, visit("/code", "POST", wrong).first); find("That wasn't right. 9 more tries are left."); shoot("desk-wrong")
        val (status, pass) = visit("/code", "POST", code)
        assertEquals(200, status); find("A computer is connected")
        assertEquals(201, visit("/file/From%20the%20computer.txt", "PUT", "hello", pass).first); find("1 file has arrived"); settle(); shoot("desk-joined")
        assertEquals("hello", File(home, "From the computer.txt").readText())
        // Closed is closed.
        val address = text("desk-address")
        tap("Done"); settle(); reach("From the computer.txt"); assertNull(Library.tool)
        wait("nobody answers") { runCatching { URL(address).openConnection(Proxy.NO_PROXY).getInputStream() }.isFailure }
    }
    private fun sending(name: String) { DeskModel.stub = { InetAddress.getByName("127.0.0.1") }; show(); settle(); rule.runOnUiThread { Library.tool = Tool.Sending }; find("desk-address"); settle(60); shoot(name); tap("Done"); settle() }
    @Test @Config(fontScale = 1.5f) fun sendingInLargeLetters() = sending("desk-big")
    @Test @Config(qualifiers = "w915dp-h412dp-land-420dpi") fun sendingLyingDown() = sending("desk-land")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-240dpi") fun sendingOnATablet() = sending("desk-tablet")
}
