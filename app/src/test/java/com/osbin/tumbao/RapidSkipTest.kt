package com.osbin.tumbao

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.osbin.tumbao.data.SharedFlights
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Simula lo que hace ExoPlayer cuando el usuario cambia de canción rápido:
 * la carga vieja se cancela (se interrumpe su hilo) y enseguida se vuelve a pedir la misma canción.
 * Usa la caché real de Media3, que bloquea cada canción mientras se descarga.
 */
@UnstableApi
class RapidSkipTest {
    private lateinit var dir: File
    private lateinit var song: File
    private lateinit var cache: SimpleCache
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before fun setUp() {
        dir = kotlin.io.path.createTempDirectory("tumbao-cache").toFile()
        song = File.createTempFile("song", ".bin").apply { writeBytes(ByteArray(64 * 1024) { it.toByte() }) }
        @Suppress("DEPRECATION")
        cache = SimpleCache(dir, NoOpCacheEvictor())
    }
    @After fun tearDown() { cache.release(); dir.deleteRecursively(); song.delete() }

    private fun source(resolve: (String) -> Unit) = CacheDataSource.Factory().setCache(cache)
        .setUpstreamDataSourceFactory(ResolvingDataSource.Factory(FileDataSource.Factory()) { spec ->
            if (spec.uri.scheme != "tumbao") return@Factory spec
            resolve(spec.uri.lastPathSegment!!)
            spec.withUri(Uri.fromFile(song))
        }).createDataSource()

    private fun spec(id: String) = DataSpec.Builder().setUri(Uri.parse("tumbao://song/$id")).setKey(id).build()

    /** Abre y lee 1 KB en otro hilo; devuelve el hilo y dónde queda el resultado. */
    private fun openIn(ds: androidx.media3.datasource.DataSource, id: String, out: Array<Any?>): Thread =
        Thread {
            out[0] = try { ds.open(spec(id)); ds.read(ByteArray(1024), 0, 1024); "ok" } catch (e: Throwable) { e } finally { runCatching { ds.close() } }
        }.apply { start() }

    @Test fun yt_dlp_falla_y_newpipe_trabado_ya_no_espera_para_siempre() {
        // Lo que pasaba: yt-dlp fallaba al toque (choque con la búsqueda abandonada) y NewPipe no contestaba.
        // Antes se esperaba a NewPipe sin límite; ahora hay tope y sale un error para que ExoPlayer reintente.
        val flights = SharedFlights<Unit>(scope, timeoutMs = 1_200, graceMs = 300)
        val res: (String) -> Unit = { id -> flights.getBlocking(id) {
            val np = kotlinx.coroutines.CompletableDeferred<Unit>()           // NewPipe: nunca contesta
            runCatching { throw IllegalStateException("yt-dlp: Process ID already exists") } // falla y se anota, como en race()
            np.await()
        } }
        val b = arrayOfNulls<Any>(1)
        val t = openIn(source(res), "X", b); t.join(4000)
        assertFalse("Se quedó cargando para siempre", t.isAlive)
        assertTrue("${b[0]}", b[0] is IOException)
        Thread.sleep(300)
        assertEquals("La búsqueda trabada se corta sola", 0, flights.running)
    }

    @Test fun ahora_la_cancion_vuelve_a_cargar() {
        val flights = SharedFlights<Unit>(scope, timeoutMs = 10_000, graceMs = 5_000)
        val runs = AtomicInteger()
        val newResolve: (String) -> Unit = { id -> flights.getBlocking(id) { runs.incrementAndGet(); delay(1500) } }
        val a = arrayOfNulls<Any>(1); val b = arrayOfNulls<Any>(1)
        val start = System.currentTimeMillis()
        val t1 = openIn(source(newResolve), "X", a)
        Thread.sleep(300)
        t1.interrupt()
        t1.join(1000)
        assertFalse("La carga cancelada debe soltar la caché al instante", t1.isAlive)
        val t2 = openIn(source(newResolve), "X", b)
        t2.join(5000)
        assertEquals("ok", b[0])
        assertEquals("Una sola búsqueda compartida", 1, runs.get())
        assertTrue("Tardó ${System.currentTimeMillis() - start} ms", System.currentTimeMillis() - start < 3000)
    }

    @Test fun si_youtube_no_responde_sale_error_y_no_carga_infinita() {
        val flights = SharedFlights<Unit>(scope, timeoutMs = 1_500, graceMs = 500)
        val res: (String) -> Unit = { id -> flights.getBlocking(id) { awaitCancellation() } }
        val b = arrayOfNulls<Any>(1)
        val t = openIn(source(res), "Y", b); t.join(4000)
        assertFalse(t.isAlive)
        assertTrue("Debe ser un error de red para que ExoPlayer reintente: ${b[0]}", b[0] is IOException)
        Thread.sleep(800)
        assertEquals("La búsqueda sin nadie esperando se cancela", 0, flights.running)
    }

    @Test fun toques_rapidos_varias_canciones() {
        val flights = SharedFlights<Unit>(scope, timeoutMs = 10_000, graceMs = 300)
        val runs = AtomicInteger()
        val res: (String) -> Unit = { id -> flights.getBlocking(id) { runs.incrementAndGet(); delay(800) } }
        // 8 toques seguidos: cada carga se cancela cuando llega la siguiente
        var last: Thread? = null; val out = arrayOfNulls<Any>(1)
        for (i in 1..8) {
            last?.interrupt(); last?.join(500)
            assertFalse("Una carga cancelada se quedó colgada", last?.isAlive ?: false)
            last = openIn(source(res), "S$i", out)
            Thread.sleep(120)
        }
        last!!.join(4000)
        assertEquals("La última canción carga", "ok", out[0])
        Thread.sleep(800)
        assertEquals("Las búsquedas abandonadas se cancelan", 0, flights.running)
    }

    @Test fun error_de_la_busqueda_llega_como_error() {
        val flights = SharedFlights<String>(scope, timeoutMs = 2_000, graceMs = 100)
        val e = runCatching { flights.getBlocking("Z") { throw IllegalStateException("NewPipe: bloqueado") } }.exceptionOrNull()
        assertTrue(e is IllegalStateException)
        // y después se puede volver a intentar (no queda guardado el fallo)
        assertEquals("bien", flights.getBlocking("Z") { "bien" })
    }
}
