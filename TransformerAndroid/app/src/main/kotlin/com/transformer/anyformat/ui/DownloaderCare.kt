package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Browser
import com.transformer.anyformat.core.Downloader
import com.transformer.anyformat.core.told
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Updating the downloader and asking how it is, from wherever there's a menu for it. */
object DownloaderCare {
    var message by mutableStateOf<String?>(null)
    /** What it's busy with right now. */
    var work by mutableStateOf<String?>(null)
        private set
    var hasUpdates by mutableStateOf(false)
        private set
    suspend fun look() { hasUpdates = withContext(Dispatchers.IO) { Downloader.hasUpdates } }

    fun update() = run("Updating…") { Downloader.update().also { look() } }
    fun undo() = run("One moment…") { withContext(Dispatchers.IO) { Downloader.forgetUpdates() }; look(); "Close Transformer completely and open it again to use the version it came with." }
    fun tell() = run("Checking…") { report(Downloader.selfTest()) }
    fun signOut() { Browser.signOutEverywhere(); message = "You're signed out of every site." }

    private fun run(name: String, job: suspend () -> String) {
        if (work != null) return
        work = name
        App.scope.launch(Dispatchers.Main) { try { message = job() } catch (e: CancellationException) { throw e } catch (e: Throwable) { message = e.told } finally { work = null } }
    }

    fun report(answer: JsonObject): String {
        fun word(name: String) = (answer[name] as? JsonPrimitive)?.content ?: "missing"
        val broken = listOfNotNull("page scripts".takeIf { word("javascript") != "[2,4] 21" }, "YouTube's puzzles".takeIf { word("solver") != "true" }, "secure connections".takeIf { word("ssl") == "missing" })
        val sites = word("sites").toIntOrNull()?.let { "\n%,d kinds of sites".format(it) } ?: ""
        return (if (broken.isEmpty()) "Everything works." else "Something is wrong with " + broken.joinToString(" and ") + ". Updating may help.") + "\n\nyt-dlp ${word("yt-dlp")}\ngallery-dl ${word("gallery-dl")}\nPython ${word("python")}$sites"
    }
}

/** Goes on every screen with a menu for the downloader, but only on the front one. */
@Composable fun DownloaderAlerts() {
    DownloaderCare.work?.let { Dialog(onDismissRequest = {}) {
        Row(Modifier.glass(24.dp, smoked = true).padding(26.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(24.dp), Color.White, 2.5.dp); Text(it, style = Type.body) }
    } }
    DownloaderCare.message?.let { Alert("Downloader", it, { DownloaderCare.message = null }) }
}
