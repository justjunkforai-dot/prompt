package com.transformer.anyformat.music

import com.transformer.anyformat.core.App
import java.net.NetworkInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Asks the PC about its connection. */
internal object Connection {
    /** Looks every few seconds, because Java isn't told. A cable that's in counts; whether there's internet behind it shows when somebody asks for something. */
    fun watch(network: (Boolean, Boolean) -> Unit) {
        App.scope.launch {
            var last: Boolean? = null
            while (true) {
                val now = withContext(Dispatchers.IO) { runCatching { NetworkInterface.networkInterfaces().anyMatch { it.isUp && !it.isLoopback && !it.isVirtual && it.interfaceAddresses.any { a -> !a.address.isLinkLocalAddress } } }.getOrDefault(true) }
                if (now != last) { network(now, false); last = now }
                delay(4000)
            }
        }
    }
}
