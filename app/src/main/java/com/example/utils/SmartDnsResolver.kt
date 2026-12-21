package com.example.utils

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class DnsProtectionMode(
    val key: String,
    val labelTr: String,
    val shortTr: String,
    val descriptionTr: String
) {
    AUTO(
        key = "auto",
        labelTr = "Akıllı DNS (Önerilen)",
        shortTr = "Otomatik",
        descriptionTr = "IPv4 öncelikli sistem DNS kullanır; erişim sorunu veya blokta şifreli Cloudflare/Google DoH otomatik devreye girer."
    ),
    CLOUDFLARE(
        key = "cloudflare",
        labelTr = "Cloudflare DoH (1.1.1.1)",
        shortTr = "1.1.1.1",
        descriptionTr = "Yayın sunucularını doğrudan şifreli Cloudflare DNS-over-HTTPS ile çözümler."
    ),
    GOOGLE(
        key = "google",
        labelTr = "Google DoH (8.8.8.8)",
        shortTr = "8.8.8.8",
        descriptionTr = "Yayın sunucularını doğrudan şifreli Google DNS-over-HTTPS ile çözümler."
    ),
    SYSTEM(
        key = "system",
        labelTr = "Cihaz DNS (IPv4)",
        shortTr = "Cihaz DNS",
        descriptionTr = "TV veya modemin varsayılan DNS ayarını IPv4 önceliğiyle kullanır."
    );

    companion object {
        fun fromKey(key: String?): DnsProtectionMode {
            val normalized = key?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.key == normalized } ?: AUTO
        }
    }
}

/**
 * OkHttp DNS resolver designed specifically for Android TV reliability without requiring VpnService.
 * - Prefers IPv4 ahead of IPv6 to eliminate hanging IPv6 routes common on Turkish ISPs.
 * - Caches successful resolutions briefly for faster zapping.
 * - Transparently falls back to encrypted DNS-over-HTTPS (Cloudflare 1.1.1.1 / Google 8.8.8.8)
 *   using raw IP HTTPS endpoints whenever system DNS fails or times out.
 * - Strictly preserves standard TLS certificate verification.
 */
object SmartDnsResolver : Dns {

    private const val CACHE_TTL_MS = 5 * 60 * 1000L
    private const val MAX_CACHE_ENTRIES = 256
    private const val DOH_CLOUDFLARE_URL = "https://1.1.1.1/dns-query"
    private const val DOH_GOOGLE_URL = "https://8.8.8.8/dns-query"

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long,
        val modeKey: String
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    @Volatile
    var activeMode: DnsProtectionMode = DnsProtectionMode.AUTO
        private set

    // Injectable for deterministic JVM tests without touching live internet.
    @Volatile
    internal var systemDnsDelegate: (String) -> List<InetAddress> = { host ->
        Dns.SYSTEM.lookup(host)
    }

    @Volatile
    internal var dohFetcherDelegate: ((endpointBase: String, hostname: String) -> List<InetAddress>)? = null

