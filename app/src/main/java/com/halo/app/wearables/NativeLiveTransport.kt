package com.halo.app.wearables

import android.annotation.SuppressLint
import android.content.Context
import android.net.*
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.halo.app.R
import com.halo.app.capture.HeyCyanWifiDirectConnection
import com.halo.sdk.runtime.wearables.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.io.IOException
import java.net.*

internal data class LiveLink(val target: StreamTarget, val sockets: StreamSockets)
private data class LocalLink(val name: String, val address: Inet4Address, val prefix: Int) {
    fun connect(target: StreamTarget, stillOwned: () -> Boolean): StreamSockets {
        check(target.belongsTo(address, prefix))
        return StreamSockets(target) {
            if (!stillOwned() || NetworkInterface.getByName(name)?.inetAddresses?.toList()?.contains(address) != true)
                throw IOException("Glasses network lost")
            Socket(java.net.Proxy.NO_PROXY).apply { bind(InetSocketAddress(address, 0)) }
        }
    }
}

private fun localLinks(): List<LocalLink> = NetworkInterface.getNetworkInterfaces().toList().flatMap { iface ->
    if (!iface.isUp || iface.isLoopback) emptyList() else iface.interfaceAddresses.mapNotNull {
        val ip = it.address as? Inet4Address ?: return@mapNotNull null
        if (!ip.isSiteLocalAddress) null else LocalLink(iface.name, ip, it.networkPrefixLength.toInt())
    }
}

@SuppressLint("MissingPermission")
internal class NativeLiveTransport(private val context: Context) {
    suspend fun open(driver: NativeWearableDriver, expected: String, quality: TuneVideoProfile, allowed: () -> Boolean,
        step: (Int) -> Unit, choose: (HeyCyanWifiDirectConnection?) -> Unit,
        files: Boolean = false, play: suspend (LiveLink) -> Unit) = coroutineScope {
        fun current() = allowed() && driver.state.value.stage == NativeStage.READY
        check(current() && driver.state.value.sourceVersion == expected)
        val guard = launch {
            while (isActive) {
                if (!current()) throw IOException("Live camera session changed")
                delay(400)
            }
        }
        try {
            when (driver.family) {
                NativeFamily.EYEVUE -> {
                    val project = requireNotNull(driver.state.value.model)
                    val profile = EyeLiveProfile.from(project)
                    val target = if (files) StreamTarget.media("http://${profile.target.uri.host}:80/") else profile.target
                    step(if (files) R.string.device_files_connecting else R.string.gl_request_camera)
                    driver.withEyeVueMedia(profile.p2p, preview = !files, authorized = {
                        current() && driver.state.value.sourceVersion == expected
                    }) { ssid, actual ->
                        check(current() && project == actual)
                        suspend fun watch(sockets: StreamSockets) {
                            if (!files && profile.needsStart) withContext(Dispatchers.IO) { sockets.startEyeVideo() }
                            check(current())
                            play(LiveLink(target, sockets))
                        }
                        if (!profile.p2p) {
                            check(Build.VERSION.SDK_INT >= 29)
                            step(R.string.gl_join)
                            withEyeAp(ssid, target, ::current) { watch(it) }
                        } else {
                            step(R.string.gl_choose)
                            val direct = HeyCyanWifiDirectConnection(context, emptyFlow(),
                                { driver.deviceId.takeIf { current() } }, this@coroutineScope)
                            try {
                                choose(direct)
                                direct.prepare(driver.deviceId)
                                direct.connectDirect(driver.deviceId).getOrThrow()
                                choose(null)
                                val name = direct.selectedInterface()
                                val link = withContext(Dispatchers.IO) { localLinks().single {
                                    it.name == name && target.belongsTo(it.address, it.prefix)
                                } }
                                watch(link.connect(target) { current() && direct.selectedInterface() == name })
                            } finally { choose(null); direct.disconnect() }
                        }
                    }
                }
                NativeFamily.TUNEBUDS -> {
                    step(R.string.gl_hotspot)
                    val before = withContext(Dispatchers.IO) { localLinks().toSet() }
                    withHotspot { ssid, secret ->
                        check(current() && driver.state.value.sourceVersion == expected)
                        step(if (files) R.string.device_files_connecting else R.string.gl_request_camera)
                        suspend fun useEndpoint(url: String) {
                            val target = if (files) StreamTarget.media(url) else StreamTarget.parse(url)
                            val link = withContext(Dispatchers.IO) {
                                localLinks().single { it !in before && target.belongsTo(it.address, it.prefix) }
                            }
                            play(LiveLink(target, link.connect(target, ::current)))
                        }
                        if (files) driver.withTuneBudsMedia(ssid, secret, ::current, expected, ::useEndpoint)
                        else driver.withTuneBudsPreview(ssid, secret, ::current, expected, quality, ::useEndpoint)
                    }
                }
            }
        } finally { guard.cancel() }
    }

