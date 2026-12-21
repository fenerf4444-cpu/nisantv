package com.example.data

import java.net.URI
import java.util.Locale

enum class UrlValidationResult {
    VALID_HTTPS,
    VALID_ALLOWED_HTTP,
    REJECTED_SCHEME,
    REJECTED_CLEARTEXT_HOST,
    REJECTED_DRM_OR_UNSUPPORTED,
    REJECTED_MALFORMED
}

object UrlSecurityValidator {

    /**
     * Explicitly allowlisted HTTP-only legacy endpoints (preferring HTTPS whenever available).
     * Never disables TLS verification for HTTPS connections.
     */
    private val allowedHttpHosts = setOf(
        "tinyurl.com",
        "localhost",
        "127.0.0.1",
        "10.0.2.2"
    )

    private val blockedKeywords = listOf(
        "widevine",
        "playready",
        "fairplay",
        ".mpd?drm",
        "clearkey",
        "SAMPLE-AES",
        "javascript:",
        "file://",
        "intent://",
        "content://"
    )

    fun validateStreamOrPlaylistUrl(rawUrl: String?, allowAnyApprovedStreamHttp: Boolean = false): UrlValidationResult {
        if (rawUrl.isNullOrBlank()) return UrlValidationResult.REJECTED_MALFORMED
        val trimmed = rawUrl.trim()
        if (trimmed.length > 2048 || trimmed.any { it == '\n' || it == '\r' || it == '`' || it.isWhitespace() }) {
            return UrlValidationResult.REJECTED_MALFORMED
        }

        val lower = trimmed.lowercase(Locale.ROOT)
        if (blockedKeywords.any { lower.contains(it.lowercase(Locale.ROOT)) }) {
            return UrlValidationResult.REJECTED_DRM_OR_UNSUPPORTED
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return UrlValidationResult.REJECTED_MALFORMED
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return UrlValidationResult.REJECTED_MALFORMED
        val host = uri.host?.lowercase(Locale.ROOT) ?: return UrlValidationResult.REJECTED_MALFORMED
        if (host.isBlank()) return UrlValidationResult.REJECTED_MALFORMED

        return when (scheme) {
            "https" -> UrlValidationResult.VALID_HTTPS
            "http" -> {
                if (allowedHttpHosts.contains(host) && !isPrivateOrLocalAttackHost(host)) {
                    UrlValidationResult.VALID_ALLOWED_HTTP
                } else {
                    UrlValidationResult.REJECTED_CLEARTEXT_HOST
                }
            }
            else -> UrlValidationResult.REJECTED_SCHEME
        }
    }

    fun isSafePlaylistUrl(rawUrl: String?): Boolean {
        val result = validateStreamOrPlaylistUrl(rawUrl, allowAnyApprovedStreamHttp = false)
        return result == UrlValidationResult.VALID_HTTPS || result == UrlValidationResult.VALID_ALLOWED_HTTP
    }

    fun isSafeStreamUrl(rawUrl: String?): Boolean {
        val result = validateStreamOrPlaylistUrl(rawUrl, allowAnyApprovedStreamHttp = false)
        return result == UrlValidationResult.VALID_HTTPS || result == UrlValidationResult.VALID_ALLOWED_HTTP
    }

    fun preferHttps(url: String): String {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true)) return trimmed
        val host = try {
            URI(trimmed).host?.lowercase(Locale.ROOT) ?: ""
        } catch (_: Exception) {
            ""
        }
        val shouldUpgrade = host == "raw.githubusercontent.com" ||
            host == "iptv-org.github.io" ||
            host == "dearbulut.github.io" ||
            host == "nexonic-technologies.github.io" ||
            host == "itasli.github.io" ||
            host == "biskyt.github.io" ||
            host.startsWith("tv-trt") ||
            host.endsWith(".medya.trt.com.tr") ||
            host.endsWith(".daioncdn.net") ||
            host.endsWith(".ercdn.net") ||
            host.endsWith(".akamaized.net") ||
            host.endsWith(".cloudfront.net") ||
            host.endsWith(".mncdn.com") ||
            host.endsWith(".wurl.tv") ||
            host == "live.duhnet.tv" ||
            host == "uycyyzyh.rocketcdn.com" ||
            host == "listen.powerapp.com.tr" ||
            host == "live.sportstv.com.tr" ||
            host == "static.france24.com" ||
            host == "live-hls-web-aje.getaj.net"

