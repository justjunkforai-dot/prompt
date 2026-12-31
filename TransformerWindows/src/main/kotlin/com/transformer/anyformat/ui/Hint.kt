package com.transformer.anyformat.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/** Says what a button is for, and which key does the same, when the mouse rests on it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable fun Hint(text: String, keys: String? = null, modifier: Modifier = Modifier, above: Boolean = false, content: @Composable () -> Unit) = TooltipArea({
    Row(Modifier.background(Color(0xF224262B), RoundedCornerShape(9.dp)).border(0.7.dp, Theme.edge, RoundedCornerShape(9.dp)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(text, style = Type.caption.copy(fontWeight = FontWeight.Medium), color = Color.White, maxLines = 1)
        keys?.let { Text(it, style = Type.caption, color = Theme.second, maxLines = 1) }
    }
}, modifier, 550, if (above) TooltipPlacement.ComponentRect(Alignment.TopCenter, Alignment.TopCenter, DpOffset(0.dp, (-6).dp)) else TooltipPlacement.ComponentRect(Alignment.BottomCenter, Alignment.BottomCenter, DpOffset(0.dp, 6.dp)), content)
