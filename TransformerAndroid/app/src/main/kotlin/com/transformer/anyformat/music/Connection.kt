package com.transformer.anyformat.music

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import com.transformer.anyformat.core.App

/** Asks the phone about its connection. */
internal object Connection {
    /** Tells whether there is one, and whether it costs money. */
    fun watch(network: (Boolean, Boolean) -> Unit) {
        val system = App.context.getSystemService(ConnectivityManager::class.java)
        var wasMobile = false
        system.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, about: NetworkCapabilities) {
                // Whether Google can be reached ("validated") isn't asked: it takes a while to find out, and some networks never let it.
                val on = about.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !about.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
                wasMobile = about.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) || !about.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                network(on, wasMobile)
            }
            override fun onLost(network: Network) = network(false, wasMobile)
        }, Handler(Looper.getMainLooper()))
        // Without any network nobody calls.
        if (system.activeNetwork == null) network(false, false)
    }
}
