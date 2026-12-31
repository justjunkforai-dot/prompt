package com.transformer.anyformat.music

import android.app.Activity
import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import com.transformer.anyformat.core.App
import com.transformer.anyformat.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** "Play something by … in Transformer": the assistant opens this, and the music begins. */
class SearchDoor : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (intent?.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            val text = intent.getStringExtra(SearchManager.QUERY).orEmpty()
            val extras = intent.extras
            App.scope.launch {
                try { Player.play(Wishes.find(text, extras)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Player.say(e.message ?: "Nothing was found.") }
            }
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("transformer:player"), this, MainActivity::class.java))
        }
        finish()
    }
}