    @androidx.annotation.RequiresApi(29)
    private suspend fun withEyeAp(ssid: String, target: StreamTarget, allowed: () -> Boolean,
        use: suspend (StreamSockets) -> Unit) = coroutineScope {
        val manager = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
        val spec = WifiNetworkSpecifier.Builder().setSsid(ssid).setWpa2Passphrase("12345678").build()
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(spec).build()
        val available = CompletableDeferred<Network>()
        val lost = CompletableDeferred<Unit>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                if (properties.linkAddresses.any { a -> (a.address as? Inet4Address)?.let {
                        target.belongsTo(it, a.prefixLength) } == true }) available.complete(network)
            }
            override fun onUnavailable() { available.completeExceptionally(IOException("No glasses network")) }
            override fun onLost(network: Network) { lost.complete(Unit) }
        }
        manager.requestNetwork(request, callback, 50_000)
        try {
            val network = withTimeout(55_000) { available.await() }
            val monitor = launch { lost.await(); throw IOException("Camera Wi-Fi lost") }
            try {
                use(StreamSockets(target) {
                    if (lost.isCompleted || !allowed()) throw IOException("Camera Wi-Fi lost")
                    network.socketFactory.createSocket()
                })
            } finally { monitor.cancel() }
        } finally { runCatching { manager.unregisterNetworkCallback(callback) } }
    }

    @Suppress("DEPRECATION")
    private suspend fun withHotspot(use: suspend (String, String) -> Unit) = coroutineScope {
        val manager = requireNotNull(context.applicationContext.getSystemService(WifiManager::class.java))
        val opened = Channel<WifiManager.LocalOnlyHotspotReservation>(1, onUndeliveredElement = { it.close() })
        val lost = CompletableDeferred<Unit>()
        val listener = object : WifiManager.LocalOnlyHotspotCallback() {
            override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                if (!opened.trySend(reservation).isSuccess) reservation.close()
            }
            override fun onFailed(reason: Int) { opened.close(IOException("Could not start local hotspot")) }
            override fun onStopped() { lost.complete(Unit) }
        }
        try {
            manager.startLocalOnlyHotspot(listener, Handler(Looper.getMainLooper()))
            val reservation = withTimeout(25_000) { opened.receive() }
            try {
                val ssid = if (Build.VERSION.SDK_INT >= 30) reservation.softApConfiguration.ssid
                    else reservation.wifiConfiguration?.SSID
                val password = if (Build.VERSION.SDK_INT >= 30) reservation.softApConfiguration.passphrase
                    else reservation.wifiConfiguration?.preSharedKey
                val monitor = launch { lost.await(); throw IOException("Glasses hotspot stopped") }
                try { use(requireNotNull(ssid), requireNotNull(password)) }
                finally { monitor.cancel() }
            } finally { reservation.close() }
        } finally { opened.cancel() }
    }
}
