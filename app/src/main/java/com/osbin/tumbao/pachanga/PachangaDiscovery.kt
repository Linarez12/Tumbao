package com.osbin.tumbao.pachanga

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Una Pachanga encontrada en la misma red. */
data class NearbyPachanga(val host: String, val link: String)

/**
 * Como la Jam de Spotify: quien esté en el mismo Wi-Fi ve "Únete a la Pachanga de …" sin escanear nada.
 * Usa mDNS/DNS-SD (NsdManager), que funciona sólo dentro de la red local.
 */
object PachangaDiscovery {
    private const val TYPE = "_tumbao-pachanga._tcp."
    private var nsd: NsdManager? = null
    private var regListener: NsdManager.RegistrationListener? = null
    private var discListener: NsdManager.DiscoveryListener? = null
    private val _nearby = MutableStateFlow<List<NearbyPachanga>>(emptyList())
    val nearby: StateFlow<List<NearbyPachanga>> = _nearby

    private fun mgr(ctx: Context) = nsd ?: (ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager).also { nsd = it }

    fun advertise(ctx: Context, port: Int, pin: String, host: String) {
        stopAdvertising()
        val info = NsdServiceInfo().apply {
            serviceName = "Pachanga de ${host.take(40)}"
            serviceType = TYPE
            this.port = port
            setAttribute("pin", pin)
            setAttribute("host", host.take(40))
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) {}
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        runCatching { mgr(ctx).registerService(info, NsdManager.PROTOCOL_DNS_SD, l); regListener = l }
    }

    fun stopAdvertising() { regListener?.let { runCatching { nsd?.unregisterService(it) } }; regListener = null }

    /** Empieza a buscar (lo llama la app al abrirse; se detiene sola al salir). */
    fun startDiscovery(ctx: Context) {
        if (discListener != null) return
        val m = mgr(ctx)
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { discListener = null }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) {
                _nearby.value = _nearby.value.filterNot { it.host == i.serviceName.removePrefix("Pachanga de ") }
            }
            @Suppress("DEPRECATION")
            override fun onServiceFound(i: NsdServiceInfo) {
                if (Pachanga.server.value != null) return // soy el anfitrión
                runCatching {
                    m.resolveService(i, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(s: NsdServiceInfo, e: Int) {}
                        override fun onServiceResolved(s: NsdServiceInfo) {
                            val ip = (if (Build.VERSION.SDK_INT >= 34) s.hostAddresses.firstOrNull { it is java.net.Inet4Address } else s.host)?.hostAddress ?: return
                            val pin = s.attributes["pin"]?.decodeToString() ?: return
                            val host = s.attributes["host"]?.decodeToString() ?: s.serviceName.removePrefix("Pachanga de ")
                            val p = NearbyPachanga(host, "http://$ip:${s.port}/?c=$pin")
                            _nearby.value = (_nearby.value.filterNot { it.host == host } + p)
                        }
                    })
                }
            }
        }
        runCatching { m.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l); discListener = l }
    }

    fun stopDiscovery() { discListener?.let { runCatching { nsd?.stopServiceDiscovery(it) } }; discListener = null; _nearby.value = emptyList() }
}
