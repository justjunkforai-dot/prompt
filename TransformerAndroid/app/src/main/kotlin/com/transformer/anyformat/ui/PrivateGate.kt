package com.transformer.anyformat.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.transformer.anyformat.core.Vault
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Only the owner of the phone gets past this. */
@Composable fun PrivateGate(isWanted: () -> Boolean = { Library.path.lastOrNull()?.let(Vault::holds) == true }, content: @Composable () -> Unit) {
    if (Vault.isOpen) return content()
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var isAsking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    fun ask() {
        if (isAsking || activity == null) return
        isAsking = true
        scope.launch { try { problem = Owner.prove(activity) ?: "".also { Vault.open() } } finally { isAsking = false } }
    }
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        // Not in the background, and not while the closed folder is sliding out of the screen.
        life.currentStateFlow.first { it == Lifecycle.State.RESUMED }
        if (isWanted()) ask()
    }
    Page("Private") { room ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val side = if (maxHeight < 520.dp) 68.dp else 112.dp
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).fillMaxWidth().padding(room.with(32.dp, top = 8.dp)), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Box(Modifier.padding(bottom = 10.dp).size(side).pane(side * 0.285f), Alignment.Center) { SilverIcon(Icons.Rounded.Lock, side * 0.4f) }
                Text("Only for you", style = Type.title2, textAlign = TextAlign.Center)
                Text(problem.ifEmpty { "Files in here can't be seen by other apps, and it closes when you leave the app. They stay on this phone: its backups don't contain them." }, Modifier.widthIn(max = 420.dp), style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center)
                SilverButton("Open", Modifier.padding(top = 14.dp).widthIn(min = 220.dp).testTag("open-private"), onTap = ::ask)
            }
        }
    }
}
