package com.example.utils

import androidx.media3.common.PlaybackException
import com.example.data.StreamHealthEntity
import com.example.data.StreamQualityScorer

enum class FailoverErrorClass {
    TRANSIENT_NETWORK,
    DECODER_RECOVERABLE,
    PERMANENT_SOURCE
}

sealed interface FailoverDecision {
    data class RetryTransient(val delayMs: Long, val attempt: Int) : FailoverDecision
    data class RecoverDecoder(val delayMs: Long) : FailoverDecision
    data class SwitchToSource(val nextIndex: Int, val nextUrl: String) : FailoverDecision
    data class Exhausted(val reason: String) : FailoverDecision
}

class SmartFailoverPolicy(
    private val maxTransientRetriesPerSource: Int = 2
) {
    private val transientAttempts = mutableMapOf<String, Int>()
    private val failedInSession = mutableSetOf<Int>()
    private var decoderRecoveryUsed = false

    fun resetForNewChannel() {
        transientAttempts.clear()
        failedInSession.clear()
        decoderRecoveryUsed = false
    }

    /**
     * Picks the best starting source index upfront using pre-checked Room stream_health records,
     * skipping dead/inactive links before playback even begins.
     */
    fun selectBestInitialIndex(
        streamUrls: List<String>,
        healthByUrl: Map<String, StreamHealthEntity> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        return StreamQualityScorer.selectBestActiveUrlIndex(streamUrls, healthByUrl, nowMs)
    }

    fun classifyPlaybackErrorCode(
        errorCode: Int,
        httpStatus: Int = 0,
        isUnknownHost: Boolean = false,
        isCleartextError: Boolean = false,
        isResourceReclaimed: Boolean = false
    ): FailoverErrorClass {
        if (isUnknownHost || isCleartextError) {
            return FailoverErrorClass.PERMANENT_SOURCE
        }
        if (httpStatus == 400 || httpStatus == 401 || httpStatus == 403 || httpStatus == 404 || httpStatus == 407 ||
            httpStatus == 410 || httpStatus == 429 || httpStatus == 451 ||
            httpStatus == 500 || httpStatus == 502 || httpStatus == 503 || httpStatus == 504
        ) {
            return FailoverErrorClass.PERMANENT_SOURCE
        }
        if (isResourceReclaimed || errorCode == ERROR_CODE_DECODING_RESOURCES_RECLAIMED) {
            return FailoverErrorClass.DECODER_RECOVERABLE
        }
        return when (errorCode) {
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED -> FailoverErrorClass.DECODER_RECOVERABLE

            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> FailoverErrorClass.TRANSIENT_NETWORK

            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DRM_UNSPECIFIED,
            PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED -> FailoverErrorClass.PERMANENT_SOURCE

            else -> FailoverErrorClass.PERMANENT_SOURCE
        }
    }

    fun decideNextAction(
        errorClass: FailoverErrorClass,
        currentIndex: Int,
        streamUrls: List<String>,
        healthByUrl: Map<String, StreamHealthEntity> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
        isResourceReclaimed: Boolean = false
    ): FailoverDecision {
        val currentUrl = streamUrls.getOrNull(currentIndex) ?: ""

        if (errorClass == FailoverErrorClass.DECODER_RECOVERABLE && !decoderRecoveryUsed) {
            decoderRecoveryUsed = true
            return FailoverDecision.RecoverDecoder(delayMs = if (isResourceReclaimed) 350L else 200L)
        }

        // If a pre-checked healthy alternative URL is waiting, skip slow retries and switch immediately (<1s failover)
        val hasPreCheckedHealthyAlternative = streamUrls.indices.any { idx ->
            idx != currentIndex &&
                !failedInSession.contains(idx) &&
                healthByUrl[streamUrls[idx]]?.let {
                    it.successCount > 0 && !StreamQualityScorer.isKnownInactive(it, nowMs)
                } == true
        }

        if (errorClass == FailoverErrorClass.TRANSIENT_NETWORK && currentUrl.isNotBlank() && !hasPreCheckedHealthyAlternative) {
            val count = (transientAttempts[currentUrl] ?: 0) + 1
            transientAttempts[currentUrl] = count
            if (count <= maxTransientRetriesPerSource) {
                val backoffMs = (200L * (1 shl (count - 1))).coerceAtMost(900L)
                return FailoverDecision.RetryTransient(delayMs = backoffMs, attempt = count)
            }
        }

        // Permanent failure, pre-checked healthy backup available, or transient retries exhausted -> switch immediately
        failedInSession.add(currentIndex)
        decoderRecoveryUsed = false

        val nextIdx = findNextCandidateIndex(streamUrls, healthByUrl, nowMs)
        return if (nextIdx != null) {
            FailoverDecision.SwitchToSource(nextIdx, streamUrls[nextIdx])
        } else {
            FailoverDecision.Exhausted("Tüm yayın kaynakları denendi ancak bağlantı kurulamadı")
        }
    }

    fun markStallAndAdvance(
        currentIndex: Int,
        streamUrls: List<String>,
        healthByUrl: Map<String, StreamHealthEntity> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): FailoverDecision {
        failedInSession.add(currentIndex)
        val nextIdx = findNextCandidateIndex(streamUrls, healthByUrl, nowMs)
        return if (nextIdx != null) {
            FailoverDecision.SwitchToSource(nextIdx, streamUrls[nextIdx])
        } else {
            FailoverDecision.Exhausted("Yayın yanıt vermiyor veya donuyor")
        }
    }

    private fun findNextCandidateIndex(
        streamUrls: List<String>,
        healthByUrl: Map<String, StreamHealthEntity>,
        nowMs: Long
    ): Int? {
        // First pass: non-failed & non-inactive candidates sorted by score
        val activeCandidate = streamUrls.indices
            .filter { !failedInSession.contains(it) && !StreamQualityScorer.isKnownInactive(healthByUrl[streamUrls[it]], nowMs) }
            .maxByOrNull { idx ->
                val url = streamUrls[idx]
                val h = healthByUrl[url]
                val verifiedBoost = if (h != null && h.successCount > 0) 20f else 0f
                (h?.qualityScore ?: StreamQualityScorer.computeScore(h, url, nowMs)) + verifiedBoost
            }
        if (activeCandidate != null) return activeCandidate

        // Second pass: any non-failed candidate even if previously marked inactive (last resort)
        for (i in streamUrls.indices) {
            if (!failedInSession.contains(i)) {
                return i
            }
        }
        return null
    }

    companion object {
        // Matches Media3 1.4+ PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED (not exposed in 1.3.1)
        const val ERROR_CODE_DECODING_RESOURCES_RECLAIMED = 4006
    }
}
