package com.transformer.anyformat.ui

import android.app.Activity
import com.transformer.anyformat.pc.Desk

/** Asks Windows whether it's the owner who sits here: face, finger, PIN or password. */
object Owner {
    /** Tests have no finger. */
    internal var stub: (() -> String?)? = null
    /** Nothing when it's the owner, otherwise what to say, which is "" when they changed their mind. */
    suspend fun prove(activity: Activity): String? { stub?.let { return it() }; return Desk.prove("Opens your private folder.") }
}
