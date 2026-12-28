package com.example.common

import kotlinx.serialization.Serializable

@Serializable
data class SearchEngine(
    val id: String,
    val name: String,
    val searchUrlTemplate: String,
    val builtIn: Boolean = true
)

object BuiltInSearchEngines {
    val all = listOf(
        SearchEngine("bing", "Bing", "https://www.bing.com/search?q={searchTerms}"),
        SearchEngine("google", "Google", "https://www.google.com/search?q={searchTerms}"),
        SearchEngine("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q={searchTerms}"),
        SearchEngine("baidu", "百度", "https://www.baidu.com/s?wd={searchTerms}"),
        SearchEngine("so", "360 搜索", "https://www.so.com/s?q={searchTerms}"),
        SearchEngine("sogou", "搜狗", "https://www.sogou.com/web?query={searchTerms}"),
        SearchEngine("sm", "神马", "https://m.sm.cn/s?q={searchTerms}"),
        SearchEngine("brave", "Brave Search", "https://search.brave.com/search?q={searchTerms}"),
        SearchEngine("startpage", "Startpage", "https://www.startpage.com/do/search?query={searchTerms}"),
        SearchEngine("ecosia", "Ecosia", "https://www.ecosia.org/search?q={searchTerms}"),
        SearchEngine("yandex", "Yandex", "https://yandex.com/search/?text={searchTerms}")
    )

    fun findById(id: String, custom: List<SearchEngine> = emptyList()): SearchEngine {
        return (all + custom).find { it.id == id } ?: all.first()
    }
}

@Serializable
data class TranslationProvider(
    val id: String,
    val name: String,
    val pageUrlTemplate: String,
    val textUrlTemplate: String,
    val languageMap: Map<String, String> = emptyMap(),
    val builtIn: Boolean = false
)

@Serializable
data class SpaceData(
    val id: String,
    val name: String,
    val seedHex: String,
    val profileName: String,
    val createdAt: Long,
    val proxyUrl: String = "",
    val searchEngineIdOverride: String? = null,
    val blockWebRtc: Boolean = true,
    val pinHash: String = ""
) {
    val hasLock: Boolean get() = pinHash.isNotBlank()

    companion object {
        const val DEFAULT_SPACE_ID = "default"
        const val DEFAULT_PROFILE_NAME = "Default"
        const val MAX_SPACES = 8
    }
}

@Serializable
data class UserScript(
    val id: String,
    val spaceId: String,
    val name: String,
    val matchPattern: String,
    val runAt: RunAt = RunAt.DOCUMENT_END,
    val enabled: Boolean = true,
    val code: String,
    val updatedAt: Long = System.currentTimeMillis()
) {
    @Serializable
    enum class RunAt { DOCUMENT_START, DOCUMENT_END }
}

@Serializable
data class SiteSettings(
    val host: String,
    val desktopMode: Boolean = false,
    val javascriptEnabled: Boolean = true,
    val loadsImages: Boolean = true,
    val autoplayOverride: Boolean? = null,
    val blockThirdPartyCookiesOverride: Boolean? = null,
    val customUserAgent: String? = null
)

enum class PermissionState { ASK, ALLOW, DENY }

enum class SitePermissionType(val labelZh: String, val labelEn: String) {
    LOCATION("地理位置", "Location"),
    CAMERA("摄像头", "Camera"),
    MICROPHONE("麦克风", "Microphone"),
    NOTIFICATIONS("网页通知", "Notifications")
}

@Serializable
data class SitePermissionEntry(
    val host: String,
    val spaceId: String,
    val location: PermissionState = PermissionState.ASK,
    val camera: PermissionState = PermissionState.ASK,
    val microphone: PermissionState = PermissionState.ASK,
    val notifications: PermissionState = PermissionState.ASK
)

enum class FullscreenOrientation(val id: String) {
    SYSTEM("system"),
    LANDSCAPE("landscape"),
    PORTRAIT("portrait");

