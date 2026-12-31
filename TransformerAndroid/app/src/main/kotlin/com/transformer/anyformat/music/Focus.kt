package com.transformer.anyformat.music

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.transformer.anyformat.core.App

/** The real one. */
object Focus : Stage {
    override var listener: Stage.Listener? = null
    override var isWaiting = false; private set
    private var isMine = false
    private var listens = false
    private val manager by lazy { App.context.getSystemService(AudioManager::class.java) }
    private val lock by lazy { App.context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "transformer:loading").apply { setReferenceCounted(false) } }
    private val attributes by lazy { AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build() }
    private val request by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes).setAcceptsDelayedFocusGain(true).setOnAudioFocusChangeListener(::changed, Handler(Looper.getMainLooper())).build()
    }

    override fun take(): Boolean {
        listen()
        if (isMine) return true
        val answer = manager.requestAudioFocus(request)
        isMine = answer == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        isWaiting = answer == AudioManager.AUDIOFOCUS_REQUEST_DELAYED
        return isMine
    }
    /** For something short and quiet that only the system needs to know about, there's no call: Android turns the music down by itself. */
    private fun changed(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> { isMine = true; isWaiting = false; listener?.interruptionEnded() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { isMine = false; listener?.interrupted() }
            AudioManager.AUDIOFOCUS_LOSS -> { leave(); listener?.lost("another app") }
        }
    }
    override fun leave() { if (isMine || isWaiting) manager.abandonAudioFocusRequest(request); isMine = false; isWaiting = false }

    /** Nobody wants the speaker to go on. */
    private fun listen() {
        if (listens) return
        listens = true
        ContextCompat.registerReceiver(App.context, object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) { listener?.lost("headphones") } }, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    @Suppress("WakelockTimeout") override fun stayAwake(on: Boolean) { runCatching { if (on) lock.acquire(60_000) else if (lock.isHeld) lock.release() } }
}
