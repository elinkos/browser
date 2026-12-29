package com.example.core.adblock

import com.example.common.AdBlockSettings
import com.example.common.UrlUtils
import com.example.data.repository.AdBlockRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class NetworkRule(
    val raw: String,
    val isException: Boolean,
    val anchorDomain: String?,
    val substring: String?,
    val isImportant: Boolean,
    val thirdPartyOnly: Boolean?,
    val includeDomains: Set<String>,
    val excludeDomains: Set<String>
)

data class CosmeticRule(
    val selector: String,
    val isException: Boolean,
    val includeDomains: Set<String>,
    val excludeDomains: Set<String>
)

class CompiledAdBlockRules(
    val domainAnchoredBlocks: Map<String, List<NetworkRule>>,
    val domainAnchoredExceptions: Map<String, List<NetworkRule>>,
    val generalBlocks: List<NetworkRule>,
    val generalExceptions: List<NetworkRule>,
    val cosmeticRules: List<CosmeticRule>
) {
    private val blockedDomainKeys: HashSet<String> = HashSet(domainAnchoredBlocks.keys)
    private val exceptionDomainKeys: HashSet<String> = HashSet(domainAnchoredExceptions.keys)

    val totalRuleCount: Int =
        domainAnchoredBlocks.values.sumOf { it.size } +
            domainAnchoredExceptions.values.sumOf { it.size } +
            generalBlocks.size +
            generalExceptions.size +
            cosmeticRules.size

    fun shouldBlock(requestUrl: String, pageHost: String, exceptionHosts: Set<String>, preParsedHost: String? = null): Boolean {
        if (requestUrl.isBlank() || requestUrl.startsWith("data:") || requestUrl.startsWith("about:")) return false
        val cleanPageHost = pageHost.lowercase()
        if (isHostExempt(cleanPageHost, exceptionHosts)) return false

        val reqHost = preParsedHost?.lowercase()?.takeIf { it.isNotBlank() } ?: UrlUtils.extractHost(requestUrl)
        val isThirdParty = cleanPageHost.isNotEmpty() && reqHost.isNotEmpty() &&
            !reqHost.endsWith(cleanPageHost) && !cleanPageHost.endsWith(reqHost)

        // Check domain-indexed exceptions first
        val suffixes = hostSuffixes(reqHost)
        for (domainVariant in suffixes) {
            if (domainVariant in exceptionDomainKeys) {
                domainAnchoredExceptions[domainVariant]?.forEach { rule ->
                    if (ruleMatches(rule, requestUrl, cleanPageHost, isThirdParty)) return false
                }
            }
        }
        for (rule in generalExceptions) {
            if (ruleMatches(rule, requestUrl, cleanPageHost, isThirdParty)) return false
        }

        // Check domain-indexed blocks with O(1) HashSet guard
        for (domainVariant in suffixes) {
            if (domainVariant in blockedDomainKeys) {
                domainAnchoredBlocks[domainVariant]?.forEach { rule ->
                    if (ruleMatches(rule, requestUrl, cleanPageHost, isThirdParty)) return true
                }
            }
        }
        for (rule in generalBlocks) {
            if (ruleMatches(rule, requestUrl, cleanPageHost, isThirdParty)) return true
        }
        return false
    }

    fun buildElementHidingScript(pageHost: String, exceptionHosts: Set<String>): String? {
        val cleanHost = pageHost.lowercase()
        if (cleanHost.isBlank() || isHostExempt(cleanHost, exceptionHosts)) return null

        val excludedSelectors = mutableSetOf<String>()
        val activeSelectors = mutableListOf<String>()

        for (rule in cosmeticRules) {
            val matchesDomain = if (rule.includeDomains.isEmpty()) {
                rule.excludeDomains.none { cleanHost == it || cleanHost.endsWith(".$it") }
            } else {
                rule.includeDomains.any { cleanHost == it || cleanHost.endsWith(".$it") } &&
                    rule.excludeDomains.none { cleanHost == it || cleanHost.endsWith(".$it") }
            }
            if (!matchesDomain) continue
            if (rule.isException) {
                excludedSelectors.add(rule.selector)
            } else {
                activeSelectors.add(rule.selector)
            }
        }

        val finalSelectors = activeSelectors.filterNot { it in excludedSelectors }.distinct().take(600)
        if (finalSelectors.isEmpty()) return null

        val css = finalSelectors.joinToString(",") + "{display:none !important;}"
        val escapedCss = css.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "")
        return """
            (function() {
              try {
                var id = '__csci_cosmetic_style__';
                var el = document.getElementById(id);
                if (!el) {
                  el = document.createElement('style');
                  el.id = id;
                  (document.head || document.documentElement).appendChild(el);
                }
                el.textContent = '$escapedCss';
              } catch (_) {}
            })();
        """.trimIndent()
    }

    private fun ruleMatches(
        rule: NetworkRule,
        requestUrl: String,
        pageHost: String,
        isThirdParty: Boolean
    ): Boolean {
        if (rule.thirdPartyOnly != null && rule.thirdPartyOnly != isThirdParty) return false
        if (rule.includeDomains.isNotEmpty() && rule.includeDomains.none { pageHost == it || pageHost.endsWith(".$it") }) {
            return false
        }
        if (rule.excludeDomains.any { pageHost == it || pageHost.endsWith(".$it") }) {
            return false
        }
        val sub = rule.substring
        if (!sub.isNullOrEmpty() && !requestUrl.contains(sub, ignoreCase = true)) {
            return false
        }
        return true
    }

    private fun isHostExempt(host: String, exceptions: Set<String>): Boolean {
        if (host.isEmpty()) return false
        return exceptions.any { ex ->
            val cleanEx = ex.lowercase()
            host == cleanEx || host.endsWith(".$cleanEx")
        }
    }

    private fun hostSuffixes(host: String): List<String> {
        if (host.isEmpty()) return emptyList()
        val parts = host.split('.')
        val out = ArrayList<String>(parts.size)
        for (i in parts.indices) {
            out.add(parts.subList(i, parts.size).joinToString("."))
        }
        return out
    }
}

