package com.example.common

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object UrlUtils {

    private val TRACKING_QUERY_PARAMS = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
        "fbclid", "gclid", "dclid", "msclkid", "mc_cid", "mc_eid",
        "spm", "from", "isappinstalled", "share_source", "igshid", "si", "ref_src", "ref_url"
    )

    private val EXPLICIT_SCHEME_REGEX = Regex(
        "^(https?|ftps?|sftp|about|data|blob|file|mailto|tel|sms|intent|ws|wss|view-source|magnet|ed2k):",
        RegexOption.IGNORE_CASE
    )
    private val IPV4_OR_LOCAL_REGEX = Regex(
        "^(localhost|127\\.0\\.0\\.1|\\[::1]|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#].*)?$",
        RegexOption.IGNORE_CASE
    )
    private val DOMAIN_LIKE_REGEX = Regex(
        "^([a-zA-Z0-9._-]+@)?([a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}(:\\d+)?([/?#].*)?$"
    )
    private val GENERIC_SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]{1,15}://\\S+$")

    fun looksLikeUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.contains(" ")) return false
        return EXPLICIT_SCHEME_REGEX.matches(trimmed) ||
            GENERIC_SCHEME_REGEX.matches(trimmed) ||
            IPV4_OR_LOCAL_REGEX.matches(trimmed) ||
            DOMAIN_LIKE_REGEX.matches(trimmed)
    }

    fun normalizeExplicitUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return when {
            EXPLICIT_SCHEME_REGEX.matches(trimmed) || GENERIC_SCHEME_REGEX.matches(trimmed) -> trimmed
            IPV4_OR_LOCAL_REGEX.matches(trimmed) -> "http://$trimmed"
            trimmed.contains("://") -> trimmed
            else -> "https://$trimmed"
        }
    }

    fun resolveInput(raw: String, searchUrlTemplate: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (looksLikeUrl(trimmed)) {
            return normalizeExplicitUrl(trimmed)
        }
        return buildSearchUrl(trimmed, searchUrlTemplate)
    }

    fun buildSearchUrl(query: String, template: String): String {
        val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
        return if (template.contains("{searchTerms}")) {
            template.replace("{searchTerms}", encoded)
        } else {
            "https://www.bing.com/search?q=$encoded"
        }
    }

    fun extractHost(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val trimmed = url.trim()
        val parsed = runCatching { URI(trimmed).host.orEmpty().lowercase() }.getOrDefault("")
        if (parsed.isNotBlank()) return parsed
        // Fallback for origins without standard URI parsing (e.g. "https://sub.example.com/" or "example.com")
        val noScheme = trimmed.substringAfter("://", trimmed)
        return noScheme.substringBefore("/").substringBefore("?").substringBefore("#").substringBefore(":").lowercase()
    }

    fun upgradeToHttpsIfNeeded(url: String, httpsOnly: Boolean): String {
        if (!httpsOnly) return url
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        if (uri.scheme?.lowercase() != "http") return url
        val host = uri.host?.lowercase().orEmpty()
        if (host == "localhost" || host == "127.0.0.1" || host.startsWith("192.168.") || host.startsWith("10.")) {
            return url
        }
        return "https" + url.substring(4)
    }

    fun stripTrackingParameters(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val rawQuery = uri.rawQuery ?: return url
        val kept = rawQuery.split("&")
            .filter { pair ->
                val key = URLDecoder.decode(pair.substringBefore("="), StandardCharsets.UTF_8.name()).lowercase()
                key !in TRACKING_QUERY_PARAMS
            }
        val base = url.substringBefore("?")
        val fragment = url.substringAfter("#", "")
        val suffix = if (url.contains("#")) "#$fragment" else ""
        return if (kept.isEmpty()) {
            "$base$suffix"
        } else {
            "$base?${kept.joinToString("&")}$suffix"
        }
    }

    fun extractHttpUrlFromText(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val regex = Regex("https?://[^\\s<>\"'\\])]+", RegexOption.IGNORE_CASE)
        return regex.find(text.trim())?.value
    }

    fun sanitizeFilename(name: String, maxLen: Int = 60): String {
        val cleaned = name.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5._-]"), "_")
            .trim('_')
            .ifEmpty { "csci_page" }
        return if (cleaned.length > maxLen) cleaned.substring(0, maxLen) else cleaned
    }
}