    private val dohHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(3000, TimeUnit.MILLISECONDS)
            .callTimeout(3500, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    fun setMode(mode: DnsProtectionMode) {
        if (activeMode != mode) {
            activeMode = mode
            cache.clear()
        }
    }

    fun setModeByKey(key: String?) {
        setMode(DnsProtectionMode.fromKey(key))
    }

    fun clearCache() {
        cache.clear()
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val cleanHost = hostname.trim().lowercase()
        if (cleanHost.isEmpty()) throw UnknownHostException("Empty hostname")

        // Skip cache & DoH for loopback / literal IP addresses.
        if (cleanHost == "localhost" || isLiteralIp(cleanHost)) {
            return systemDnsDelegate(hostname)
        }

        val mode = activeMode
        val now = System.currentTimeMillis()
        cache[cleanHost]?.let { entry ->
            if (entry.modeKey == mode.key && now < entry.expiresAtMs && entry.addresses.isNotEmpty()) {
                return entry.addresses
            }
        }

        val resolved: List<InetAddress> = when (mode) {
            DnsProtectionMode.AUTO -> {
                resolveSystemSafely(hostname)
                    .ifEmpty { resolveViaDoh(DOH_CLOUDFLARE_URL, cleanHost) }
                    .ifEmpty { resolveViaDoh(DOH_GOOGLE_URL, cleanHost) }
            }
            DnsProtectionMode.CLOUDFLARE -> {
                resolveViaDoh(DOH_CLOUDFLARE_URL, cleanHost)
                    .ifEmpty { resolveViaDoh(DOH_GOOGLE_URL, cleanHost) }
                    .ifEmpty { resolveSystemSafely(hostname) }
            }
            DnsProtectionMode.GOOGLE -> {
                resolveViaDoh(DOH_GOOGLE_URL, cleanHost)
                    .ifEmpty { resolveViaDoh(DOH_CLOUDFLARE_URL, cleanHost) }
                    .ifEmpty { resolveSystemSafely(hostname) }
            }
            DnsProtectionMode.SYSTEM -> {
                resolveSystemSafely(hostname)
            }
        }

        if (resolved.isEmpty()) {
            throw UnknownHostException("Unable to resolve host \"$hostname\" (DNS mode: ${mode.key})")
        }

        val ordered = sortIpv4First(resolved)
        if (cache.size >= MAX_CACHE_ENTRIES) {
            cache.clear()
        }
        cache[cleanHost] = CacheEntry(
            addresses = ordered,
            expiresAtMs = now + CACHE_TTL_MS,
            modeKey = mode.key
        )
        return ordered
    }

    internal fun sortIpv4First(addresses: List<InetAddress>): List<InetAddress> {
        if (addresses.size <= 1) return addresses
        val ipv4 = ArrayList<InetAddress>(addresses.size)
        val ipv6 = ArrayList<InetAddress>(addresses.size)
        for (addr in addresses) {
            if (addr is Inet4Address) ipv4.add(addr) else ipv6.add(addr)
        }
        return if (ipv4.isEmpty() || ipv6.isEmpty()) addresses else ipv4 + ipv6
    }

    private fun resolveSystemSafely(hostname: String): List<InetAddress> {
        return try {
            systemDnsDelegate(hostname)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun resolveViaDoh(endpointBase: String, hostname: String): List<InetAddress> {
        dohFetcherDelegate?.let { custom ->
            return try {
                custom(endpointBase, hostname)
            } catch (_: Exception) {
                emptyList()
            }
        }
        val url = "$endpointBase?name=$hostname&type=A"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-json")
            .get()
            .build()
        return try {
            dohHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string() ?: return emptyList()
                parseDohJsonAnswers(hostname, body)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun parseDohJsonAnswers(hostname: String, jsonBody: String): List<InetAddress> {
        if (jsonBody.isBlank()) return emptyList()
        return try {
            val root = JSONObject(jsonBody)
            if (root.optInt("Status", -1) != 0) return emptyList()
            val answers = root.optJSONArray("Answer") ?: return emptyList()
            val result = ArrayList<InetAddress>(answers.length())
            for (i in 0 until answers.length()) {
                val obj = answers.optJSONObject(i) ?: continue
                val type = obj.optInt("type", 0)
                // type 1 = IPv4 A record, type 28 = IPv6 AAAA record
                if (type != 1 && type != 28) continue
                val data = obj.optString("data").trim()
                if (data.isBlank() || !isLiteralIp(data)) continue
                try {
                    val raw = InetAddress.getByName(data).address
                    result.add(InetAddress.getByAddress(hostname, raw))
                } catch (_: Exception) {
                }
            }
            sortIpv4First(result)
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun isLiteralIp(host: String): Boolean {
        val stripped = host.removePrefix("[").removeSuffix("]")
        if (stripped.isEmpty()) return false
        if (stripped.contains(':')) {
            // IPv6 literal check
            return stripped.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
        }
        val parts = stripped.split('.')
        if (parts.size != 4) return false
        return parts.all { p ->
            val n = p.toIntOrNull()
            n != null && n in 0..255
        }
    }
}
