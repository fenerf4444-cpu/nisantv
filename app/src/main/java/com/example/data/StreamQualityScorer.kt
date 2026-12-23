package com.example.data

import com.example.utils.DeviceProfileData
import kotlin.math.min
import kotlin.math.pow

object StreamQualityScorer {

    const val NEUTRAL_STARTING_SCORE = 55f
    private const val MAX_BACKOFF_MS = 15 * 60_000L // 15 minutes max circuit breaker

    /**
     * Computes 0-100 Stream Quality Score using exact required weights:
     * - Success rate: 35%
     * - Stability: 25%
     * - Startup speed: 15%
     * - Video quality: 10%
     * - Source reliability: 10%
     * - Freshness: 5%
     */
    fun computeScore(
        health: StreamHealthEntity?,
        url: String = "",
        nowMs: Long = System.currentTimeMillis(),
        deviceProfile: DeviceProfileData? = null
    ): Float {
        if (health == null) {
            val httpsBoost = if (url.startsWith("https://", ignoreCase = true)) 2f else -2f
            return (NEUTRAL_STARTING_SCORE + httpsBoost).coerceIn(0f, 100f)
        }

        val totalAttempts = health.successCount + health.failureCount

        // 1. Success rate (35%): smoothed with neutral prior (1 success, 1 neutral)
        val successScore = if (totalAttempts == 0) {
            55f
        } else {
            val smoothedRate = (health.successCount + 0.55f) / (totalAttempts + 1.0f)
            (smoothedRate * 100f).coerceIn(0f, 100f)
        }

        // 2. Stability (25%): penalizes buffering duration and consecutive failures heavily
        val bufferingPenalty = (health.avgBufferingMs / 120f).coerceIn(0f, 65f)
        val failureStreakPenalty = (health.consecutiveFailures * 22f).coerceIn(0f, 80f)
        val stabilityScore = (100f - bufferingPenalty - failureStreakPenalty).coerceIn(0f, 100f)

        // 3. Startup speed (15%): <400ms -> 100, 1500ms -> ~78, 5000ms -> ~25, >=8000ms -> 0
        val startupScore = when {
            health.firstFrameTimeMs <= 0L -> 55f
            health.firstFrameTimeMs <= 400L -> 100f
            else -> (100f - ((health.firstFrameTimeMs - 400f) / 76f)).coerceIn(0f, 100f)
        }

        // 4. Video quality (10%): capped gently so smooth 720p/1080p isn't overwhelmed by stuttering 4K
        val resScore = when {
            health.height >= 2160 -> 100f
            health.height >= 1080 -> 92f
            health.height >= 720 -> 78f
            health.height >= 480 -> 55f
            health.height > 0 -> 35f
            else -> 60f
        }
        val qualityComponent = if (health.consecutiveFailures > 0 || health.avgBufferingMs > 4000L) {
            min(resScore, 45f)
        } else {
            resScore
        }

        // 5. Source reliability (10%)
        val httpsBonus = if (health.url.startsWith("https://", ignoreCase = true)) 10f else 0f
        val reliabilityScore = ((health.sourceReliability.coerceIn(0f, 1f) * 90f) + httpsBonus).coerceIn(0f, 100f)

        // 6. Freshness (5%)
        val ageMs = if (health.lastSuccessAt > 0L) (nowMs - health.lastSuccessAt).coerceAtLeast(0L) else Long.MAX_VALUE
        val freshnessScore = when {
            ageMs <= 30 * 60_000L -> 100f
            ageMs <= 6 * 3600_000L -> 85f
            ageMs <= 24 * 3600_000L -> 65f
            ageMs <= 72 * 3600_000L -> 40f
            else -> 20f
        }

        var weighted = (successScore * 0.35f) +
            (stabilityScore * 0.25f) +
            (startupScore * 0.15f) +
            (qualityComponent * 0.10f) +
            (reliabilityScore * 0.10f) +
            (freshnessScore * 0.05f)

        if (deviceProfile != null) {
            if (health.videoCodec.isNotBlank() && !deviceProfile.supportsCodecTag(health.videoCodec)) {
                return min(weighted, 18f).coerceIn(0f, 100f)
            }
            if (health.videoCodec.isNotBlank() && deviceProfile.isHardwareAccelerated(health.videoCodec)) {
                weighted += 3f
            }
            if (health.height > deviceProfile.maxSupportedHeight) {
                weighted -= 8f
            }
        }

        return weighted.coerceIn(0f, 100f)
    }

    fun classifyHealthState(
        health: StreamHealthEntity?,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (health == null) return "UNKNOWN"
        if (health.geoStatus == "GEO_BLOCKED" || health.lastHttpStatus in listOf(403, 451)) {
            if (health.lastSuccessAt < health.lastCheckedAt) return "GEO_BLOCKED"
        }
        val err = health.lastErrorReason
        if (err.contains("drm", ignoreCase = true) ||
            err.contains("desteklenmeyen", ignoreCase = true) ||
            err.contains("codec", ignoreCase = true) ||
            err.contains("unsupported", ignoreCase = true)
        ) {
            if (health.lastSuccessAt < health.lastCheckedAt) return "UNSUPPORTED_FORMAT"
        }
        if (isKnownInactive(health, nowMs)) return "UNHEALTHY"
        if (health.consecutiveFailures > 0 || health.avgBufferingMs > 3000L || health.qualityScore < 50f) {
            return if (health.successCount > 0) "DEGRADED" else "UNKNOWN"
        }
        return if (health.successCount > 0) "HEALTHY" else "UNKNOWN"
    }

