package com.example.utils

import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight per-hostname (CDN) health & RTT memory.
 * Prevents the player from repeatedly waiting on a dead or congested CDN across multiple
 * channels, and boosts proven-fast Turkish broadcaster CDNs ahead of sluggish relays.
 */
object SmartHostHealthTracker {

    private const val HOST_COOLDOWN_MS = 90_000L
    private const val FAILURE_THRESHOLD = 2
    private const val MAX_HOSTS = 256
    private const val FAST_RTT_MS = 450L
    private const val GOOD_RTT_MS = 950L
    private const val SLOW_RTT_MS = 2_200L

    private data class HostStats(
        val avgRttMs: Long = 0L,
        val successCount: Int = 0,
        val consecutiveFailures: Int = 0,
        val lastSuccessAtMs: Long = 0L,
        val lastFailureAtMs: Long = 0L,
        val cooldownUntilMs: Long = 0L
    )

    private val statsByHost = ConcurrentHashMap<String, HostStats>()

    fun extractHost(url: String?): String {
        if (url.isNullOrBlank()) return ""
        return try {
            val uri = URI(url.trim())
            val h = uri.host?.lowercase(Locale.ROOT).orEmpty()
            if (h == "localhost" || h == "127.0.0.1" || h == "10.0.2.2") "" else h
        } catch (_: Exception) {
            ""
        }
    }

    fun recordSuccess(url: String, rttMs: Long, nowMs: Long = System.currentTimeMillis()) {
        val host = extractHost(url)
        if (host.isEmpty()) return
        ensureCapacity()
        statsByHost.compute(host) { _, prev ->
            val cleanRtt = rttMs.coerceIn(10L, 15_000L)
            val newAvg = if (prev == null || prev.avgRttMs <= 0L) {
                cleanRtt
            } else {
                // Exponential moving average favors recent network conditions.
                ((prev.avgRttMs * 6L) + (cleanRtt * 4L)) / 10L
            }
            HostStats(
                avgRttMs = newAvg,
                successCount = (prev?.successCount ?: 0) + 1,
                consecutiveFailures = 0,
                lastSuccessAtMs = nowMs,
                lastFailureAtMs = prev?.lastFailureAtMs ?: 0L,
                cooldownUntilMs = 0L
            )
        }
    }

    fun recordFailure(url: String, isHardFailure: Boolean = true, nowMs: Long = System.currentTimeMillis()) {
        val host = extractHost(url)
        if (host.isEmpty()) return
        ensureCapacity()
        statsByHost.compute(host) { _, prev ->
            val failures = (prev?.consecutiveFailures ?: 0) + if (isHardFailure) 1 else 0
            val cooldown = if (failures >= FAILURE_THRESHOLD) {
                nowMs + HOST_COOLDOWN_MS
            } else {
                prev?.cooldownUntilMs ?: 0L
            }
            HostStats(
                avgRttMs = prev?.avgRttMs ?: 0L,
                successCount = prev?.successCount ?: 0,
                consecutiveFailures = failures,
                lastSuccessAtMs = prev?.lastSuccessAtMs ?: 0L,
                lastFailureAtMs = nowMs,
                cooldownUntilMs = cooldown
            )
        }
    }

    fun isHostCoolingDown(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val host = extractHost(url)
        if (host.isEmpty()) return false
        val stats = statsByHost[host] ?: return false
        return stats.cooldownUntilMs > nowMs
    }

    fun isHostProvenFast(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val host = extractHost(url)
        if (host.isEmpty()) return false
        val stats = statsByHost[host] ?: return false
        if (stats.cooldownUntilMs > nowMs || stats.consecutiveFailures > 0) return false
        val fresh = (nowMs - stats.lastSuccessAtMs) in 0L..(10 * 60_000L)
        return fresh && stats.successCount > 0 && stats.avgRttMs in 1L..GOOD_RTT_MS
    }

    fun getAverageRttMs(url: String): Long {
        val host = extractHost(url)
        if (host.isEmpty()) return 0L
        return statsByHost[host]?.avgRttMs ?: 0L
    }

    /**
     * Returns a ranking adjustment score delta for a URL based on its CDN's live performance:
     * - Cooling-down dead/timeout CDN: -120f (still tried last if no other CDN exists)
     * - Fast healthy CDN (<450ms): +14f
     * - Good healthy CDN (<950ms): +7f
     * - Sluggish CDN (>2200ms): -10f
     */
    fun hostScoreAdjustment(url: String, nowMs: Long = System.currentTimeMillis()): Float {
        val host = extractHost(url)
        if (host.isEmpty()) return 0f
        val stats = statsByHost[host] ?: return 0f
        if (stats.cooldownUntilMs > nowMs) return -120f
        val stale = (nowMs - maxOf(stats.lastSuccessAtMs, stats.lastFailureAtMs)) > 15 * 60_000L
        if (stale) return 0f
        return when {
            stats.consecutiveFailures == 0 && stats.avgRttMs in 1L..FAST_RTT_MS -> 14f
            stats.consecutiveFailures == 0 && stats.avgRttMs in 1L..GOOD_RTT_MS -> 7f
            stats.avgRttMs > SLOW_RTT_MS -> -10f
            stats.consecutiveFailures == 1 -> -12f
            else -> 0f
        }
    }

    fun clear() {
        statsByHost.clear()
    }

    private fun ensureCapacity() {
        if (statsByHost.size >= MAX_HOSTS) {
            statsByHost.clear()
        }
    }
}
