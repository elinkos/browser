package com.example.core.web

import com.example.common.AiProviderConfig
import com.example.services.ai.AiChatClient
import com.example.ui.TranslationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class TranslatableSegment(
    val id: Int,
    val text: String
)

@Serializable
data class ExtractionResult(
    val segments: List<TranslatableSegment> = emptyList(),
    val remaining: Int = 0
)

object InPageTranslator {

    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .build()

    @Volatile private var cachedEdgeToken: String = ""
    @Volatile private var cachedEdgeTokenAtMs: Long = 0L

    fun targetLanguageCode(providerId: String = "bing"): String {
        val lang = Locale.getDefault().language.lowercase()
        return if (lang == "zh" || lang.isBlank()) {
            when (providerId) {
                "bing" -> "zh-Hans"
                else -> "zh-CN"
            }
        } else lang
    }

    /**
     * Viewport-first immersive extraction: finds visible readable text blocks,
     * skips already-translated nodes, sorts on-screen nodes first for instant UX.
     */
    fun buildExtractSegmentsJs(maxBatch: Int = 36): String {
        val targetIsZh = targetLanguageCode("google").startsWith("zh")
        return """
        (function(){
          try {
            window.__csciOrig = window.__csciOrig || {};
            window.__csciNextTid = window.__csciNextTid || 1;
            var selector = 'p,h1,h2,h3,h4,h5,h6,li,blockquote,figcaption,dt,dd,td,th,summary';
            var nodes = Array.prototype.slice.call(document.querySelectorAll(selector));
            var candidates = [];
            var vh = window.innerHeight || 800;
            for (var i = 0; i < nodes.length; i++) {
              var el = nodes[i];
              if (el.getAttribute('data-csci-done') === '1') continue;
              if (el.closest('script,style,noscript,code,pre,textarea,input,select,svg,button,[data-csci-tr="1"]')) continue;
              if (el.querySelector('p,h1,h2,h3,h4,h5,h6,li,blockquote,table')) continue;
              var txt = (el.innerText || '').replace(/\s+/g, ' ').trim();
              if (txt.length < 3 || txt.length > 1000) continue;
              if (/^[\d\s.,:%+\-/$€¥£]+$/.test(txt)) continue;
              var rect = el.getBoundingClientRect();
              if (rect.width < 20 || rect.height < 8) continue;
              if ($targetIsZh) {
                var zhCount = (txt.match(/[\u4e00-\u9fff]/g) || []).length;
                if (zhCount > 0 && zhCount / txt.length > 0.5) continue;
              }
              var inView = rect.bottom >= -120 && rect.top <= vh + 240;
              var dist = inView ? Math.abs(rect.top) : Math.abs(rect.top) + 10000;
              candidates.push({ el: el, txt: txt, dist: dist });
            }
            candidates.sort(function(a, b){ return a.dist - b.dist; });
            var take = candidates.slice(0, $maxBatch);
            var out = [];
            for (var j = 0; j < take.length; j++) {
              var c = take[j];
              var tid = c.el.getAttribute('data-csci-tid');
              if (!tid) {
                tid = String(window.__csciNextTid++);
                c.el.setAttribute('data-csci-tid', tid);
                window.__csciOrig[tid] = c.el.innerHTML;
              }
              c.el.setAttribute('data-csci-done', '1');
              out.push({ id: Number(tid), text: c.txt });
            }
            return JSON.stringify({ segments: out, remaining: Math.max(0, candidates.length - take.length) });
          } catch (e) {
            return '{"segments":[],"remaining":0}';
          }
        })();
        """.trimIndent()
    }

    val restoreOriginalJs: String = """
        (function(){
          try {
            document.querySelectorAll('[data-csci-tr="1"]').forEach(function(n){ n.remove(); });
            document.querySelectorAll('[data-csci-done]').forEach(function(n){ n.removeAttribute('data-csci-done'); });
            if (window.__csciOrig) {
              Object.keys(window.__csciOrig).forEach(function(tid){
                var el = document.querySelector('[data-csci-tid="' + tid + '"]');
                if (el) el.innerHTML = window.__csciOrig[tid];
              });
            }
          } catch (e) {}
        })();
    """.trimIndent()

    fun buildApplyTranslationJs(id: Int, translated: String, mode: TranslationMode): String {
        val escaped = escapeJsString(translated)
        val isBilingual = mode == TranslationMode.BILINGUAL
        return """
            (function(){
              try {
                var el = document.querySelector('[data-csci-tid="$id"]');
                if (!el) return;
                if (window.__csciOrig && window.__csciOrig['$id'] !== undefined) {
                  el.innerHTML = window.__csciOrig['$id'];
                }
                if ($isBilingual) {
                  var old = el.querySelector('[data-csci-tr="1"]');
                  if (old) old.remove();
                  var block = document.createElement('span');
                  block.setAttribute('data-csci-tr', '1');
                  block.style.cssText = 'display:block;margin:0.32em 0 0.12em 0;padding:0.12em 0 0.12em 0.55em;border-left:2.5px solid #0F766E;color:inherit;opacity:0.9;font-size:0.95em;font-weight:400;line-height:1.58;letter-spacing:0.01em;';
                  block.textContent = "$escaped";
                  el.appendChild(block);
                } else {
                  el.textContent = "$escaped";
                }
              } catch (e) {}
            })();
        """.trimIndent()
    }

