package com.mybrow.app.adblock

import java.net.URI

/**
 * Lightweight, zero-Android-dependency EasyList/uBlock Origin rule engine.
 * Supports:
 * - Domain rules (`||example.com^`) and exception rules (`@@||example.com^`)
 * - URL substring/wildcard patterns indexed by longest token for fast lookup
 * - Options: `$third-party`, `$first-party`, `$script`, `$image`, `$xmlhttprequest`, `$subdocument`, `$popup`, `$domain=a.com|~b.com`
 * - Cosmetic hiding rules (`##selector`, `domain##selector`, `domain#@#selector`)
 */
class FilterEngine {

    enum class ResourceType {
        DOCUMENT,
        SCRIPT,
        IMAGE,
        XHR,
        SUBDOCUMENT,
        MEDIA,
        STYLESHEET,
        FONT,
        OTHER
    }

    data class NetworkRule(
        val rawPattern: String,
        val isException: Boolean,
        val domainAnchor: String?,
        val needle: String,
        val regex: Regex?,
        val thirdPartyOnly: Boolean?,
        val isPopupRule: Boolean,
        val resourceTypes: Set<ResourceType>,
        val includeDomains: Set<String>,
        val excludeDomains: Set<String>
    )

    sealed class MatchResult {
        data object Allow : MatchResult()
        data class Block(val rule: String, val isPopup: Boolean) : MatchResult()
        data class Surrogate(val script: SurrogateProvider.SurrogateScript) : MatchResult()
    }

    private val blockedHosts = HashSet<String>(1024)
    private val blockedPopupHosts = HashSet<String>(256)
    private val allowedHosts = HashSet<String>(256)
    private val allowedPopupHosts = HashSet<String>(128)

    private val allowTokenRules = HashMap<String, MutableList<NetworkRule>>()
    private val allowFallbackRules = ArrayList<NetworkRule>()
    private val blockTokenRules = HashMap<String, MutableList<NetworkRule>>()
    private val blockFallbackRules = ArrayList<NetworkRule>()

    private val globalCosmeticSelectors = LinkedHashSet<String>()
    private val domainCosmeticInclude = HashMap<String, MutableList<String>>()
    private val domainCosmeticExclude = HashMap<String, MutableSet<String>>()

    @Volatile
    var ruleCount: Int = 0
        private set

    fun clear() {
        blockedHosts.clear()
        blockedPopupHosts.clear()
        allowedHosts.clear()
        allowedPopupHosts.clear()
        allowTokenRules.clear()
        allowFallbackRules.clear()
        blockTokenRules.clear()
        blockFallbackRules.clear()
        globalCosmeticSelectors.clear()
        domainCosmeticInclude.clear()
        domainCosmeticExclude.clear()
        ruleCount = 0
    }

