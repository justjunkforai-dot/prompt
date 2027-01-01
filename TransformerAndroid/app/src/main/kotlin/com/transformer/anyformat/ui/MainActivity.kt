package com.transformer.anyformat.ui

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.music.Player
import com.transformer.anyformat.music.Transfer
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** The one that opens windows for the app. One that's on its way out can go after the next one has come: it mustn't take the buttons away from it. */
    private companion object { var front: MainActivity? = null }
    private val asking = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers -> Permissions.answered(answers) }
    private val picking = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { Pick.picked(it) }
    private val proving = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { Owner.answered(it.resultCode) }
    private val scanning = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { Scan.done(it.resultCode, it.data) }
    private val photos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { Pick.picked(it) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        fast()
        Feel.use(window.decorView)
        front = this
        Permissions.launch = { asking.launch(it) }
        Owner.launch = { proving.launch(it) }
        Pick.openFiles = { picking.launch(it) }
        Scan.open = { Scan.begin(this) { scanning.launch(androidx.activity.result.IntentSenderRequest.Builder(it).build()) } }
        Pick.openPhotos = { photos.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
        // From the list of recent apps it starts with what was wanted the last time, and that was done then.
        if (state == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) take(intent)
        if (Build.VERSION.SDK_INT < 30) Permissions.ask(Manifest.permission.WRITE_EXTERNAL_STORAGE) { Paths.documents.mkdirs(); Library.changed() }
        setContent {
            LaunchedEffect(Awake.isOn) { if (Awake.isOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            Root()
        }
    }
    override fun onDestroy() { if (front === this) { front = null; Permissions.launch = null; Owner.launch = null; Scan.open = null; Pick.openFiles = null; Pick.openPhotos = null }; super.onDestroy() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); take(intent) }
    override fun onResume() { super.onResume(); Feel.use(window.decorView); Library.changed(); App.scope.launch { Comings.back() } }
    override fun onStop() { super.onStop(); Comings.gone() }

    /** As many frames a second as the screen can show. */
    private fun fast() {
        val display = if (Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
        val now = display?.mode ?: return
        val best = display.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId; if (Build.VERSION.SDK_INT >= 35) isFrameRatePowerSavingsBalanced = false }
    }

    /** What another app, a shortcut or a widget wants. */
    private fun take(intent: Intent?) {
        intent ?: return
        val data = intent.data
        when (intent.action) {
            Intent.ACTION_VIEW -> when {
                data == null -> {}
                data.scheme == "transformer" -> Doors.open(data.toString().removePrefix("transformer:").trimStart('/'))
                else -> bring(listOf(data))
            }
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { bring(listOf(it)) } ?: intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                // Apps like to write something around the link.
                Regex("https?://\\S+").find(text)?.let { Doors.open(Doors.Way.Download(it.value)) }
            }
            Intent.ACTION_SEND_MULTIPLE -> bring(IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty())
        }
    }
    private fun bring(files: List<Uri>) {
        // The big player would hide where it goes.
        Player.isOpen = false
        lifecycleScope.launch {
            if (files.size == 1 && Transfer.isExport(Library.nameOf(files[0]))) { Library.tab = Library.Tab.music; Library.music = listOf(MusicRoute.Transfer); Transfer.read(files) } else {
                Library.tab = Library.Tab.files
                Library.add(files, thenOpen = true)
            }
        }
    }
}

/** What happens whenever the app comes to the front or leaves it. */
object Comings {
    suspend fun back() { Transfer.sync(); com.transformer.anyformat.music.Fresh.check() }
    fun gone() { Library.leavePrivate(); com.transformer.anyformat.music.Fresh.plan(); com.transformer.anyformat.music.MusicStore.save(); com.transformer.anyformat.music.ForYou.save(); com.transformer.anyformat.music.Player.save() }
}

/** Asks for permissions, in the moment they're needed. */
object Permissions {
    internal var launch: ((Array<String>) -> Unit)? = null
    private var then: ((Boolean) -> Unit)? = null
    fun has(permission: String) = App.context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun ask(vararg permissions: String, then: (Boolean) -> Unit) {
        val missing = permissions.filterNot(::has)
        if (missing.isEmpty()) return then(true)
        val launch = launch ?: return then(false)
        this.then = then
        runCatching { launch(missing.toTypedArray()) }.onFailure { this.then = null; then(false) }
    }
    internal fun answered(answers: Map<String, Boolean>) { then?.invoke(answers.values.all { it }); then = null }
    /** Where the user can change their mind. */
    fun settings() { runCatching { App.context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", App.context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    /** For the player's buttons and the progress of downloads. Without it both still work. */
    fun notifications() { if (Build.VERSION.SDK_INT >= 33) ask(Manifest.permission.POST_NOTIFICATIONS) {} }
}

/** The system's own windows for choosing files and pictures. */
object Pick {
    internal var openFiles: ((Array<String>) -> Unit)? = null
    internal var openPhotos: (() -> Unit)? = null
    private var then: ((List<Uri>) -> Unit)? = null
    fun files(types: Array<String> = arrayOf("*/*"), then: (List<Uri>) -> Unit) { this.then = then; runCatching { openFiles?.invoke(types) } }
    fun photos(then: (List<Uri>) -> Unit) { this.then = then; runCatching { openPhotos?.invoke() } }
    internal fun picked(files: List<Uri>) { if (files.isNotEmpty()) then?.invoke(files); then = null }
}
