package com.osbin.tumbao.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Búsquedas que corren aparte y se comparten por clave.
 * - Quien espera desde un hilo bloqueante puede ser interrumpido al instante (cambio de canción).
 * - Dos pedidos de la misma clave comparten una sola búsqueda.
 * - Nunca se espera más de [timeoutMs].
 * - Si nadie la espera durante [graceMs], se cancela.
 */
class SharedFlights<T>(private val scope: CoroutineScope, private val timeoutMs: Long, private val graceMs: Long) {
    private class Flight<T>(val job: Deferred<T>) { val waiters = AtomicInteger(0) }
    private val flights = ConcurrentHashMap<String, Flight<T>>()

    val running: Int get() = flights.size

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getBlocking(key: String, block: suspend () -> T): T {
        var nueva: Flight<T>? = null
        val f = flights.compute(key) { _, old ->
            if (old != null && !old.job.isCompleted) old
            else Flight(scope.async(start = CoroutineStart.LAZY) {
                // la búsqueda misma también tiene tope: el reintento empieza una nueva en vez de esperar la trabada
                kotlinx.coroutines.withTimeout(timeoutMs - timeoutMs / 8) { block() }
            }).also { nueva = it }
        }!!
        // fuera de compute(): si la búsqueda termina al instante no se toca el mapa desde adentro
        nueva?.let { fl -> fl.job.invokeOnCompletion { flights.remove(key, fl) }; fl.job.start() }
        f.waiters.incrementAndGet()
        val latch = CountDownLatch(1)
        val h = f.job.invokeOnCompletion { latch.countDown() }
        try {
            val done = try { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }
                catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException("Se cambió de canción") }
            if (!done) throw IOException("YouTube tardó demasiado en responder")
            f.job.getCompletionExceptionOrNull()?.let { e ->
                if (e is kotlinx.coroutines.TimeoutCancellationException) throw IOException("YouTube tardó demasiado en responder")
                if (e is CancellationException) throw IOException("Búsqueda cancelada")
                throw (e as? Exception) ?: RuntimeException(e)
            }
            return f.job.getCompleted()
        } finally {
            h.dispose()
            if (f.waiters.decrementAndGet() == 0 && !f.job.isCompleted) scope.launch {
                delay(graceMs)
                if (f.waiters.get() == 0) f.job.cancel()
            }
        }
    }
}