    companion object {
        fun fromId(id: String?): FullscreenOrientation = entries.find { it.id == id } ?: LANDSCAPE
    }
}

enum class ExternalAppLaunchMode(val id: String, val labelZh: String) {
    ASK("ask", "每次询问"),
    ALLOW("allow", "始终允许"),
    BLOCK("block", "始终拦截");

    companion object {
        fun fromId(id: String?): ExternalAppLaunchMode = entries.find { it.id == id } ?: ASK
    }
}

enum class GlobalUserAgentMode(val id: String) {
    DEFAULT("default"),
    DESKTOP("desktop"),
    CUSTOM("custom");

    companion object {
        fun fromId(id: String?): GlobalUserAgentMode = entries.find { it.id == id } ?: DEFAULT
    }
}

@Serializable
data class AiProviderConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val model: String,
    val encryptedApiKey: String = "",
    val builtInPreset: Boolean = true
)

@Serializable
data class AiSkill(
    val id: String,
    val name: String,
    val promptTemplate: String,
    val builtIn: Boolean = false
)

enum class SyncProviderType(val id: String) {
    NONE("none"),
    WEBDAV("webdav"),
    PERSONAL_SERVER("self_hosted");

    companion object {
        fun fromId(id: String?): SyncProviderType = entries.find { it.id == id } ?: NONE
    }
}

@Serializable
data class SyncConfig(
    val providerType: SyncProviderType = SyncProviderType.NONE,
    val bookmarkSyncEnabled: Boolean = false,
    val historySyncEnabled: Boolean = false,
    val webdavUrl: String = "",
    val webdavUsername: String = "",
    val encryptedWebdavPassword: String = "",
    val webdavFormat: String = "json", // "json" (CSCI V2) or "xbel" (Floccus compatible)
    val personalServerUrl: String = "",
    val encryptedBearerToken: String = "",
    val deviceId: String = "",
    val lastBookmarkCommitId: String = "",
    val lastSyncTimeMs: Long = 0L,
    val hasPendingChanges: Boolean = false
)

@Serializable
data class AdBlockSubscription(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = false,
    val builtIn: Boolean = true,
    val lastUpdatedMs: Long = 0L,
    val expiresHours: Int = 24,
    val ruleCount: Int = 0
)

@Serializable
data class AdBlockSettings(
    val masterEnabled: Boolean = false,
    val consentAccepted: Boolean = false,
    val autoUpdateEnabled: Boolean = true,
    val subscriptions: List<AdBlockSubscription> = defaultSubscriptions(),
    val customRules: String = "",
    val exceptionHosts: List<String> = emptyList(),
    val totalBlocked: Long = 0L,
    val dailyBlocked: Map<String, Long> = emptyMap()
) {
    companion object {
        fun defaultSubscriptions(): List<AdBlockSubscription> = listOf(
            AdBlockSubscription("easylist", "EasyList", "https://easylist.to/easylist/easylist.txt", enabled = false, builtIn = true),
            AdBlockSubscription("easylist_china", "EasyList China", "https://easylist-downloads.adblockplus.org/easylistchina.txt", enabled = false, builtIn = true),
            AdBlockSubscription("cjx", "CJX's Annoyance", "https://raw.githubusercontent.com/cjx82630/cjxlist/master/cjx-annoyance.txt", enabled = false, builtIn = true),
            AdBlockSubscription("easyprivacy", "EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt", enabled = false, builtIn = true),
            AdBlockSubscription("easylist_cookie", "EasyList Cookie", "https://secure.fanboy.co.nz/fanboy-cookiemonster.txt", enabled = false, builtIn = true),
            AdBlockSubscription("anti_adblock", "Anti-Adblock Filters", "https://easylist-downloads.adblockplus.org/antiadblockfilters.txt", enabled = false, builtIn = true)
        )
    }
}