class AdBlockEngine(private val repository: AdBlockRepository) {

    @Volatile
    var compiledRules: CompiledAdBlockRules = CompiledAdBlockRules(emptyMap(), emptyMap(), emptyList(), emptyList(), emptyList())
        private set

    private val httpClient = com.example.common.SharedHttpClient.base.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun reloadFromDisk(settings: AdBlockSettings) {
        if (!settings.masterEnabled) {
            compiledRules = CompiledAdBlockRules(emptyMap(), emptyMap(), emptyList(), emptyList(), emptyList())
            return
        }
        val lines = mutableListOf<String>()
        settings.subscriptions.filter { it.enabled }.forEach { sub ->
            val file = repository.ruleFileFor(sub.id)
            if (file.exists()) {
                runCatching { lines.addAll(file.readLines()) }
            }
        }
        if (settings.customRules.isNotBlank()) {
            lines.addAll(settings.customRules.lines())
        }
        compiledRules = compile(lines)
    }

    suspend fun updateSubscriptions(settings: AdBlockSettings, force: Boolean): Pair<Int, Int> = withContext(Dispatchers.IO) {
        if (!settings.consentAccepted) return@withContext 0 to 0
        var updatedCount = 0
        var totalRules = 0
        val now = System.currentTimeMillis()
        val updatedSubs = settings.subscriptions.map { sub ->
            if (!sub.enabled) return@map sub
            val expiryMs = sub.expiresHours.coerceIn(1, 14 * 24) * 3600_000L
            val file = repository.ruleFileFor(sub.id)
            if (!force && file.exists() && (now - sub.lastUpdatedMs) < expiryMs) {
                return@map sub
            }
            val downloaded = downloadSubscription(sub.url, file)
            if (downloaded != null) {
                updatedCount++
                totalRules += downloaded.first
                sub.copy(
                    lastUpdatedMs = now,
                    expiresHours = downloaded.second,
                    ruleCount = downloaded.first
                )
            } else {
                sub
            }
        }
        val next = settings.copy(subscriptions = updatedSubs)
        repository.update { next }
        reloadFromDisk(next)
        updatedCount to compiledRules.totalRuleCount
    }

