package com.transformer.anyformat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.transformer.anyformat.music.Mix
import com.transformer.anyformat.music.Tune

/** STUB (helper E), from Covers.swift: covers from the internet, from files and from the store next to downloads. */
object Covers {
    /** Only if it's in memory at this size (in pixels) or bigger. */
    fun ready(tune: Tune, size: Int): ImageBitmap? = null
    /** Any size that's in memory, to begin with. */
    fun rough(tune: Tune): ImageBitmap? = null
    suspend fun load(tune: Tune, size: Int): ImageBitmap? = null
    /** Puts it next to the song, for when there's no internet. */
    suspend fun keep(tune: Tune) {}
}
/** Fills its [modifier]'s size. [before] is shown until this one is there. */
@Composable fun CoverView(tune: Tune, modifier: Modifier = Modifier, radius: Dp = 10.dp, before: Tune? = null) = Box(modifier.clip(RoundedCornerShape(radius)).background(Color(0xFF2A2C31)))
@Composable fun MixCover(mix: Mix, modifier: Modifier = Modifier, radius: Dp = 14.dp) = Box(modifier.clip(RoundedCornerShape(radius)).background(Color(0xFF2A2C31)))
@Composable fun PlaylistCover(tunes: List<Tune>, modifier: Modifier = Modifier, radius: Dp = 10.dp) = Box(modifier.clip(RoundedCornerShape(radius)).background(Color(0xFF2A2C31)))
