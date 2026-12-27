package com.osbin.tumbao.cast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.TimeUnit

/** Una TV con DLNA (UPnP MediaRenderer): dónde mandarle órdenes. */
data class DlnaRenderer(val location: String, val name: String, val avTransport: String, val rendering: String?, val manufacturer: String)

/**
 * DLNA "a mano": se pregunta a toda la red qué reproductores hay (SSDP) y se les habla con SOAP,
 * igual que las apps de películas que mandan videos a la Smart TV (Samsung, LG, Sony, Hisense…).
 */
object Dlna {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()

    private const val ST = "urn:schemas-upnp-org:device:MediaRenderer:1"

    /** Busca reproductores DLNA. Devuelve las direcciones (LOCATION) de su descripción. */
    fun search(timeoutMs: Int = 2500, iface: String? = null, group: String = "239.255.255.250", port: Int = 1900): Set<String> {
        val found = linkedSetOf<String>()
        MulticastSocket(null).use { sock ->
            sock.reuseAddress = true
            sock.bind(java.net.InetSocketAddress(0))
            sock.soTimeout = 400
            sock.timeToLive = 4
            // por el Wi-Fi (con datos móviles prendidos podría salir por la red del celular)
            iface?.let { runCatching { sock.`interface` = InetAddress.getByName(it) } }
            val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: $group:$port\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $ST\r\n\r\n").toByteArray()
            val dst = InetAddress.getByName(group)
            repeat(2) { sock.send(DatagramPacket(msg, msg.size, dst, port)) }
            val buf = ByteArray(4096)
            val end = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < end) {
                try {
                    val p = DatagramPacket(buf, buf.size); sock.receive(p)
                    val text = String(p.data, 0, p.length)
                    Regex("(?im)^location:\\s*(\\S+)").find(text)?.groupValues?.get(1)?.let { found += it.trim() }
                } catch (_: SocketTimeoutException) {
                    if (found.isEmpty()) runCatching { sock.send(DatagramPacket(msg, msg.size, dst, port)) }
                }
            }
        }
        return found
    }

    /** Lee la descripción del aparato y encuentra su AVTransport. */
    fun describe(location: String): DlnaRenderer? = runCatching {
        val xml = http.newCall(Request.Builder().url(location).build()).execute().use { it.body?.string().orEmpty() }
        val base = tag(xml, "URLBase")?.trim()?.ifBlank { null } ?: location
        val name = tag(xml, "friendlyName")?.let(::unescape) ?: return@runCatching null
        val manufacturer = tag(xml, "manufacturer")?.let(::unescape).orEmpty()
        fun control(service: String): String? {
            val block = Regex("(?s)<service>(.*?)</service>").findAll(xml).map { it.groupValues[1] }
                .firstOrNull { tag(it, "serviceType")?.contains(service) == true } ?: return null
            val c = tag(block, "controlURL")?.trim() ?: return null
            return URI(base).resolve(c).toString()
        }
        val av = control("service:AVTransport:") ?: return@runCatching null
        DlnaRenderer(location, name, av, control("service:RenderingControl:"), manufacturer)
    }.getOrNull()

    suspend fun soap(controlUrl: String, service: String, action: String, args: List<Pair<String, String>>): String = withContext(Dispatchers.IO) {
        val body = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
            append("<u:$action xmlns:u=\"$service\">")
            args.forEach { (k, v) -> append("<$k>").append(escape(v)).append("</$k>") }
            append("</u:$action></s:Body></s:Envelope>")
        }
        val req = Request.Builder().url(controlUrl)
            .header("SOAPACTION", "\"$service#$action\"")
            .post(body.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            val t = r.body?.string().orEmpty()
            if (!r.isSuccessful) error("La TV respondió ${r.code} a $action${tag(t, "errorDescription")?.let { ": $it" } ?: ""}")
            t
        }
    }

    /** Ficha de la canción que muestra la TV (título, artista, portada). */
    fun didl(item: CastItem): String {
        val dur = hms(item.durationMs)
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" xmlns:dlna=\"urn:schemas-dlna-org:metadata-1-0/\">" +
            "<item id=\"${escape(item.songId)}\" parentID=\"0\" restricted=\"1\">" +
            "<dc:title>${escape(item.title)}</dc:title><dc:creator>${escape(item.artist)}</dc:creator>" +
            "<upnp:artist>${escape(item.artist)}</upnp:artist><upnp:albumArtURI>${escape(item.artUrl)}</upnp:albumArtURI>" +
            "<upnp:class>object.item.audioItem.musicTrack</upnp:class>" +
            "<res protocolInfo=\"http-get:*:${item.mime}:DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\"" +
            (if (item.durationMs > 0) " duration=\"$dur.000\"" else "") + ">${escape(item.url)}</res>" +
            "</item></DIDL-Lite>"
    }

    fun hms(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) }
    fun parseHms(t: String?): Long? {
        val p = t?.trim()?.split(":") ?: return null
        if (p.size != 3) return null
        val h = p[0].toLongOrNull() ?: return null; val m = p[1].toLongOrNull() ?: return null; val s = p[2].toDoubleOrNull() ?: return null
        return h * 3_600_000 + m * 60_000 + (s * 1000).toLong()
    }

    fun tag(xml: String, name: String): String? =
        Regex("(?s)<(?:[A-Za-z0-9_]+:)?$name(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_]+:)?$name>").find(xml)?.groupValues?.get(1)

    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
    fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}

/** Transmitir a una TV con DLNA. */
class DlnaSink(private val r: DlnaRenderer) : CastSink {
    override val name get() = r.name
    @Volatile override var lost = false; private set
    private var current: String? = null
    private var fails = 0
    private val AV = "urn:schemas-upnp-org:service:AVTransport:1"

    private suspend fun call(action: String, vararg args: Pair<String, String>): String =
        try { Dlna.soap(r.avTransport, AV, action, listOf("InstanceID" to "0") + args).also { fails = 0 } }
        catch (e: Exception) { if (++fails >= 6) lost = true; throw e }

    override suspend fun load(item: CastItem) {
        runCatching { call("Stop") }
        call("SetAVTransportURI", "CurrentURI" to item.url, "CurrentURIMetaData" to Dlna.didl(item))
        current = item.songId
        call("Play", "Speed" to "1")
    }
    override suspend fun play() { call("Play", "Speed" to "1") }
    override suspend fun pause() { call("Pause") }
    override suspend fun seek(ms: Long) { call("Seek", "Unit" to "REL_TIME", "Target" to Dlna.hms(ms)) }
    override suspend fun stop() { runCatching { call("Stop") }; current = null }

    override suspend fun status(): SinkStatus? {
        val t = runCatching { call("GetTransportInfo") }.getOrNull() ?: return null
        val state = Dlna.tag(t, "CurrentTransportState")?.trim().orEmpty()
        val p = runCatching { call("GetPositionInfo") }.getOrNull()
        val pos = Dlna.parseHms(p?.let { Dlna.tag(it, "RelTime") }) ?: 0
        return SinkStatus(current, pos, state == "PLAYING", state == "TRANSITIONING", state == "STOPPED" && pos == 0L && current != null)
    }
}