    private fun downloadSubscription(url: String, targetFile: File): Pair<Int, Int>? {
        return runCatching {
            val request = Request.Builder().url(url).build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body ?: return null
                val bytes = body.bytes()
                if (bytes.size > MAX_SUBSCRIPTION_BYTES) return null
                val text = bytes.toString(Charsets.UTF_8)
                targetFile.writeText(text)
                val lines = text.lines()
                val expires = parseExpiresHours(lines)
                val ruleLines = lines.count { it.isNotBlank() && !it.startsWith("!") && !it.startsWith("[") }
                ruleLines to expires
            }
        }.getOrNull()
    }

    private fun parseExpiresHours(lines: List<String>): Int {
        for (line in lines.take(30)) {
            val match = Regex("^!\\s*Expires:\\s*(\\d+)\\s*(h|hours|d|days)?", RegexOption.IGNORE_CASE).find(line.trim())
            if (match != null) {
                val num = match.groupValues[1].toIntOrNull() ?: continue
                val unit = match.groupValues[2].lowercase()
                val hours = if (unit.startsWith("d")) num * 24 else num
                return hours.coerceIn(1, 14 * 24)
            }
        }
        return 24
    }

    companion object {
        private const val MAX_SUBSCRIPTION_BYTES = 15 * 1024 * 1024
        private const val MAX_COSMETIC_RULES = 60_000
        private const val MAX_SELECTOR_LEN = 512

        fun compile(rawLines: List<String>): CompiledAdBlockRules {
            val domBlocks = HashMap<String, MutableList<NetworkRule>>()
            val domExceptions = HashMap<String, MutableList<NetworkRule>>()
            val genBlocks = mutableListOf<NetworkRule>()
            val genExceptions = mutableListOf<NetworkRule>()
            val cosmetics = mutableListOf<CosmeticRule>()

            for (rawLine in rawLines) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) continue

                val cosmeticSep = when {
                    line.contains("#@#") -> "#@#"
                    line.contains("##") -> "##"
                    else -> null
                }
                if (cosmeticSep != null) {
                    if (cosmetics.size >= MAX_COSMETIC_RULES) continue
                    val idx = line.indexOf(cosmeticSep)
                    val domainPart = line.substring(0, idx)
                    val selector = line.substring(idx + cosmeticSep.length).trim()
                    if (selector.isEmpty() || selector.length > MAX_SELECTOR_LEN) continue
                    val (inc, exc) = parseDomainList(domainPart)
                    cosmetics.add(
                        CosmeticRule(
                            selector = selector,
                            isException = cosmeticSep == "#@#",
                            includeDomains = inc,
                            excludeDomains = exc
                        )
                    )
                    continue
                }

                val rule = parseNetworkRule(line) ?: continue
                if (rule.anchorDomain != null) {
                    val map = if (rule.isException) domExceptions else domBlocks
                    map.getOrPut(rule.anchorDomain) { mutableListOf() }.add(rule)
                } else {
                    if (rule.isException) genExceptions.add(rule) else genBlocks.add(rule)
                }
            }

            return CompiledAdBlockRules(
                domainAnchoredBlocks = domBlocks,
                domainAnchoredExceptions = domExceptions,
                generalBlocks = genBlocks,
                generalExceptions = genExceptions,
                cosmeticRules = cosmetics
            )
        }

        private fun parseNetworkRule(line: String): NetworkRule? {
            var body = line
            val isException = body.startsWith("@@")
            if (isException) body = body.removePrefix("@@")

            val dollarIdx = body.lastIndexOf('$')
            var thirdParty: Boolean? = null
            var isImportant = false
            var incDomains = emptySet<String>()
            var excDomains = emptySet<String>()

            if (dollarIdx > 0) {
                val opts = body.substring(dollarIdx + 1).split(',')
                body = body.substring(0, dollarIdx)
                for (opt in opts) {
                    val clean = opt.trim().lowercase()
                    when {
                        clean == "badfilter" -> return null
                        clean == "important" -> isImportant = true
                        clean == "third-party" -> thirdParty = true
                        clean == "~third-party" -> thirdParty = false
                        clean.startsWith("domain=") -> {
                            val parsed = parseDomainList(clean.removePrefix("domain="), '|')
                            incDomains = parsed.first
                            excDomains = parsed.second
                        }
                    }
                }
            }

            var anchorDomain: String? = null
            var substring: String? = null
            if (body.startsWith("||")) {
                val rest = body.removePrefix("||")
                val sepIdx = rest.indexOfFirst { it == '^' || it == '/' }
                val domain = (if (sepIdx > 0) rest.substring(0, sepIdx) else rest).lowercase()
                if (domain.isNotEmpty() && !domain.contains('*')) {
                    anchorDomain = domain
                    val tail = if (sepIdx > 0) rest.substring(sepIdx) else ""
                    substring = tail.replace("^", "").replace("*", "").ifEmpty { null }
                } else {
                    substring = rest.replace("^", "").replace("*", "").ifEmpty { null }
                }
            } else {
                substring = body.trim('|', '*').replace("^", "").ifEmpty { null }
            }

            if (anchorDomain == null && substring == null) return null
            return NetworkRule(
                raw = line,
                isException = isException,
                anchorDomain = anchorDomain,
                substring = substring,
                isImportant = isImportant,
                thirdPartyOnly = thirdParty,
                includeDomains = incDomains,
                excludeDomains = excDomains
            )
        }

        private fun parseDomainList(raw: String, separator: Char = ','): Pair<Set<String>, Set<String>> {
            if (raw.isBlank()) return emptySet<String>() to emptySet()
            val inc = mutableSetOf<String>()
            val exc = mutableSetOf<String>()
            raw.split(separator).forEach { token ->
                val clean = token.trim().lowercase()
                if (clean.isEmpty()) return@forEach
                if (clean.startsWith("~")) exc.add(clean.removePrefix("~")) else inc.add(clean)
            }
            return inc to exc
        }
    }
}
