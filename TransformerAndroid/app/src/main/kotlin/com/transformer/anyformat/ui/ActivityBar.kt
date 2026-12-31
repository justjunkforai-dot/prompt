package com.transformer.anyformat.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.core.Vault
import java.io.File

/** Progress of what's running (a conversion and a download can run side by side), then a pointer to the result. */
@Composable internal fun ActivityBar() = Column(Modifier.animateContentSize(Motion.snappy()), Arrangement.spacedBy(8.dp)) {
    val active = Library.active
    for (job in active) Row(Modifier.fillMaxWidth().glass(24.dp, smoked = true).padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Text(if (job.isPrivate && !Vault.isOpen) "Working on a private file" else job.title, style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val part by animateFloatAsState(job.progress.toFloat(), label = "progress")
            if (job.progress > 0) LinearProgressIndicator({ part }, Modifier.fillMaxWidth().height(4.dp), Color.White, Color.White.copy(0.18f), gapSize = 0.dp, drawStopIndicator = {}) else LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp), Color.White, Color.White.copy(0.18f), gapSize = 0.dp)
            if (job.detail.isNotEmpty()) Text(job.detail, style = Type.caption, color = Theme.second, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val waiting = Library.jobs.count { it.lane == job.lane } - 1
        if (waiting > 0) Text("+$waiting", style = Type.footnote, color = Theme.second)
        Text("Cancel", Modifier.tap { Library.cancel(job) }.padding(6.dp), style = Type.subheadline.copy(fontWeight = FontWeight.Medium))
    }
    val result = Library.result
    AnimatedVisibility(active.isEmpty() && result != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        val shown = remember { arrayOfNulls<File>(1) }.also { if (result != null) it[0] = result }[0] ?: return@AnimatedVisibility
        Row(Modifier.fillMaxWidth().glass(24.dp, smoked = true).padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), Color.White)
            Text(shown.name, Modifier.weight(1f).padding(horizontal = 12.dp), style = Type.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            IconTap(Icons.Rounded.Share, "Share", size = 20.dp, room = 40.dp) { Share.files(listOf(shown)) }
            Text("Open", Modifier.tap { Library.open(shown) }.padding(horizontal = 8.dp, vertical = 10.dp), style = Type.subheadline.copy(fontWeight = FontWeight.SemiBold))
            IconTap(Icons.Rounded.Close, "Dismiss", size = 18.dp, room = 40.dp, tint = Theme.second) { Library.result = null }
        }
    }
}
