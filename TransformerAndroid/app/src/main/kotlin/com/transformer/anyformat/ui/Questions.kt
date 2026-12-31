package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Everything that can come up over a screen: sheets, questions and what went wrong. */
@Composable internal fun Questions() {
    Library.converting?.let { Sheet({ Library.converting = null }) { ConvertSheet(it) { Library.converting = null } } }
    Library.moving?.let { Sheet({ Library.moving = null }) { MoveSheet(it) { Library.moving = null } } }
    Library.informing?.let { Sheet({ Library.informing = null }, "Info") { InfoSheet(it) } }
    Library.linking?.let { Sheet({ Library.linking = null }) { LinkSheet(it) { Library.linking = null } } }
    Library.filing?.let { Sheet({ Library.filing = null }, "Add to playlist") { FilingSheet(it) { Library.filing = null } } }
    Library.failure?.let { Alert("Something went wrong", it, { Library.failure = null }) }
    Library.note?.let { Alert("Partly done", it, { Library.note = null }) }
    Library.passwordRequest?.let { PasswordQuestion(it) }
}

@Composable private fun PasswordQuestion(request: Library.PasswordRequest) {
    var password by remember(request) { mutableStateOf("") }
    val open = { Library.passwordAnswered(); request.retry(password) }
    Alert("Password needed", (if (request.wasWrong) "That password didn't work. " else "") + "“${request.name}” is locked.", Library::passwordAnswered, {
        Field(password, { password = it }, "Password", keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go), actions = KeyboardActions(onGo = { open() }), secret = true)
    }, listOf(AlertButton("Open", strong = true, enabled = password.isNotEmpty()) { request.retry(password) }, AlertButton("Cancel")))
}

/** A place to type in. */
@Composable fun Field(text: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier, icon: ImageVector? = null, keyboard: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, secret: Boolean = false, lines: Int = 1, end: @Composable () -> Unit = {}) =
    androidx.compose.foundation.text.BasicTextField(text, change, modifier.fillMaxWidth(), textStyle = Type.body.copy(color = Color.White), cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White), keyboardOptions = keyboard, keyboardActions = actions,
        singleLine = lines == 1, maxLines = lines, minLines = lines, visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None) { field ->
        Row(Modifier.pane(if (lines == 1) 23.dp else 16.dp).padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp), if (lines == 1) Alignment.CenterVertically else Alignment.Top) {
            icon?.let { Icon(it, null, Modifier.size(20.dp), Theme.second) }
            Box(Modifier.weight(1f)) { if (text.isEmpty()) Text(hint, style = Type.body, color = Theme.third, maxLines = lines, overflow = TextOverflow.Ellipsis); field() }
            end()
        }
    }