        return if (shouldUpgrade) {
            "https://" + trimmed.substring(7)
        } else {
            trimmed
        }
    }

    fun canonicalizeStreamUrl(url: String): String {
        val trimmed = preferHttps(url.trim())
        return trimmed.trimEnd('/')
    }

    fun hasDrmManifestDirectives(manifestText: String): Boolean {
        val upper = manifestText.uppercase(Locale.ROOT)
        if (!upper.contains("#EXT-X-KEY") && !upper.contains("#EXT-X-SESSION-KEY")) return false
        return upper.contains("METHOD=SAMPLE-AES") ||
            upper.contains("METHOD=AES-128") && upper.contains("WIDEVINE") ||
            upper.contains("EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED") || // Widevine UUID
            upper.contains("9A04F079-9840-4286-AB92-E65BE0885F95") || // PlayReady UUID
            upper.contains("SKD://") // FairPlay
    }

    fun resolveStreamHeaders(streamUrl: String, officialWebUrl: String = ""): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        val lower = streamUrl.lowercase(Locale.ROOT)
        val webLower = officialWebUrl.lowercase(Locale.ROOT)

        var origin = ""
        if (officialWebUrl.isNotBlank() && isSafeStreamUrl(officialWebUrl)) {
            try {
                val uri = URI(officialWebUrl.trim())
                if (!uri.scheme.isNullOrBlank() && !uri.authority.isNullOrBlank()) {
                    origin = "${uri.scheme}://${uri.authority}"
                }
            } catch (_: Exception) {
            }
        }

        if (origin.isBlank() && (lower.contains("nowtv") || lower.contains("nphindgytw") || webLower.contains("nowtv.com.tr"))) {
            origin = "https://www.nowtv.com.tr"
        } else if (origin.isBlank() && (lower.contains(".ercdn.net") || lower.contains("ercdn.net"))) {
            origin = when {
                lower.contains("/atv") -> "https://www.atv.com.tr"
                lower.contains("/ahaber") -> "https://www.ahaber.com.tr"
                lower.contains("/aspor") -> "https://www.aspor.com.tr"
                lower.contains("/anews") -> "https://www.anews.com.tr"
                lower.contains("/apara") -> "https://www.apara.com.tr"
                lower.contains("/a2") -> "https://www.atv.com.tr"
                lower.contains("/minika") -> "https://www.minikago.com.tr"
                lower.contains("/showtv") -> "https://www.showtv.com.tr"
                lower.contains("/showmax") -> "https://www.showmax.com.tr"
                lower.contains("/showturk") -> "https://www.showturk.com.tr"
                lower.contains("/startv") -> "https://www.startv.com.tr"
                lower.contains("/haberturk") -> "https://www.haberturk.com"
                lower.contains("/bloomberght") -> "https://www.bloomberght.com"
                lower.contains("/ekoltv") -> "https://www.ekoltv.com.tr"
                else -> ""
            }
        } else if (origin.isBlank() && lower.contains("daioncdn.net")) {
            origin = when {
                lower.contains("/kanald") -> "https://www.kanald.com.tr"
                lower.contains("/cnnturk") -> "https://www.cnnturk.com"
                lower.contains("/teve2") -> "https://www.teve2.com.tr"
                lower.contains("/kanal7") -> "https://www.kanal7.com"
                lower.contains("/ulketv") -> "https://www.ulketv.com"
                lower.contains("/tv100") -> "https://www.tv100.com"
                lower.contains("/tvnet") -> "https://www.tvnet.com.tr"
                lower.contains("/beyaztv") -> "https://www.beyaztv.com.tr"
                lower.contains("/halktv") -> "https://halktv.com.tr"
                lower.contains("/szctv") || lower.contains("/sozcu") -> "https://www.szctv.com.tr"
                lower.contains("/tv8") -> "https://www.tv8.com.tr"
                lower.contains("/tgrt") -> "https://www.tgrthaber.com"
                else -> ""
            }
        } else if (origin.isBlank() && lower.contains("powerapp.com.tr")) {
            origin = "https://www.powerapp.com.tr"
        } else if (origin.isBlank() && lower.contains("ensonhaber.com")) {
            origin = "https://www.ensonhaber.com"
        }

        if (origin.isNotBlank()) {
            headers["Origin"] = origin
            headers["Referer"] = "$origin/"
        }
        return headers
    }

    fun extractPlayableM3u8FromHtml(html: String, baseUrl: String): List<String> {
        if (html.isBlank()) return emptyList()
        val normalized = html
            .replace("\\u002F", "/", ignoreCase = true)
            .replace("\\u0026", "&", ignoreCase = true)
            .replace("\\/", "/")
            .replace("&amp;", "&")

        val regex = Regex("""((?:https?:)?//[^\s"'<>`\\]+?\.m3u8(?:\?[^\s"'<>`\\]*)?|/[^\s"'<>`\\]+?\.m3u8(?:\?[^\s"'<>`\\]*)?)""", RegexOption.IGNORE_CASE)
        val parsedBaseUri = try {
            if (baseUrl.isNotBlank()) URI(baseUrl.trim()) else null
        } catch (_: Exception) {
            null
        }
        val seen = LinkedHashSet<String>()
        val seenCanon = HashSet<String>()
        for (match in regex.findAll(normalized)) {
            val rawToken = match.groupValues[1].trim().trimEnd(',', ';', ')')
            val resolvedRaw = when {
                rawToken.startsWith("http://", ignoreCase = true) ||
                    rawToken.startsWith("https://", ignoreCase = true) -> rawToken
                rawToken.startsWith("//") -> "https:$rawToken"
                parsedBaseUri != null -> try {
                    parsedBaseUri.resolve(rawToken).toString()
                } catch (_: Exception) {
                    continue
                }
                else -> continue
            }
            val upgraded = preferHttps(resolvedRaw)
            if (!isSafeStreamUrl(upgraded)) continue
            val canon = canonicalizeStreamUrl(upgraded)
            if (seenCanon.add(canon)) {
                seen.add(upgraded)
            }
        }

        // Prioritize master/playlist/non-chunked URLs first
        return seen.sortedByDescending { u ->
            val l = u.lowercase(Locale.ROOT)
            var score = 0
            if (l.contains("master") || l.contains("playlist") || l.contains("nowtv.m3u8")) score += 4
            if (l.contains("st=") || l.contains("token=") || l.contains("e=")) score += 3
            if (l.contains("720")) score += 1
            score
        }
    }

    private fun isPrivateOrLocalAttackHost(host: String): Boolean {
        return host == "169.254.169.254" || host.startsWith("192.168.") || host.startsWith("10.")
    }
}
