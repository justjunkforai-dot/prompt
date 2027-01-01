package com.transformer.anyformat.film

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.ui.Dust
import com.transformer.anyformat.ui.Opening
import com.transformer.anyformat.ui.OpeningLayer
import com.transformer.anyformat.ui.Shock
import com.transformer.anyformat.ui.SkyLayer
import com.transformer.anyformat.ui.canCrumble
import com.transformer.anyformat.ui.hasWaves
import com.transformer.anyformat.ui.opensUp
import java.io.File

/** Pictures of the effects, one after the other, at exactly the times they'd have. Arguments: a folder, and which one. */
object Effects {
    private val colors = listOf(Color(0xFF2E7DA8), Color(0xFFB4574A), Color(0xFF7C3FA0), Color(0xFF4A8A6A), Color(0xFFC08A3A), Color(0xFF5560C8))
    @JvmStatic fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }; val what = args[1]; val (wide, high) = (args.getOrNull(2) ?: "900x560").split('x').map { it.toInt() }; val dense = args.getOrNull(3)?.toFloat() ?: 1f
        val rows = mutableStateListOf(0, 1, 2, 3, 4, 5)
        if (what.startsWith("open")) { Opening.isOver = false; Opening.hasSign = what == "open-sign" }
        val scene = ImageComposeScene(wide, high, Density(dense)) {
            Box(Modifier.fillMaxSize().background(Color(0xFF09090B))) {
                Box(Modifier.fillMaxSize().hasWaves().opensUp()) {
                    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(10.dp)) {
                        Text("Good evening", color = Color.White, fontSize = 30.sp)
                        for (n in rows) Row(Modifier.fillMaxWidth().canCrumble(n).background(Color.White.copy(0.07f), RoundedCornerShape(14.dp)).padding(10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Spacer(Modifier.size(48.dp).background(Brush.linearGradient(listOf(colors[n], colors[(n + 1) % 6])), RoundedCornerShape(8.dp)))
                            Column { Text("Song number ${n + 1}", color = Color.White, fontSize = 17.sp); Spacer(Modifier.height(2.dp)); Text("Somebody who sings", color = Color.White.copy(0.6f), fontSize = 14.sp) }
                        }
                    }
                }
                SkyLayer()
                OpeningLayer()
            }
        }
        var time = 0L
        fun picture() = scene.render(time).also { time += 1_000_000_000L / 60 }
        repeat(3) { picture() }
        when (what) {
            "wave" -> Shock.from(Offset(wide / 2f, high * 0.45f), Color(0xFF3FA9FF))
            "dust" -> { Dust.away(listOf(1, 2)) { rows.remove(1); rows.remove(2) }; repeat(4) { scene.render(time); Thread.sleep(15) } }
        }
        for (n in 0 until 84) { if (what == "dust" && n < 24) Thread.sleep(14); val image = picture(); File(out, "%03d.png".format(n)).writeBytes(image.encodeToData()!!.bytes) }
        scene.close()
        kotlin.system.exitProcess(0)
    }
}
