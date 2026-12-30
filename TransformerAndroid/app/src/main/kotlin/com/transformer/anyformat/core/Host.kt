package com.transformer.anyformat.core

import java.util.concurrent.atomic.AtomicIntegerArray
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** What Python can ask of the app, see python/_transformer.py. */
object Host {
    const val SLOTS = 16
    val stop = AtomicIntegerArray(SLOTS)

    @JvmStatic fun progress(slot: Int, fraction: Double, text: String) = Downloader.progress.send(slot, fraction, text)
    @JvmStatic fun cancelled(slot: Int) = stop[slot and (SLOTS - 1)] != 0

    @JvmStatic fun aesCbc(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray =
        Cipher.getInstance("AES/CBC/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)); doFinal(data) }

    @JvmStatic fun js(code: String): String = Scripts.run(code)

    @JvmStatic fun ffmpeg(arguments: Array<String>): Int {
        val list = arguments.toList()
        // Songs shouldn't have to wait for a long conversion just to get a new wrapper.
        if (list.size > 7 && list[0] == "-i" && list.subList(2, 7) == listOf("-map", "0:a:0", "-vn", "-c:a", "copy") && Native.copySound(list[1], list.last())) return 0
        return Engine.runBlocking { Native.ffmpeg(listOf("ffmpeg", "-nostdin", "-hide_banner", "-y") + list) }
    }
}
