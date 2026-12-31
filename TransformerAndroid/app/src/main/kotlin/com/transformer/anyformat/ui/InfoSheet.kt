package com.transformer.anyformat.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.FileFacts
import com.transformer.anyformat.core.told
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Everything about one file. Every line can be copied. */
@Composable fun InfoSheet(file: File) {
    var facts by remember { mutableStateOf<List<FileFacts.Fact>>(emptyList()) }
    var copied by remember { mutableStateOf<String?>(null) }
    var hash by remember { mutableStateOf<String?>(null) }
    var isHashing by remember { mutableStateOf(false) }
    LaunchedEffect(file) { facts = withContext(Dispatchers.IO) { FileFacts.read(file) } }
    // Runs as long as this is open, and stops with it.
    LaunchedEffect(isHashing) {
        if (!isHashing) return@LaunchedEffect
        hash = try { withContext(Dispatchers.IO) { FileFacts.sha256(file) } } catch (e: CancellationException) { throw e } catch (e: Exception) { e.told }
        isHashing = false
    }
    LaunchedEffect(copied) { if (copied != null) { delay(1200); copied = null } }
    val copy = { fact: FileFacts.Fact ->
        runCatching { App.context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(fact.name, fact.value)) }
        Feel.tick()
        copied = fact.name
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 32.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        if (facts.isEmpty()) CircularProgressIndicator(Modifier.padding(vertical = 60.dp), Color.White)
        for (fact in facts) Line(fact, copied == fact.name) { copy(fact) }
        val done = hash
        if (facts.isNotEmpty()) {
            if (done != null) FileFacts.Fact("SHA-256", done).let { Line(it, copied == it.name) { copy(it) } }
            else if (!file.isDirectory) Row(Modifier.widthIn(max = 660.dp).fillMaxWidth().tap(!isHashing, 0.985f) { isHashing = true }.testTag("info-hash").pane(16.dp).heightIn(min = 48.dp).padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Work out the SHA-256", style = Type.subheadline)
                if (isHashing) CircularProgressIndicator(Modifier.size(18.dp), Color.White, 2.dp) else Icon(Icons.Rounded.Tag, null, Modifier.size(20.dp), Theme.second)
            }
            Text("Tap a line to copy it.", Modifier.padding(top = 8.dp), style = Type.footnote, color = Theme.second)
        }
    }
}

@Composable private fun Line(fact: FileFacts.Fact, isCopied: Boolean, copy: () -> Unit) = Row(Modifier.widthIn(max = 660.dp).fillMaxWidth().tap(scale = 0.985f, onTap = copy).testTag("info " + fact.name).pane(16.dp).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Text(fact.name, style = Type.subheadline, color = Theme.second)
    val isHash = fact.name == "SHA-256"
    Text(if (isCopied) "Copied" else fact.value, Modifier.weight(1f), style = if (isHash) Type.footnote.copy(fontFamily = FontFamily.Monospace) else Type.subheadline, textAlign = TextAlign.End)
}
