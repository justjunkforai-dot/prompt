package com.transformer.anyformat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.core.Fonts

/** All the letters of a font, and how they look in a text. A file can have several of them. */
@Composable fun FontPreview(fonts: List<Fonts.Font>, room: PaddingValues) = SelectionContainer {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room.with(22.dp, top = 8.dp)), Arrangement.spacedBy(44.dp), Alignment.CenterHorizontally) {
        for (font in fonts) Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
            val family = remember(font) { FontFamily(font.face) }
            @Composable fun Line(text: String, size: Int) = Text(text, style = TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = (size * 1.4f).sp))
            Text(font.name, style = Type.footnote, color = Theme.second)
            Line("Aa Bb Cc", 66)
            Line("ABCDEFGHIJKLM\nNOPQRSTUVWXYZ\nabcdefghijklm\nnopqrstuvwxyz\n0123456789 !?&@#%()", 26)
            for (size in listOf(12, 16, 20, 28, 40)) Line("The quick brown fox jumps over the lazy dog", size)
        }
    }
}
