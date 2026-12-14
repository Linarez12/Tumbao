package com.osbin.tumbao.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * YouTube corta (403) o frena mucho las descargas de video pedidas de un solo jalón.
 * Esto pide el archivo por pedazos con rango (como hacen NewPipe y Mochy), así arranca rápido y no se cae.
 */
@OptIn(UnstableApi::class)
class ChunkedDataSource(private val upstream: DataSource, private val chunk: Long = 2L * 1024 * 1024) : DataSource {
    private var spec: DataSpec? = null
    private var pos = 0L          // posición absoluta en el archivo
    private var end = C.LENGTH_UNSET.toLong() // fin absoluto (exclusivo) si se sabe
    private var chunkLeft = 0L
    private var opened = false
    private var lastChunk = false

    override fun addTransferListener(l: TransferListener) = upstream.addTransferListener(l)

    private fun totalFromUrl(uri: Uri): Long? = uri.getQueryParameter("clen")?.toLongOrNull()

    private fun openChunk() {
        val s = spec!!
        val len = if (end > 0) minOf(chunk, end - pos) else chunk
        val got = upstream.open(s.buildUpon().setPosition(pos).setLength(len).build())
        chunkLeft = if (got == C.LENGTH_UNSET.toLong()) len else got
        lastChunk = got != C.LENGTH_UNSET.toLong() && got < len
        opened = true
    }

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        pos = dataSpec.position
        val total = totalFromUrl(dataSpec.uri)
        end = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> pos + dataSpec.length
            total != null -> total
            else -> C.LENGTH_UNSET.toLong()
        }
        openChunk()
        return if (end > 0) end - pos else C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (end > 0 && pos >= end) return C.RESULT_END_OF_INPUT
        if (chunkLeft <= 0) {
            upstream.close(); opened = false
            if (lastChunk) return C.RESULT_END_OF_INPUT
            openChunk()
        }
        val n = upstream.read(buffer, offset, minOf(length.toLong(), chunkLeft).toInt())
        if (n == C.RESULT_END_OF_INPUT) {
            // El servidor terminó antes: si no sabemos el tamaño, es el final del archivo
            if (end <= 0) return C.RESULT_END_OF_INPUT
            chunkLeft = 0
            return if (pos >= end) C.RESULT_END_OF_INPUT else read(buffer, offset, length)
        }
        pos += n; chunkLeft -= n
        return n
    }

    override fun getUri(): Uri? = upstream.uri
    override fun getResponseHeaders() = upstream.responseHeaders
    override fun close() { if (opened) upstream.close(); opened = false; spec = null }

    class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource() = ChunkedDataSource(upstream.createDataSource())
    }
}
