package com.example.core.web

import java.net.URI

object UserScriptMatcher {

    fun matches(pattern: String, url: String): Boolean {
        val trimmed = pattern.trim()
        if (trimmed.isEmpty() || trimmed == "<all_urls>" || trimmed == "*://*/*") return true
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false

        val regexStr = buildString {
            append("^")
            var i = 0
            while (i < trimmed.length) {
                when (val ch = trimmed[i]) {
                    '*' -> append(".*")
                    '.', '?', '+', '(', ')', '[', ']', '{', '}', '^', '$', '|', '\\' -> append("\\$ch")
                    else -> append(ch)
                }
                i++
            }
            append("$")
        }
        return runCatching { Regex(regexStr, RegexOption.IGNORE_CASE).matches(url) }.getOrDefault(false)
    }
}
