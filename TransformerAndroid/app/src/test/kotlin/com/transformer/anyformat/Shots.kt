package com.transformer.anyformat

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.transformer.anyformat.core.App
import com.transformer.anyformat.ui.TransformerTheme
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The app without its start: no Python, no internet. */
class QuietApp : Application() {
    override fun onCreate() { super.onCreate(); App.isTested = true; App.start(this) }
}

/** For tests that draw real screens on a computer, without a phone. Pictures land in build/shots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = QuietApp::class, qualifiers = "w412dp-h915dp-420dpi")
abstract class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** Shows something on black glass, lets [milliseconds] go by, and takes a picture of the whole screen. */
    fun shot(name: String, milliseconds: Long = 1200, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { TransformerTheme(content) }
        rule.mainClock.advanceTimeBy(milliseconds)
        picture(name)
    }
    /** Another picture of what's there. */
    fun picture(name: String) {
        val file = File(System.getProperty("shots"), "$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SHOT ${file.path}")
        Sweep.look(rule, name)
    }
}
