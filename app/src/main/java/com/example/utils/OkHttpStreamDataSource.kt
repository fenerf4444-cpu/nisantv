package com.example.utils

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpUtil
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.Collections
import java.util.Locale

/**
 * Lightweight Media3 HttpDataSource backed by OkHttpClient (zero extra media3-datasource-okhttp dependency).
 * Provides connection pooling, HTTP/2 keep-alive, cross-protocol redirects (HTTPS <-> HTTP),
 * and SmartDnsResolver (IPv4-first + encrypted DoH fallback) directly to ExoPlayer.
 */
@OptIn(UnstableApi::class)
class OkHttpStreamDataSource private constructor(
    private val callFactory: Call.Factory,
    private val userAgent: String?,
    private val defaultRequestProperties: HttpDataSource.RequestProperties?
) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

    private val requestProperties = HttpDataSource.RequestProperties()
    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var responseByteStream: InputStream? = null
    private var opened = false
    private var bytesToRead = 0L
    private var bytesRead = 0L

    class Factory(
        private val callFactory: Call.Factory
    ) : HttpDataSource.Factory {
        private val defaultRequestProperties = HttpDataSource.RequestProperties()
        private var userAgent: String? = null

        override fun setDefaultRequestProperties(
            defaultRequestProperties: Map<String, String>
        ): HttpDataSource.Factory {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties)
            return this
        }

        fun setUserAgent(userAgent: String?): Factory {
            this.userAgent = userAgent
            return this
        }

        override fun createDataSource(): HttpDataSource {
            return OkHttpStreamDataSource(
                callFactory = callFactory,
                userAgent = userAgent,
                defaultRequestProperties = defaultRequestProperties
            )
        }
    }

    override fun getUri(): Uri? {
        return response?.request?.url?.toString()?.let { Uri.parse(it) } ?: dataSpec?.uri
    }

    override fun getResponseCode(): Int {
        return response?.code ?: -1
    }

    override fun getResponseHeaders(): Map<String, List<String>> {
        return response?.headers?.toMultimap() ?: Collections.emptyMap()
    }

    override fun setRequestProperty(name: String, value: String) {
        requestProperties.set(name, value)
    }

    override fun clearRequestProperty(name: String) {
        requestProperties.remove(name)
    }

    override fun clearAllRequestProperties() {
        requestProperties.clear()
    }

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        bytesRead = 0L
        bytesToRead = 0L
        transferInitializing(dataSpec)

        val request = makeRequest(dataSpec)
        val executedResponse: Response = try {
            callFactory.newCall(request).execute()
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }

        this.response = executedResponse
        val body = executedResponse.body
        val responseCode = executedResponse.code
        val headers = executedResponse.headers.toMultimap()

        if (!executedResponse.isSuccessful) {
            val errorBody = try {
                body?.bytes() ?: ByteArray(0)
            } catch (_: IOException) {
                ByteArray(0)
            }
            closeConnectionQuietly()
            val cause = if (responseCode == 416) {
                androidx.media3.datasource.DataSourceException(
                    androidx.media3.common.PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
                )
            } else {
                null
            }
            throw HttpDataSource.InvalidResponseCodeException(
                responseCode,
                executedResponse.message,
                cause,
                headers,
                dataSpec,
                errorBody
            )
        }

        val stream = body?.byteStream()
        responseByteStream = stream

        val bytesToSkip = if (responseCode == 200 && dataSpec.position != 0L) dataSpec.position else 0L

        if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            bytesToRead = dataSpec.length
        } else {
            val contentLength = body?.contentLength() ?: C.LENGTH_UNSET.toLong()
            bytesToRead = if (contentLength != C.LENGTH_UNSET.toLong()) {
                (contentLength - bytesToSkip).coerceAtLeast(0L)
            } else {
                C.LENGTH_UNSET.toLong()
            }
        }

        opened = true
        transferStarted(dataSpec)

        if (bytesToSkip > 0L && stream != null) {
            try {
                skipFully(stream, bytesToSkip, dataSpec)
            } catch (e: IOException) {
                closeConnectionQuietly()
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    dataSpec,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }
        }

        return bytesToRead
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesToRead != C.LENGTH_UNSET.toLong()) {
            val remaining = bytesToRead - bytesRead
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            val toRead = minOf(length.toLong(), remaining).toInt()
            return readInternal(buffer, offset, toRead)
        }
        return readInternal(buffer, offset, length)
    }

    override fun close() {
        if (opened) {
            opened = false
            transferEnded()
            closeConnectionQuietly()
        } else {
            closeConnectionQuietly()
        }
        dataSpec = null
    }

    private fun readInternal(buffer: ByteArray, offset: Int, readLength: Int): Int {
        val stream = responseByteStream ?: return C.RESULT_END_OF_INPUT
        return try {
            val read = stream.read(buffer, offset, readLength)
            if (read == -1) {
                C.RESULT_END_OF_INPUT
            } else {
                bytesRead += read
                bytesTransferred(read)
                read
            }
        } catch (e: IOException) {
            val spec = dataSpec ?: throw e
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                spec,
                HttpDataSource.HttpDataSourceException.TYPE_READ
            )
        }
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long, spec: DataSpec) {
        var remaining = bytesToSkip
        val skipBuffer = ByteArray(4096)
        while (remaining > 0L) {
            if (Thread.currentThread().isInterrupted) {
                throw InterruptedIOException("Interrupted while skipping bytes")
            }
            val read = stream.read(skipBuffer, 0, minOf(remaining, skipBuffer.size.toLong()).toInt())
            if (read == -1) {
                throw HttpDataSource.HttpDataSourceException(
                    spec,
                    androidx.media3.common.PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }
            remaining -= read
            bytesTransferred(read)
        }
    }

    private fun makeRequest(dataSpec: DataSpec): Request {
        val builder = Request.Builder().url(dataSpec.uri.toString())

        val mergedHeaders = LinkedHashMap<String, String>()
        defaultRequestProperties?.snapshot?.let { mergedHeaders.putAll(it) }
        mergedHeaders.putAll(requestProperties.snapshot)
        mergedHeaders.putAll(dataSpec.httpRequestHeaders)

        val hasUa = mergedHeaders.keys.any { it.equals("user-agent", ignoreCase = true) }
        if (!hasUa && !userAgent.isNullOrBlank()) {
            builder.header("User-Agent", userAgent)
        }
        val hasAccept = mergedHeaders.keys.any { it.equals("accept", ignoreCase = true) }
        if (!hasAccept) {
            builder.header("Accept", "*/*")
        }

        val rangeHeader = HttpUtil.buildRangeRequestHeader(dataSpec.position, dataSpec.length)
        if (rangeHeader != null) {
            builder.header("Range", rangeHeader)
        }

        // Preserve explicit headers (e.g., Origin/Referer from UrlSecurityValidator)
        for ((key, value) in mergedHeaders) {
            if (key.equals("accept-encoding", ignoreCase = true)) continue
            builder.header(key, value)
        }

        val method = dataSpec.httpMethodString.uppercase(Locale.ROOT)
        val body = if (method == "POST" || method == "PUT") {
            val bytes = dataSpec.httpBody ?: ByteArray(0)
            okhttp3.RequestBody.create(null, bytes)
        } else {
            null
        }
        builder.method(method, body)
        return builder.build()
    }

    private fun closeConnectionQuietly() {
        try {
            responseByteStream?.close()
        } catch (_: IOException) {
        }
        responseByteStream = null
        try {
            response?.close()
        } catch (_: Exception) {
        }
        response = null
    }
}
