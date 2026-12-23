package com.example.core.web

import com.example.common.TranslationProvider
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object BuiltInTranslationProviders {
    val google = TranslationProvider(
        id = "google",
        name = "Google 翻译",
        pageUrlTemplate = "https://translate.google.com/translate?sl=auto&tl={lang}&u={url}",
        textUrlTemplate = "https://translate.google.com/?sl=auto&tl={lang}&text={text}&op=translate",
        languageMap = mapOf("zh" to "zh-CN", "en" to "en", "ja" to "ja", "ko" to "ko"),
        builtIn = true
    )

    val bing = TranslationProvider(
        id = "bing",
        name = "Bing 微软翻译",
        pageUrlTemplate = "https://www.translatetheweb.com/?from=auto&to={lang}&a={url}",
        textUrlTemplate = "https://www.bing.com/translator/?from=auto&to={lang}&text={text}",
        languageMap = mapOf("zh" to "zh-Hans", "en" to "en", "ja" to "ja", "ko" to "ko"),
        builtIn = true
    )

    val baidu = TranslationProvider(
        id = "baidu",
        name = "百度翻译",
        pageUrlTemplate = "https://fanyi.baidu.com/transpage?query={url}&from=auto&to={lang}&source=url&render=1",
        textUrlTemplate = "https://fanyi.baidu.com/#auto/{lang}/{text}",
        languageMap = mapOf("zh" to "zh", "en" to "en", "ja" to "jp", "ko" to "kor"),
        builtIn = true
    )

    val yandex = TranslationProvider(
        id = "yandex",
        name = "Yandex Translate",
        pageUrlTemplate = "https://translate.yandex.com/translate?url={url}&lang={lang}",
        textUrlTemplate = "https://translate.yandex.com/?text={text}&lang={lang}",
        languageMap = mapOf("zh" to "zh", "en" to "en", "ja" to "ja", "ko" to "ko"),
        builtIn = true
    )

    val mymemory = TranslationProvider(
        id = "mymemory",
        name = "MyMemory 免费翻译",
        pageUrlTemplate = "",
        textUrlTemplate = "https://mymemory.translated.net/en/zh/{text}",
        languageMap = mapOf("zh" to "zh-CN", "en" to "en", "ja" to "ja", "ko" to "ko"),
        builtIn = true
    )

    val ai = TranslationProvider(
        id = "ai",
        name = "AI 大模型翻译（使用已配渠道）",
        pageUrlTemplate = "",
        textUrlTemplate = "",
        languageMap = mapOf("zh" to "zh-CN", "en" to "en", "ja" to "ja", "ko" to "ko"),
        builtIn = true
    )

    val all = listOf(bing, google, mymemory, ai, baidu, yandex)
}

object TranslationUrls {

    fun targetLanguageCode(provider: TranslationProvider): String {
        val sysLang = Locale.getDefault().language.lowercase()
        val base = if (sysLang == "zh") "zh" else sysLang.ifBlank { "en" }
        return provider.languageMap[base] ?: if (base == "zh" && provider.id == "google") "zh-CN" else base
    }

    fun buildPageTranslationUrl(provider: TranslationProvider, pageUrl: String): String {
        val template = provider.pageUrlTemplate.ifBlank { BuiltInTranslationProviders.google.pageUrlTemplate }
        val activeProvider = if (provider.pageUrlTemplate.isBlank()) BuiltInTranslationProviders.google else provider
        val encodedUrl = URLEncoder.encode(pageUrl, StandardCharsets.UTF_8.name())
        val lang = targetLanguageCode(activeProvider)
        return template
            .replace("{url}", encodedUrl)
            .replace("{lang}", lang)
    }

    fun buildTextTranslationUrl(provider: TranslationProvider, selectedText: String): String {
        val template = provider.textUrlTemplate.ifBlank { BuiltInTranslationProviders.google.textUrlTemplate }
        val activeProvider = if (provider.textUrlTemplate.isBlank()) BuiltInTranslationProviders.google else provider
        val clipped = selectedText.trim().take(1500)
        val encodedText = URLEncoder.encode(clipped, StandardCharsets.UTF_8.name())
        val lang = targetLanguageCode(activeProvider)
        return template
            .replace("{text}", encodedText)
            .replace("{lang}", lang)
    }
}
