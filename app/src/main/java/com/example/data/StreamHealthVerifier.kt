package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class StreamProbeReport(
    val url: String,
    val isPlayable: Boolean,
    val httpStatus: Int,
    val startupMs: Long,
    val width: Int = 0,
    val height: Int = 0,
    val bitrateBps: Long = 0L,
    val videoCodec: String = "",
    val audioCodec: String = "",
    val geoStatus: String = "UNKNOWN",
    val errorReason: String = "",
    val retryAfterMs: Long = 0L,
    val stageReached: Int = 1,
    val stageName: String = "DNS_URL",
    val dnsResolved: Boolean = true,
    val manifestValid: Boolean = false,
    val mediaPlaylistValid: Boolean = false,
    val segmentBytesRead: Int = 0
) {
    fun toPlaybackTestEntity(
        channelId: String,
        sourceId: String = "verifier",
        nowMs: Long = System.currentTimeMillis()
    ): StreamPlaybackTestEntity {
        return StreamPlaybackTestEntity(
            channelId = channelId,
            streamUrl = url,
            stageReached = stageReached,
            stageName = stageName,
            dnsResolved = dnsResolved,
            httpStatus = httpStatus,
            manifestValid = manifestValid,
            mediaPlaylistValid = mediaPlaylistValid,
            segmentBytesRead = segmentBytesRead,
            resolution = if (width > 0 && height > 0) "${width}x${height}" else "",
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            firstFrameMs = startupMs,
            bufferingCount = 0,
            succeeded = isPlayable,
            errorReason = errorReason,
            sourceId = sourceId,
            lastUpdated = nowMs,
            verificationStatus = "VERIFIED"
        )
    }
}