    fun parseExtractionResult(rawJsResult: String?): ExtractionResult {
        val decoded = AiSelectionWebView.decodeJsString(rawJsResult)
        if (decoded.isBlank()) return ExtractionResult()
        return runCatching {
            json.decodeFromString<ExtractionResult>(decoded)
        }.getOrDefault(ExtractionResult())
    }

    suspend fun translateBatch(
        providerId: String,
        segments: List<TranslatableSegment>,
        aiClient: AiChatClient,
        aiProvider: AiProviderConfig,
        aiConfigured: Boolean
    ): Result<Map<Int, String>> {
        if (segments.isEmpty()) return Result.success(emptyMap())
        return when (providerId) {
            "ai" -> {
                if (!aiConfigured) {
                    Result.failure(IllegalStateException("请先在「设置 → AI 助手」开启并配置渠道"))
                } else {
                    translateBatchWithAi(aiClient, aiProvider, segments, targetLanguageCode("google"))
                }
            }
            "google" -> translateBatchWithGoogle(segments, targetLanguageCode("google"))
            "mymemory" -> translateBatchWithMyMemory(segments, targetLanguageCode("mymemory"))
            else -> {
                // "bing", "baidu", "yandex", custom URL fallback -> fast direct Microsoft Edge batch translation
                translateBatchWithBingEdge(segments, targetLanguageCode("bing"))
            }
        }
    }

    /**
     * Free anonymous Microsoft Edge Translator endpoint — works reliably in mainland China & globally,
     * supports real batch JSON arrays (fast!).
     */
    private suspend fun translateBatchWithBingEdge(
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val token = getEdgeAuthToken()
            @Serializable
            data class TextObj(val Text: String)

            val payload = json.encodeToString(segments.map { TextObj(it.text) })
            val url = "https://api-edge.cognitive.microsofttranslator.com/translate?from=&to=$targetLang&api-version=3.0&includeSentenceLength=false"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Content-Type", "application/json; charset=utf-8")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    if (resp.code == 401 || resp.code == 403) {
                        cachedEdgeToken = ""
                        cachedEdgeTokenAtMs = 0L
                    }
                    error("微软翻译 HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                val arr = json.parseToJsonElement(body).jsonArray
                val result = LinkedHashMap<Int, String>()
                segments.forEachIndexed { idx, seg ->
                    val tr = arr.getOrNull(idx)
                        ?.jsonObject?.get("translations")
                        ?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("text")
                        ?.jsonPrimitive?.content
                    if (!tr.isNullOrBlank()) result[seg.id] = tr.trim()
                }
                result
            }
        }
    }

    private fun getEdgeAuthToken(): String {
        val now = System.currentTimeMillis()
        if (cachedEdgeToken.isNotBlank() && now - cachedEdgeTokenAtMs < 6 * 60 * 1000L) {
            return cachedEdgeToken
        }
        val req = Request.Builder()
            .url("https://edge.microsoft.com/translate/auth")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("获取微软翻译令牌失败 HTTP ${resp.code}")
            val token = resp.body?.string().orEmpty().trim()
            if (token.isBlank()) error("微软翻译令牌为空")
            cachedEdgeToken = token
            cachedEdgeTokenAtMs = now
            return token
        }
    }

    private suspend fun translateBatchWithGoogle(
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val result = LinkedHashMap<Int, String>()
            for (seg in segments) {
                val encoded = URLEncoder.encode(seg.text, StandardCharsets.UTF_8.name())
                val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&q=$encoded"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Google 翻译 HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val root = json.parseToJsonElement(body).jsonArray
                    val parts = root[0].jsonArray
                    val translated = buildString {
                        for (item in parts) {
                            append(item.jsonArray[0].jsonPrimitive.content)
                        }
                    }.trim()
                    if (translated.isNotBlank()) result[seg.id] = translated
                }
            }
            result
        }
    }

    private suspend fun translateBatchWithMyMemory(
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val result = LinkedHashMap<Int, String>()
            for (seg in segments) {
                val encoded = URLEncoder.encode(seg.text.take(450), StandardCharsets.UTF_8.name())
                val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=en|$targetLang"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("MyMemory HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val obj = json.parseToJsonElement(body).jsonObject
                    val tr = obj["responseData"]?.jsonObject?.get("translatedText")?.jsonPrimitive?.content.orEmpty().trim()
                    if (tr.isNotBlank()) result[seg.id] = tr
                }
            }
            result
        }
    }

    suspend fun translateBatchWithAi(
        aiClient: AiChatClient,
        provider: AiProviderConfig,
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> {
        val numbered = segments.joinToString("\n") { "[${it.id}] ${it.text.replace("\n", " ")}" }
        val langLabel = if (targetLang.startsWith("zh")) "简体中文" else targetLang
        val sys = "你是专业沉浸式网页翻译插件。请将每行 `[ID] 原文` 翻译为自然地道的${langLabel}，严格保持 `[ID] 译文` 格式，逐行对应，不要输出任何额外说明。"
        val res = aiClient.completeOnce(provider, sys, numbered)
        return res.map { raw ->
            val map = LinkedHashMap<Int, String>()
            val regex = Regex("""^\[(\d+)]\s*(.+)$""")
            raw.lines().forEach { line ->
                val m = regex.find(line.trim())
                if (m != null) {
                    val id = m.groupValues[1].toIntOrNull()
                    val text = m.groupValues[2].trim()
                    if (id != null && text.isNotEmpty()) map[id] = text
                }
            }
            map
        }
    }

    private fun escapeJsString(input: String): String {
        return input
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "")
            .replace("\u2028", "")
            .replace("\u2029", "")
    }
}
