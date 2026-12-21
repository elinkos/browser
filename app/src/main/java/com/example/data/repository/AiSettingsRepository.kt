package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.common.AiProviderConfig
import com.example.common.AiSkill
import com.example.common.LocalSecretCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.aiDataStore: DataStore<Preferences> by preferencesDataStore(name = "csci_ai_settings")

object BuiltInAiPresets {
    val providers = listOf(
        AiProviderConfig("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        AiProviderConfig("kimi", "Kimi (Moonshot)", "https://api.moonshot.cn/v1", "moonshot-v1-8k"),
        AiProviderConfig("glm", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
        AiProviderConfig("qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
        AiProviderConfig("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        AiProviderConfig("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openrouter/auto"),
        AiProviderConfig("ollama", "Ollama (Local)", "http://127.0.0.1:11434/v1", "qwen2.5:7b")
    )

    val skills = listOf(
        AiSkill("summarize", "总结要点", "请用清晰的项目符号总结以下内容的核心观点与关键结论：\n\n{{content}}", builtIn = true),
        AiSkill("translate", "双语翻译", "请将以下内容自然流畅地翻译为中文（若原文已是中文则译为英文），保留专业术语准确性：\n\n{{content}}", builtIn = true),
        AiSkill("polish", "润色改写", "请优化以下文字的表达清晰度、结构与流畅度，保持原意不变：\n\n{{content}}", builtIn = true),
        AiSkill("explain", "深度解释", "请用通俗易懂的语言分步解释以下概念或片段的背景与原理：\n\n{{content}}", builtIn = true)
    )
}

data class AiSettingsState(
    val enabled: Boolean = false,
    val activeProviderId: String = "deepseek",
    val providers: List<AiProviderConfig> = BuiltInAiPresets.providers,
    val skills: List<AiSkill> = BuiltInAiPresets.skills
) {
    val activeProvider: AiProviderConfig
        get() = providers.find { it.id == activeProviderId } ?: providers.first()

    val isConfigured: Boolean
        get() = enabled && (activeProvider.isKeyOptional() || LocalSecretCipher.decrypt(activeProvider.encryptedApiKey).isNotBlank())
}

fun AiProviderConfig.isKeyOptional(): Boolean {
    if (id == "ollama") return true
    val lower = baseUrl.lowercase()
    return lower.contains("://127.0.0.1") ||
        lower.contains("://localhost") ||
        lower.contains("://192.168.") ||
        lower.contains("://10.")
}

class AiSettingsRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val ENABLED = booleanPreferencesKey("ai_enabled")
        val ACTIVE_PROVIDER_ID = stringPreferencesKey("active_provider_id")
        val PROVIDERS_JSON = stringPreferencesKey("providers_json")
        val SKILLS_JSON = stringPreferencesKey("skills_json")
    }

    val state: Flow<AiSettingsState> = context.aiDataStore.data.map { prefs ->
        val savedProviders = prefs[Keys.PROVIDERS_JSON]?.let {
            runCatching { json.decodeFromString<List<AiProviderConfig>>(it) }.getOrNull()
        }
        val providers = if (savedProviders.isNullOrEmpty()) BuiltInAiPresets.providers else savedProviders
        val savedSkills = prefs[Keys.SKILLS_JSON]?.let {
            runCatching { json.decodeFromString<List<AiSkill>>(it) }.getOrNull()
        }
        val skills = if (savedSkills.isNullOrEmpty()) BuiltInAiPresets.skills else savedSkills
        AiSettingsState(
            enabled = prefs[Keys.ENABLED] ?: false,
            activeProviderId = prefs[Keys.ACTIVE_PROVIDER_ID] ?: providers.first().id,
            providers = providers,
            skills = skills
        )
    }

    suspend fun setEnabled(enabled: Boolean) {
        context.aiDataStore.edit { it[Keys.ENABLED] = enabled }
    }

    suspend fun selectProvider(providerId: String) {
        context.aiDataStore.edit { it[Keys.ACTIVE_PROVIDER_ID] = providerId }
    }

    suspend fun updateProvider(
        id: String,
        name: String,
        baseUrl: String,
        model: String,
        plainApiKey: String
    ): String {
        var resolvedId = id
        context.aiDataStore.edit { prefs ->
            val current = decodeProviders(prefs[Keys.PROVIDERS_JSON]).toMutableList()
            val encrypted = if (plainApiKey.isBlank()) "" else LocalSecretCipher.encrypt(plainApiKey.trim())
            val cleanBaseUrl = baseUrl.trim().trimEnd('/')
            val idx = current.indexOfFirst { it.id == id }
            if (idx >= 0) {
                current[idx] = current[idx].copy(
                    name = name.trim().ifEmpty { current[idx].name },
                    baseUrl = cleanBaseUrl,
                    model = model.trim(),
                    encryptedApiKey = encrypted
                )
            } else {
                resolvedId = id.ifBlank { "custom-${UUID.randomUUID().toString().take(8)}" }
                current.add(
                    AiProviderConfig(
                        id = resolvedId,
                        name = name.trim().ifEmpty { "自定义渠道" },
                        baseUrl = cleanBaseUrl,
                        model = model.trim(),
                        encryptedApiKey = encrypted,
                        builtInPreset = false
                    )
                )
                prefs[Keys.ACTIVE_PROVIDER_ID] = resolvedId
            }
            prefs[Keys.PROVIDERS_JSON] = json.encodeToString(current)
        }
        return resolvedId
    }

    suspend fun deleteCustomProvider(providerId: String) {
        context.aiDataStore.edit { prefs ->
            val current = decodeProviders(prefs[Keys.PROVIDERS_JSON])
                .filterNot { !it.builtInPreset && it.id == providerId }
                .ifEmpty { BuiltInAiPresets.providers }
            prefs[Keys.PROVIDERS_JSON] = json.encodeToString(current)
            if (prefs[Keys.ACTIVE_PROVIDER_ID] == providerId) {
                prefs[Keys.ACTIVE_PROVIDER_ID] = current.first().id
            }
        }
    }

    suspend fun addCustomSkill(name: String, promptTemplate: String) {
        if (name.isBlank() || promptTemplate.isBlank()) return
        context.aiDataStore.edit { prefs ->
            val current = decodeSkills(prefs[Keys.SKILLS_JSON]).toMutableList()
            current.add(
                AiSkill(
                    id = "skill-${UUID.randomUUID().toString().take(8)}",
                    name = name.trim(),
                    promptTemplate = promptTemplate.trim(),
                    builtIn = false
                )
            )
            prefs[Keys.SKILLS_JSON] = json.encodeToString(current)
        }
    }

    suspend fun deleteCustomSkill(skillId: String) {
        context.aiDataStore.edit { prefs ->
            val current = decodeSkills(prefs[Keys.SKILLS_JSON]).filterNot { !it.builtIn && it.id == skillId }
            prefs[Keys.SKILLS_JSON] = json.encodeToString(current)
        }
    }

    private fun decodeProviders(raw: String?): List<AiProviderConfig> {
        if (raw.isNullOrBlank()) return BuiltInAiPresets.providers
        return runCatching { json.decodeFromString<List<AiProviderConfig>>(raw) }
            .getOrDefault(BuiltInAiPresets.providers)
            .ifEmpty { BuiltInAiPresets.providers }
    }

    private fun decodeSkills(raw: String?): List<AiSkill> {
        if (raw.isNullOrBlank()) return BuiltInAiPresets.skills
        return runCatching { json.decodeFromString<List<AiSkill>>(raw) }
            .getOrDefault(BuiltInAiPresets.skills)
            .ifEmpty { BuiltInAiPresets.skills }
    }
}