class StreamHealthVerifier(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .dns(com.example.utils.SmartDnsResolver)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .connectionPool(okhttp3.ConnectionPool(10, 60, TimeUnit.SECONDS))
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {

    companion object {
        private const val MAX_MANIFEST_BYTES = 262_144 // 256 KB cap for low-bandwidth probing
        private const val SEGMENT_PROBE_BYTES = 32_767 // 32 KB first-segment peek
        private const val STREAM_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AtlasIPTV/4.0"

        fun createFastPrefetchVerifier(): StreamHealthVerifier {
            val fastClient = OkHttpClient.Builder()
                .dns(com.example.utils.SmartDnsResolver)
                .connectTimeout(1600, TimeUnit.MILLISECONDS)
                .readTimeout(2400, TimeUnit.MILLISECONDS)
                .callTimeout(3400, TimeUnit.MILLISECONDS)
                .connectionPool(okhttp3.ConnectionPool(10, 60, TimeUnit.SECONDS))
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
            return StreamHealthVerifier(fastClient)
        }
    }

    suspend fun verifyAndBuildHealth(
        url: String,
        channelId: String,
        sourceName: String,
        existing: StreamHealthEntity? = null,
        sourceReliability: Float = 0.75f,
        nowMs: Long = System.currentTimeMillis(),
        deviceProfile: com.example.utils.DeviceProfileData? = null,
        sourceId: String = "verifier"
    ): StreamHealthEntity = withContext(Dispatchers.IO) {
        val report = probeStream(url)
        buildHealthFromReport(
            report = report,
            channelId = channelId,
            sourceName = sourceName,
            existing = existing,
            sourceReliability = sourceReliability,
            nowMs = nowMs,
            deviceProfile = deviceProfile,
            sourceId = sourceId
        )
    }

    fun buildHealthFromReport(
        report: StreamProbeReport,
        channelId: String,
        sourceName: String,
        existing: StreamHealthEntity? = null,
        sourceReliability: Float = 0.75f,
        nowMs: Long = System.currentTimeMillis(),
        deviceProfile: com.example.utils.DeviceProfileData? = null,
        sourceId: String = "verifier"
    ): StreamHealthEntity {
        val url = report.url
        if (report.isPlayable) {
            com.example.utils.SmartHostHealthTracker.recordSuccess(url, report.startupMs, nowMs)
        } else if (!report.dnsResolved || report.httpStatus in listOf(500, 502, 503, 504) || report.httpStatus == 0) {
            com.example.utils.SmartHostHealthTracker.recordFailure(url, isHardFailure = true, nowMs = nowMs)
        }
        val newSuccess = (existing?.successCount ?: 0) + if (report.isPlayable) 1 else 0
        val newFailure = (existing?.failureCount ?: 0) + if (report.isPlayable) 0 else 1
        val newConsecutive = if (report.isPlayable) 0 else (existing?.consecutiveFailures ?: 0) + 1
        val newLastSuccess = if (report.isPlayable) nowMs else (existing?.lastSuccessAt ?: 0L)
        val circuitUntil = if (report.isPlayable) {
            0L
        } else {
            nowMs + maxOf(StreamQualityScorer.computeNextBackoffMs(newConsecutive), report.retryAfterMs)
        }
        val retryAfterUntil = if (!report.isPlayable && report.retryAfterMs > 0L) {
            nowMs + report.retryAfterMs
        } else {
            0L
        }

        val resolvedWidth = if (report.width > 0) report.width else (existing?.width ?: 0)
        val resolvedHeight = if (report.height > 0) report.height else (existing?.height ?: 0)
        val resolvedRes = if (resolvedWidth > 0 && resolvedHeight > 0) "${resolvedWidth}x${resolvedHeight}" else (existing?.resolution ?: "")
        val totalAttempts = (newSuccess + newFailure).coerceAtLeast(1)
        val uptime = newSuccess.toFloat() / totalAttempts.toFloat()
        val compatScore = if (deviceProfile != null && report.videoCodec.isNotBlank()) {
            when {
                !deviceProfile.supportsCodecTag(report.videoCodec) -> 20f
                deviceProfile.isHardwareAccelerated(report.videoCodec) -> 100f
                else -> 75f
            }
        } else {
            100f
        }

        val draft = StreamHealthEntity(
            url = url,
            channelId = channelId,
            sourceName = existing?.sourceName?.takeIf { it.isNotBlank() } ?: sourceName,
            lastCheckedAt = nowMs,
            lastSuccessAt = newLastSuccess,
            successCount = newSuccess,
            failureCount = newFailure,
            consecutiveFailures = newConsecutive,
            lastHttpStatus = report.httpStatus,
            firstFrameTimeMs = if (report.isPlayable && report.startupMs > 0) report.startupMs else (existing?.firstFrameTimeMs ?: 0L),
            avgBufferingMs = existing?.avgBufferingMs ?: 0L,
            videoCodec = report.videoCodec.ifBlank { existing?.videoCodec ?: "" },
            audioCodec = report.audioCodec.ifBlank { existing?.audioCodec ?: "" },
            resolution = resolvedRes,
            width = resolvedWidth,
            height = resolvedHeight,
            bitrateBps = if (report.bitrateBps > 0) report.bitrateBps else (existing?.bitrateBps ?: 0L),
            sourceReliability = sourceReliability,
            geoStatus = report.geoStatus,
            qualityScore = 0f,
            circuitOpenUntil = circuitUntil,
            lastErrorReason = report.errorReason,
            retryAfterUntil = retryAfterUntil,
            uptimeRatio = uptime,
            deviceCompatibilityScore = compatScore,
            lastUpdated = nowMs,
            sourceId = sourceId,
            verificationStatus = "VERIFIED"
        )
        val scored = draft.copy(qualityScore = StreamQualityScorer.computeScore(draft, url, nowMs, deviceProfile))
        return scored.copy(healthState = StreamQualityScorer.classifyHealthState(scored, nowMs))
    }

    fun probeStream(url: String): StreamProbeReport {
        if (!UrlSecurityValidator.isSafeStreamUrl(url)) {
            return StreamProbeReport(url, isPlayable = false, httpStatus = 0, startupMs = 0L, errorReason = "Güvensiz/desteklenmeyen URL")
        }

        val startNs = System.nanoTime()
        try {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", STREAM_UA)
            UrlSecurityValidator.resolveStreamHeaders(url).forEach { (k, v) ->
                reqBuilder.header(k, v)
            }
            val request = reqBuilder.get().build()

            client.newCall(request).execute().use { response ->
                val status = response.code
                val finalUrl = response.request.url.toString()
                if (!response.isSuccessful && status != 206) {
                    val geo = if (status == 403 || status == 451) "GEO_BLOCKED" else "UNKNOWN"
                    val retryMs = parseRetryAfterMs(response.header("Retry-After"))
                    return StreamProbeReport(
                        url = url,
                        isPlayable = false,
                        httpStatus = status,
                        startupMs = elapsedMs(startNs),
                        geoStatus = geo,
                        errorReason = "HTTP $status",
                        retryAfterMs = retryMs,
                        stageReached = 2,
                        stageName = "HTTP_CONNECT",
                        dnsResolved = true
                    )
                }

                val contentType = response.header("Content-Type")?.lowercase(Locale.ROOT) ?: ""
                val isDirectMedia = finalUrl.lowercase(Locale.ROOT).let {
                    it.endsWith(".mp4") || it.endsWith(".mp3") || it.endsWith(".aac")
                } || contentType.startsWith("video/") || contentType.startsWith("audio/")

                if (isDirectMedia && !contentType.contains("mpegurl") && !contentType.contains("dash+xml")) {
                    val peek = readBoundedBytes(response.body?.byteStream(), 2048)
                    val validBytes = peek.isNotEmpty()
                    return StreamProbeReport(
                        url = url,
                        isPlayable = validBytes,
                        httpStatus = status,
                        startupMs = elapsedMs(startNs),
                        geoStatus = if (validBytes) "ACCESSIBLE" else "UNKNOWN",
                        errorReason = if (validBytes) "" else "Boş medya akışı",
                        stageReached = 5,
                        stageName = "SEGMENT_BYTES",
                        dnsResolved = true,
                        manifestValid = validBytes,
                        mediaPlaylistValid = validBytes,
                        segmentBytesRead = peek.size
                    )
                }

                val manifestBytes = readBoundedBytes(response.body?.byteStream(), MAX_MANIFEST_BYTES)
                val manifestText = manifestBytes.toString(Charsets.UTF_8)
                val isDash = finalUrl.substringBefore('?').endsWith(".mpd", ignoreCase = true) ||
                    contentType.contains("dash+xml") ||
                    manifestText.contains("<MPD", ignoreCase = true)

                if (isDash) {
                    if (!manifestText.contains("<MPD", ignoreCase = true)) {
                        return StreamProbeReport(url, isPlayable = false, httpStatus = status, startupMs = elapsedMs(startNs), errorReason = "Geçersiz DASH manifest", stageReached = 3, stageName = "MANIFEST_PARSE")
                    }
                    if (manifestText.contains("ContentProtection", ignoreCase = true) &&
                        !manifestText.contains("clearkey", ignoreCase = true)
                    ) {
                        return StreamProbeReport(url, isPlayable = false, httpStatus = status, startupMs = elapsedMs(startNs), errorReason = "DRM korumalı DASH yayın", stageReached = 3, stageName = "DRM_REJECTED")
                    }
                    val height = Regex("""\bheight="(\d+)"""").findAll(manifestText)
                        .mapNotNull { it.groupValues[1].toIntOrNull() }
                        .maxOrNull() ?: 0
                    val width = Regex("""\bwidth="(\d+)"""").findAll(manifestText)
                        .mapNotNull { it.groupValues[1].toIntOrNull() }
                        .maxOrNull() ?: 0
                    val bandwidth = Regex("""\bbandwidth="(\d+)"""").findAll(manifestText)
                        .mapNotNull { it.groupValues[1].toLongOrNull() }
                        .maxOrNull() ?: 0L
                    return StreamProbeReport(
                        url = url,
                        isPlayable = true,
                        httpStatus = status,
                        startupMs = elapsedMs(startNs),
                        width = width,
                        height = height,
                        bitrateBps = bandwidth,
                        geoStatus = "ACCESSIBLE",
                        stageReached = 6,
                        stageName = "CODEC_RESOLUTION_OK",
                        dnsResolved = true,
                        manifestValid = true,
                        mediaPlaylistValid = true,
                        segmentBytesRead = manifestBytes.size
                    )
                }

                if (!manifestText.contains("#EXTM3U", ignoreCase = true)) {
                    return StreamProbeReport(url, isPlayable = false, httpStatus = status, startupMs = elapsedMs(startNs), errorReason = "Geçersiz HLS manifest", stageReached = 3, stageName = "MANIFEST_PARSE")
                }
                if (UrlSecurityValidator.hasDrmManifestDirectives(manifestText)) {
                    return StreamProbeReport(url, isPlayable = false, httpStatus = status, startupMs = elapsedMs(startNs), errorReason = "DRM korumalı yayın", stageReached = 3, stageName = "DRM_REJECTED")
                }

                // If Master playlist -> parse variant info and probe media playlist
                if (manifestText.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    val variant = selectBestProbeVariant(manifestText, finalUrl)
                        ?: return StreamProbeReport(url, isPlayable = false, httpStatus = status, startupMs = elapsedMs(startNs), errorReason = "Master playlist varyantı yok", stageReached = 3, stageName = "MANIFEST_PARSE", manifestValid = false)

                    val mediaResult = probeMediaPlaylistAndFirstSegment(variant.url)
                    return StreamProbeReport(
                        url = url,
                        isPlayable = mediaResult.first,
                        httpStatus = mediaResult.second,
                        startupMs = elapsedMs(startNs),
                        width = variant.width,
                        height = variant.height,
                        bitrateBps = variant.bandwidth,
                        videoCodec = variant.videoCodec,
                        audioCodec = variant.audioCodec,
                        geoStatus = if (mediaResult.first) "ACCESSIBLE" else if (mediaResult.second == 403 || mediaResult.second == 451) "GEO_BLOCKED" else "UNKNOWN",
                        errorReason = mediaResult.third,
                        stageReached = if (mediaResult.first) 6 else 4,
                        stageName = if (mediaResult.first) "CODEC_RESOLUTION_OK" else "MEDIA_SEGMENT_PROBE",
                        dnsResolved = true,
                        manifestValid = true,
                        mediaPlaylistValid = mediaResult.first,
                        segmentBytesRead = if (mediaResult.first) 188 else 0
                    )
                }

                // Direct Media playlist -> verify segments and probe first segment bytes
                val segmentCheck = verifyMediaPlaylistTextAndSegment(manifestText, finalUrl)
                return StreamProbeReport(
                    url = url,
                    isPlayable = segmentCheck.first,
                    httpStatus = segmentCheck.second.takeIf { it > 0 } ?: status,
                    startupMs = elapsedMs(startNs),
                    geoStatus = if (segmentCheck.first) "ACCESSIBLE" else "UNKNOWN",
                    errorReason = segmentCheck.third,
                    stageReached = if (segmentCheck.first) 6 else 5,
                    stageName = if (segmentCheck.first) "SEGMENT_BYTES_OK" else "SEGMENT_BYTES_FAIL",
                    dnsResolved = true,
                    manifestValid = true,
                    mediaPlaylistValid = segmentCheck.first,
                    segmentBytesRead = if (segmentCheck.first) 188 else 0
                )
            }
        } catch (uhe: java.net.UnknownHostException) {
            return StreamProbeReport(url, isPlayable = false, httpStatus = 0, startupMs = elapsedMs(startNs), errorReason = "Sunucu bulunamadı (DNS): ${uhe.message.orEmpty()}", stageReached = 1, stageName = "DNS_FAILED", dnsResolved = false)
        } catch (e: IOException) {
            return StreamProbeReport(url, isPlayable = false, httpStatus = 0, startupMs = elapsedMs(startNs), errorReason = e.message ?: "Ağ hatası", stageReached = 2, stageName = "IO_ERROR", dnsResolved = true)
        } catch (e: Exception) {
            return StreamProbeReport(url, isPlayable = false, httpStatus = 0, startupMs = elapsedMs(startNs), errorReason = e.message ?: "Bilinmeyen hata", stageReached = 1, stageName = "PROBE_ERROR")
        }
    }

    private fun parseRetryAfterMs(headerValue: String?): Long {
        val seconds = headerValue?.trim()?.toLongOrNull() ?: return 0L
        return (seconds.coerceIn(5L, 900L)) * 1000L
    }

    private data class VariantInfo(
        val url: String,
        val bandwidth: Long,
        val width: Int,
        val height: Int,
        val videoCodec: String,
        val audioCodec: String
    )

    private fun selectBestProbeVariant(masterText: String, baseUrl: String): VariantInfo? {
        val lines = masterText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val variants = mutableListOf<VariantInfo>()
        var pendingInf: String? = null

        for (line in lines) {
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                pendingInf = line
            } else if (!line.startsWith("#") && pendingInf != null) {
                val resolved = resolveUrl(baseUrl, line)
                val bw = Regex("BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE).find(pendingInf)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val resMatch = Regex("RESOLUTION=(\\d+)x(\\d+)", RegexOption.IGNORE_CASE).find(pendingInf)
                val w = resMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val h = resMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
                val codecs = Regex("CODECS=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(pendingInf)?.groupValues?.get(1) ?: ""
                val codecParts = codecs.split(",").map { it.trim() }
                val vCodec = codecParts.firstOrNull { it.startsWith("avc") || it.startsWith("hev") || it.startsWith("hvc") || it.startsWith("vp") || it.startsWith("av01") } ?: codecParts.firstOrNull().orEmpty()
                val aCodec = codecParts.firstOrNull { it.startsWith("mp4a") || it.startsWith("ac-") || it.startsWith("ec-") || it.startsWith("opus") } ?: ""

                variants.add(VariantInfo(resolved, bw, w, h, vCodec, aCodec))
                pendingInf = null
            }
        }
        // Prefer highest variant <= 1080p matching ExoPlayer's track selector cap
        return variants
            .filter { it.height in 1..1080 }
            .maxByOrNull { it.height * 1_000_000L + it.bandwidth }
            ?: variants.maxByOrNull { it.height * 1_000_000L + it.bandwidth }
    }

    private fun probeMediaPlaylistAndFirstSegment(mediaUrl: String): Triple<Boolean, Int, String> {
        if (!UrlSecurityValidator.isSafeStreamUrl(mediaUrl)) {
            return Triple(false, 0, "Güvensiz varyant URL")
        }
        val req = Request.Builder()
            .url(mediaUrl)
            .header("User-Agent", STREAM_UA)
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return Triple(false, resp.code, "Medya playlist HTTP ${resp.code}")
            val text = readBoundedBytes(resp.body?.byteStream(), MAX_MANIFEST_BYTES).toString(Charsets.UTF_8)
            val finalMediaUrl = resp.request.url.toString()
            return verifyMediaPlaylistTextAndSegment(text, finalMediaUrl)
        }
    }

    private fun verifyMediaPlaylistTextAndSegment(mediaText: String, baseUrl: String): Triple<Boolean, Int, String> {
        if (!mediaText.contains("#EXTM3U", ignoreCase = true) || !mediaText.contains("#EXTINF", ignoreCase = true)) {
            return Triple(false, 200, "HLS segmenti bulunamadı")
        }
        if (UrlSecurityValidator.hasDrmManifestDirectives(mediaText)) {
            return Triple(false, 200, "DRM korumalı medya playlist")
        }

        val mapRel = Regex("""#EXT-X-MAP:[^\n]*URI="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(mediaText)?.groupValues?.get(1)
        val segmentLines = mediaText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

        if (segmentLines.isEmpty()) {
            return Triple(false, 200, "Segment URI eksik")
        }

        val firstSeg = segmentLines.first()
        val liveEdgeSeg = if (segmentLines.size >= 2) segmentLines[(segmentLines.size - 2).coerceAtLeast(0)] else null
        val toProbe = listOfNotNull(mapRel, firstSeg, liveEdgeSeg).distinct()

        var lastCode = 200
        for (rel in toProbe) {
            val segmentUrl = resolveUrl(baseUrl, rel)
            if (!UrlSecurityValidator.isSafeStreamUrl(segmentUrl)) {
                return Triple(false, 0, "Güvensiz segment URL")
            }

            val segReq = Request.Builder()
                .url(segmentUrl)
                .header("User-Agent", STREAM_UA)
                .header("Range", "bytes=0-$SEGMENT_PROBE_BYTES")
                .get()
                .build()

            client.newCall(segReq).execute().use { segResp ->
                lastCode = segResp.code
                if (!segResp.isSuccessful && segResp.code != 206) {
                    return Triple(false, segResp.code, "Segment HTTP ${segResp.code}")
                }
                val bytes = readBoundedBytes(segResp.body?.byteStream(), SEGMENT_PROBE_BYTES)
                if (bytes.isEmpty()) {
                    return Triple(false, segResp.code, "Boş medya segmenti")
                }
                if (!looksLikeVideoOrAudioSegment(bytes)) {
                    return Triple(false, segResp.code, "Geçersiz medya segment içeriği")
                }
            }
        }
        return Triple(true, lastCode, "")
    }

    private fun looksLikeVideoOrAudioSegment(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        // MPEG-TS sync byte 0x47
        if (bytes[0] == 0x47.toByte()) return true
        // fMP4 box signatures (ftyp, styp, moof, sidx)
        val asciiHead = String(bytes, 4.coerceAtMost(bytes.size - 1), (bytes.size - 4).coerceAtMost(8), Charsets.US_ASCII)
        if (asciiHead.contains("ftyp") || asciiHead.contains("styp") || asciiHead.contains("moof") || asciiHead.contains("sidx")) {
            return true
        }
        // ID3 / ADTS AAC header or generic non-HTML binary media payload
        if ((bytes[0] == 0x49.toByte() && bytes[1] == 0x44.toByte() && bytes[2] == 0x33.toByte()) ||
            (bytes[0] == 0xFF.toByte() && (bytes[1].toInt() and 0xF0) == 0xF0)
        ) {
            return true
        }
        val textPreview = String(bytes, 0, bytes.size.coerceAtMost(64), Charsets.UTF_8).lowercase(Locale.ROOT)
        return !textPreview.contains("<html") && !textPreview.contains("<!doctype")
    }

    private fun resolveUrl(baseUrl: String, relative: String): String {
        if (relative.startsWith("http://", ignoreCase = true) || relative.startsWith("https://", ignoreCase = true)) {
            return relative
        }
        return try {
            val base = java.net.URI(baseUrl)
            base.resolve(relative).toString()
        } catch (_: Exception) {
            val prefix = baseUrl.substringBeforeLast('/', baseUrl)
            val cleanRel = relative.trimStart('/')
            "$prefix/$cleanRel"
        }
    }

    private fun readBoundedBytes(stream: java.io.InputStream?, limit: Int): ByteArray {
        if (stream == null) return ByteArray(0)
        val buffer = ByteArray(4096)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < limit) {
            val read = stream.read(buffer, 0, minOf(buffer.size, limit - total))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun elapsedMs(startNs: Long): Long {
        return ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
    }
}