    fun loadLines(lines: Sequence<String>) {
        lines.forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return@forEach

            val exceptionCosmeticIdx = line.indexOf("#@#")
            if (exceptionCosmeticIdx >= 0) {
                parseCosmeticRule(line, exceptionCosmeticIdx, isException = true)
                return@forEach
            }

            val cosmeticIdx = line.indexOf("##")
            if (cosmeticIdx >= 0 && !line.contains("#?#") && !line.contains("+js(")) {
                parseCosmeticRule(line, cosmeticIdx, isException = false)
                return@forEach
            }

            // Skip unsupported extended scriptlet syntax lines cleanly; built-in scriptlets handle them
            if (line.contains("#?#") || line.contains("#@#") || line.contains("##+js")) return@forEach

            parseNetworkRule(line)
        }
    }

    private fun parseCosmeticRule(line: String, separatorIdx: Int, isException: Boolean) {
        val sepLen = if (isException) 3 else 2
        val domainsPart = line.substring(0, separatorIdx).trim()
        val selector = line.substring(separatorIdx + sepLen).trim()
        if (selector.isEmpty()) return

        if (domainsPart.isEmpty()) {
            if (!isException) {
                globalCosmeticSelectors.add(selector)
                ruleCount++
            }
            return
        }

        domainsPart.split(',').forEach { rawHost ->
            val host = rawHost.trim().lowercase()
            if (host.isEmpty()) return@forEach
            if (isException || host.startsWith("~")) {
                val cleanHost = host.removePrefix("~")
                domainCosmeticExclude.getOrPut(cleanHost) { HashSet() }.add(selector)
            } else {
                domainCosmeticInclude.getOrPut(host) { ArrayList() }.add(selector)
            }
        }
        ruleCount++
    }

    private fun parseNetworkRule(line: String) {
        val isException = line.startsWith("@@")
        val body = if (isException) line.substring(2) else line

        val dollarIdx = body.lastIndexOf('$')
        val patternPart: String
        val optionsPart: String?
        if (dollarIdx > 0 && !body.endsWith("$")) {
            patternPart = body.substring(0, dollarIdx)
            optionsPart = body.substring(dollarIdx + 1)
        } else {
            patternPart = body
            optionsPart = null
        }

        var thirdPartyOnly: Boolean? = null
        var isPopup = false
        var applyAll = false
        var hasCosmeticOrDocOnlyOption = false
        var hasUnsupportedOption = false
        val resourceTypes = HashSet<ResourceType>()
        val includeDomains = HashSet<String>()
        val excludeDomains = HashSet<String>()

        if (!optionsPart.isNullOrEmpty()) {
            for (opt in optionsPart.split(',')) {
                val o = opt.trim().lowercase()
                if (o.isEmpty()) continue
                when {
                    o == "third-party" || o == "3p" -> thirdPartyOnly = true
                    o == "~third-party" || o == "1p" || o == "first-party" -> thirdPartyOnly = false
                    o == "popup" || o == "popunder" -> isPopup = true
                    o == "all" -> applyAll = true
                    o == "script" -> resourceTypes.add(ResourceType.SCRIPT)
                    o == "image" -> resourceTypes.add(ResourceType.IMAGE)
                    o == "xmlhttprequest" || o == "xhr" -> resourceTypes.add(ResourceType.XHR)
                    o == "subdocument" -> resourceTypes.add(ResourceType.SUBDOCUMENT)
                    o == "media" -> resourceTypes.add(ResourceType.MEDIA)
                    o == "stylesheet" || o == "css" -> resourceTypes.add(ResourceType.STYLESHEET)
                    o == "font" -> resourceTypes.add(ResourceType.FONT)
                    o == "other" || o == "ping" || o == "websocket" || o == "object" -> resourceTypes.add(ResourceType.OTHER)
                    o == "document" || o == "doc" -> {
                        if (isException) hasCosmeticOrDocOnlyOption = true
                        else resourceTypes.add(ResourceType.DOCUMENT)
                    }
                    o == "elemhide" || o == "ehide" || o == "generichide" || o == "ghide" ||
                        o == "genericblock" || o == "specifichide" || o == "shide" -> {
                        // Cosmetic / generic-block exceptions must never disable network adblocking
                        hasCosmeticOrDocOnlyOption = true
                    }
                    o == "important" || o == "match-case" -> {
                        // Harmless modifier flags
                    }
                    o.startsWith("domain=") -> {
                        o.removePrefix("domain=").split('|').forEach { d ->
                            val clean = d.trim()
                            if (clean.startsWith("~")) excludeDomains.add(clean.removePrefix("~"))
                            else if (clean.isNotEmpty()) includeDomains.add(clean)
                        }
                    }
                    o.startsWith("redirect") || o.startsWith("csp=") || o == "badfilter" ||
                        o.startsWith("removeparam") || o.startsWith("rewrite") -> return
                    else -> hasUnsupportedOption = true
                }
            }
        }

        // Prevent cosmetic/document/unknown exception options from whitelisting whole domains
        if (hasUnsupportedOption) return
        if (hasCosmeticOrDocOnlyOption && !isPopup && resourceTypes.isEmpty()) return

        val hasSimpleOptions = thirdPartyOnly == null && resourceTypes.isEmpty() &&
            includeDomains.isEmpty() && excludeDomains.isEmpty() && !applyAll

        // Fast O(1) path for pure domain rules like ||doubleclick.net^
        if (patternPart.startsWith("||") && !patternPart.contains("*")) {
            val clean = patternPart.removePrefix("||")
            val caretIdx = clean.indexOf('^')
            val slashIdx = clean.indexOf('/')
            val endHostIdx = when {
                caretIdx >= 0 && (slashIdx < 0 || caretIdx < slashIdx) -> caretIdx
                slashIdx >= 0 -> slashIdx
                else -> clean.length
            }
            val host = clean.substring(0, endHostIdx).lowercase()
            val rest = clean.substring(endHostIdx)
            val pureHostRule = rest.isEmpty() || rest == "^" || rest == "/"

            if (pureHostRule && host.isNotEmpty() && hasSimpleOptions) {
                when {
                    isException && isPopup -> allowedPopupHosts.add(host)
                    isException -> allowedHosts.add(host)
                    isPopup -> blockedPopupHosts.add(host)
                    else -> blockedHosts.add(host)
                }
                ruleCount++
                return
            }

            val trimmedRest = rest.removePrefix("^")
            val rule = NetworkRule(
                rawPattern = line,
                isException = isException,
                domainAnchor = host,
                needle = trimmedRest.lowercase(),
                regex = compileWildcardIfNeeded(trimmedRest.lowercase()),
                thirdPartyOnly = thirdPartyOnly,
                isPopupRule = isPopup && !applyAll,
                resourceTypes = resourceTypes,
                includeDomains = includeDomains,
                excludeDomains = excludeDomains
            )
            indexRule(rule)
            ruleCount++
            return
        }

        // Skip raw regex syntax (/.../) if present in external EasyList lists to avoid malformed literal needles
        if (patternPart.length > 2 && patternPart.startsWith("/") && patternPart.endsWith("/")) {
            return
        }

        val needle = patternPart.trim('*')
        if (needle.isEmpty()) return

        val normalizedNeedle = needle.lowercase()
        val rule = NetworkRule(
            rawPattern = line,
            isException = isException,
            domainAnchor = null,
            needle = normalizedNeedle,
            regex = compileWildcardIfNeeded(normalizedNeedle, supportAnchors = true),
            thirdPartyOnly = thirdPartyOnly,
            isPopupRule = isPopup && !applyAll,
            resourceTypes = resourceTypes,
            includeDomains = includeDomains,
            excludeDomains = excludeDomains
        )
        indexRule(rule)
        ruleCount++
    }

    private fun compileWildcardIfNeeded(pattern: String, supportAnchors: Boolean = false): Regex? {
        val needsRegex = pattern.contains('*') || pattern.contains('^') ||
            (supportAnchors && (pattern.startsWith("|") || pattern.endsWith("|")))
        if (!needsRegex) return null

        var p = pattern
        val sb = StringBuilder()
        if (supportAnchors && p.startsWith("||")) {
            sb.append("(?:^|https?://(?:[^/?#]+\\.)?)")
            p = p.removePrefix("||")
        } else if (supportAnchors && p.startsWith("|")) {
            sb.append("^")
            p = p.removePrefix("|")
        }
        val anchorEnd = supportAnchors && p.endsWith("|")
        if (anchorEnd) {
            p = p.removeSuffix("|")
        }

        for (ch in p) {
            when (ch) {
                '*' -> sb.append(".*")
                '^' -> sb.append("(?:[^a-zA-Z0-9_.%-]|$)")
                '.', '?', '+', '(', ')', '[', ']', '{', '}', '\\', '$', '|' -> sb.append('\\').append(ch)
                else -> sb.append(ch)
            }
        }
        if (anchorEnd) {
            sb.append("$")
        }
        return runCatching { Regex(sb.toString(), RegexOption.IGNORE_CASE) }.getOrNull()
    }

    private fun indexRule(rule: NetworkRule) {
        val targetMap = if (rule.isException) allowTokenRules else blockTokenRules
        val fallback = if (rule.isException) allowFallbackRules else blockFallbackRules

        val tokenSource = rule.domainAnchor ?: rule.needle
        val bestToken = extractBestToken(tokenSource)
        if (bestToken != null) {
            targetMap.getOrPut(bestToken) { ArrayList() }.add(rule)
        } else {
            fallback.add(rule)
        }
    }

    private fun extractBestToken(text: String): String? {
        var best: String? = null
        var fallback: String? = null
        val sb = StringBuilder()
        fun consider(tok: String) {
            if (tok.length < 3) return
            if (tok in COMMON_GENERIC_TOKENS) {
                if (fallback == null || tok.length > fallback!!.length) fallback = tok
            } else if (best == null || tok.length > best!!.length) {
                best = tok
            }
        }
        for (ch in text) {
            if (ch.isLetterOrDigit()) {
                sb.append(ch.lowercaseChar())
            } else {
                if (sb.length >= 3) consider(sb.toString())
                sb.setLength(0)
            }
        }
        if (sb.length >= 3) consider(sb.toString())
        return best ?: fallback
    }

    fun evaluateRequest(
        requestUrl: String,
        pageHost: String?,
        resourceType: ResourceType = ResourceType.OTHER,
        antiAdblockSurrogatesEnabled: Boolean = true,
        isPopupNavigation: Boolean = false
    ): MatchResult {
        val reqUri = parseUriSafe(requestUrl) ?: return MatchResult.Allow
        val reqHost = reqUri.host?.lowercase().orEmpty()
        if (reqHost.isEmpty()) return MatchResult.Allow

        val cleanPageHost = pageHost?.lowercase().orEmpty()
        val isThirdParty = cleanPageHost.isNotEmpty() && !isSameSite(reqHost, cleanPageHost)

        // 1. Surrogate JS shims take precedence over hard-blocking so anti-adblock probes succeed
        if (antiAdblockSurrogatesEnabled && !isPopupNavigation) {
            SurrogateProvider.matchSurrogate(requestUrl)?.let {
                return MatchResult.Surrogate(it)
            }
        }

        // 2. Allowlist check first (O(1) host chain + token rules)
        if (!isPopupNavigation && matchesHostChain(reqHost, allowedHosts)) return MatchResult.Allow
        if (isPopupNavigation && (matchesHostChain(reqHost, allowedPopupHosts) || matchesHostChain(reqHost, allowedHosts))) {
            return MatchResult.Allow
        }
        val lowerUrl = requestUrl.lowercase()
        val urlTokens = extractAllTokens(lowerUrl)
        if (matchesIndexedRules(urlTokens, allowTokenRules, allowFallbackRules, lowerUrl, reqHost, cleanPageHost, isThirdParty, resourceType, isPopupNavigation)) {
            return MatchResult.Allow
        }

        // 3. Pure host block checks
        if (isPopupNavigation && matchesHostChain(reqHost, blockedPopupHosts)) {
            return MatchResult.Block("||$reqHost^\$popup", isPopup = true)
        }
        if (matchesHostChain(reqHost, blockedHosts)) {
            return MatchResult.Block("||$reqHost^", isPopup = isPopupNavigation)
        }

        // 4. Token-indexed & fallback network rules
        val matched = findMatchingRule(urlTokens, blockTokenRules, blockFallbackRules, lowerUrl, reqHost, cleanPageHost, isThirdParty, resourceType, isPopupNavigation)
        if (matched != null) {
            return MatchResult.Block(matched.rawPattern, isPopup = matched.isPopupRule || isPopupNavigation)
        }

        return MatchResult.Allow
    }

    fun getCosmeticCssForHost(host: String?, skipBaitTokens: Boolean = true): String {
        val cleanHost = host?.lowercase().orEmpty()
        val excluded = if (cleanHost.isNotEmpty()) collectDomainExcludedSelectors(cleanHost) else emptySet()
        val selectors = LinkedHashSet<String>(minOf(globalCosmeticSelectors.size, MAX_GLOBAL_COSMETIC_SELECTORS) + 32)

        if (cleanHost.isNotEmpty()) {
            var current = cleanHost
            while (current.isNotEmpty()) {
                domainCosmeticInclude[current]?.forEach { sel ->
                    if (sel !in excluded) selectors.add(sel)
                }
                val dot = current.indexOf('.')
                current = if (dot >= 0) current.substring(dot + 1) else ""
            }
        }
        var globalAdded = 0
        for (sel in globalCosmeticSelectors) {
            if (globalAdded >= MAX_GLOBAL_COSMETIC_SELECTORS) break
            if (sel in excluded) continue
            if (skipBaitTokens && isBaitSelector(sel)) continue
            if (selectors.add(sel)) globalAdded++
        }
        if (selectors.isEmpty()) return ""
        return selectors.joinToString(separator = ",") + "{display:none!important;visibility:hidden!important;}"
    }

    private fun collectDomainExcludedSelectors(host: String): Set<String> {
        val result = HashSet<String>()
        var current = host
        while (current.isNotEmpty()) {
            domainCosmeticExclude[current]?.let { result.addAll(it) }
            val dot = current.indexOf('.')
            current = if (dot >= 0) current.substring(dot + 1) else ""
        }
        return result
    }

    private fun isBaitSelector(selector: String): Boolean {
        val lower = selector.lowercase()
        return lower == ".adsbox" || lower == ".pub_300x250" || lower == ".text-ad"
    }

    private fun matchesIndexedRules(
        tokens: List<String>,
        map: Map<String, List<NetworkRule>>,
        fallback: List<NetworkRule>,
        lowerUrl: String,
        reqHost: String,
        pageHost: String,
        isThirdParty: Boolean,
        resourceType: ResourceType,
        isPopup: Boolean
    ): Boolean = findMatchingRule(
        tokens, map, fallback, lowerUrl, reqHost, pageHost, isThirdParty, resourceType, isPopup
    ) != null

    private fun findMatchingRule(
        tokens: List<String>,
        map: Map<String, List<NetworkRule>>,
        fallback: List<NetworkRule>,
        lowerUrl: String,
        reqHost: String,
        pageHost: String,
        isThirdParty: Boolean,
        resourceType: ResourceType,
        isPopup: Boolean
    ): NetworkRule? {
        for (token in tokens) {
            val rules = map[token] ?: continue
            for (rule in rules) {
                if (ruleMatches(rule, lowerUrl, reqHost, pageHost, isThirdParty, resourceType, isPopup)) {
                    return rule
                }
            }
        }
        for (rule in fallback) {
            if (ruleMatches(rule, lowerUrl, reqHost, pageHost, isThirdParty, resourceType, isPopup)) {
                return rule
            }
        }
        return null
    }

    private fun ruleMatches(
        rule: NetworkRule,
        lowerUrl: String,
        reqHost: String,
        pageHost: String,
        isThirdParty: Boolean,
        resourceType: ResourceType,
        isPopup: Boolean
    ): Boolean {
        if (rule.isPopupRule && !isPopup) return false
        if (rule.thirdPartyOnly == true && !isThirdParty) return false
        if (rule.thirdPartyOnly == false && isThirdParty) return false
        if (rule.resourceTypes.isNotEmpty() && resourceType !in rule.resourceTypes) return false

        if (rule.includeDomains.isNotEmpty() && !matchesAnyDomain(pageHost, rule.includeDomains)) return false
        if (rule.excludeDomains.isNotEmpty() && matchesAnyDomain(pageHost, rule.excludeDomains)) return false

        if (rule.domainAnchor != null && !isSubdomainOrExact(reqHost, rule.domainAnchor)) return false

        val regex = rule.regex
        if (regex != null) {
            return regex.containsMatchIn(lowerUrl)
        }
        return rule.needle.isEmpty() || lowerUrl.contains(rule.needle)
    }

    private fun extractAllTokens(text: String): List<String> {
        val tokens = ArrayList<String>(16)
        val sb = StringBuilder()
        for (ch in text) {
            if (ch.isLetterOrDigit()) {
                sb.append(ch)
            } else {
                if (sb.length >= 3) tokens.add(sb.toString())
                sb.setLength(0)
            }
        }
        if (sb.length >= 3) tokens.add(sb.toString())
        return tokens
    }

    private fun matchesHostChain(host: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        var current = host
        while (current.isNotEmpty()) {
            if (current in set) return true
            val dot = current.indexOf('.')
            current = if (dot >= 0) current.substring(dot + 1) else ""
        }
        return false
    }

    private fun matchesAnyDomain(host: String, domains: Set<String>): Boolean {
        if (host.isEmpty()) return false
        for (d in domains) {
            if (isSubdomainOrExact(host, d)) return true
        }
        return false
    }

    private fun isSubdomainOrExact(host: String, target: String): Boolean {
        return host == target || host.endsWith(".$target")
    }

    private fun isSameSite(hostA: String, hostB: String): Boolean {
        val a = baseDomainHeuristic(hostA)
        val b = baseDomainHeuristic(hostB)
        return a == b
    }

    private fun baseDomainHeuristic(host: String): String {
        val parts = host.split('.')
        return if (parts.size >= 2) "${parts[parts.size - 2]}.${parts[parts.size - 1]}" else host
    }

    private fun parseUriSafe(url: String): URI? = runCatching { URI(url) }.getOrNull()

    companion object {
        private const val MAX_GLOBAL_COSMETIC_SELECTORS = 500
        private val COMMON_GENERIC_TOKENS = setOf(
            "http", "https", "www", "com", "net", "org", "html", "htm", "php", "asp", "jsp", "cdn", "static"
        )
    }
}