    fun isCircuitOpen(health: StreamHealthEntity?, nowMs: Long = System.currentTimeMillis()): Boolean {
        return health != null && (health.circuitOpenUntil > nowMs || health.retryAfterUntil > nowMs)
    }

    /**
     * Identifies URLs known to be inactive/dead or timed-out from pre-checked health database:
     * - Active circuit breaker window or Retry-After cooldown
     * - Failed with 4xx/5xx server/access rejection (403, 404, 410, 429, 451, 500, 502, 503, 504) without later success
     * - Consecutive failures >= 1 with zero historical successes
     * - Most recent probe timed out / DNS failed after any older success
     */
    fun isKnownInactive(health: StreamHealthEntity?, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (health == null) return false
        if (isCircuitOpen(health, nowMs)) return true
        if ((health.healthState == "GEO_BLOCKED" || health.healthState == "UNSUPPORTED_FORMAT") &&
            health.lastSuccessAt < health.lastCheckedAt
        ) {
            return true
        }
        val failedHttpStatus = health.lastHttpStatus in listOf(400, 401, 403, 404, 407, 410, 429, 451, 500, 502, 503, 504)
        if (failedHttpStatus && health.lastSuccessAt < health.lastCheckedAt) return true
        if (health.consecutiveFailures >= 1 && health.lastSuccessAt == 0L) return true
        if (health.consecutiveFailures >= 1 && health.lastCheckedAt > health.lastSuccessAt) {
            val err = health.lastErrorReason
            if (err.contains("timeout", ignoreCase = true) ||
                err.contains("timed out", ignoreCase = true) ||
                err.contains("zaman aşımı", ignoreCase = true) ||
                err.contains("dns", ignoreCase = true) ||
                err.contains("sunucu bulunamadı", ignoreCase = true) ||
                err.contains("connection reset", ignoreCase = true) ||
                err.contains("sıfırlandı", ignoreCase = true)
            ) {
                return true
            }
        }
        return false
    }

    /**
     * Picks the best initial candidate index from [urls] using pre-checked [healthByUrl],
     * skipping inactive/open-circuit links whenever a healthy or untested link exists.
     */
    fun selectBestActiveUrlIndex(
        urls: List<String>,
        healthByUrl: Map<String, StreamHealthEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (urls.isEmpty()) return 0
        var bestIdx = -1
        var bestScore = Float.NEGATIVE_INFINITY
        for (i in urls.indices) {
            val url = urls[i]
            val health = healthByUrl[url]
            if (isKnownInactive(health, nowMs)) continue
            val verifiedBonus = if (health != null && health.successCount > 0 && health.consecutiveFailures == 0) 20f else 0f
            val hostAdj = com.example.utils.SmartHostHealthTracker.hostScoreAdjustment(url, nowMs)
            val score = (health?.qualityScore ?: computeScore(health, url, nowMs)) + verifiedBonus + hostAdj
            if (score > bestScore) {
                bestScore = score
                bestIdx = i
            }
        }
        return if (bestIdx >= 0) bestIdx else 0
    }

    fun computeNextBackoffMs(consecutiveFailures: Int): Long {
        if (consecutiveFailures <= 0) return 0L
        val exponent = (consecutiveFailures - 1).coerceAtMost(6)
        val raw = 15_000L * (2.0.pow(exponent)).toLong()
        return raw.coerceAtMost(MAX_BACKOFF_MS)
    }

    /**
     * Ranks candidate URLs by:
     * 1) Active/healthy links before inactive/open-circuit links
     * 2) Last working stream priority (with +12 affinity boost when healthy)
     * 3) Computed Adaptive Quality Score (descending)
     */
    fun rankUrls(
        urls: List<String>,
        healthByUrl: Map<String, StreamHealthEntity>,
        lastWorkingUrl: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        if (urls.size <= 1) return urls
        val canonicalLastWorking = lastWorkingUrl?.let { UrlSecurityValidator.canonicalizeStreamUrl(it) }

        return urls.sortedByDescending { url ->
            val health = healthByUrl[url]
            val inactivePenalty = if (isKnownInactive(health, nowMs)) -1000f else 0f
            val verifiedBoost = if (health != null && health.successCount > 0 && health.consecutiveFailures == 0) 15f else 0f
            val hostAdj = com.example.utils.SmartHostHealthTracker.hostScoreAdjustment(url, nowMs)
            val baseScore = health?.qualityScore ?: computeScore(health, url, nowMs)
            val isLastWorking = canonicalLastWorking != null &&
                UrlSecurityValidator.canonicalizeStreamUrl(url) == canonicalLastWorking &&
                !isKnownInactive(health, nowMs)
            val affinityBoost = if (isLastWorking) 12f else 0f
            inactivePenalty + verifiedBoost + baseScore + affinityBoost + hostAdj
        }
    }
}
