package com.example.core.web

import com.example.common.AiProviderConfig
import com.example.services.ai.AiChatClient
import com.example.ui.TranslationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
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

data class TranslationBatchOutcome(
    val translations: Map<Int, String>,
    val usedEngineLabel: String
)

object InPageTranslator {

    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .build()

    // Per-engine circuit breaker: skip engines that recently failed for 10 min so translation never stalls!
    private val failedEngineUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val COOLDOWN_MS = 10 * 60 * 1000L

    private fun isEngineCoolingDown(engine: String): Boolean {
        val until = failedEngineUntilMs[engine] ?: return false
        return System.currentTimeMillis() < until
    }

    private fun markEngineFailed(engine: String) {
        failedEngineUntilMs[engine] = System.currentTimeMillis() + COOLDOWN_MS
    }

    private fun markEngineOk(engine: String) {
        failedEngineUntilMs.remove(engine)
    }

    @Volatile private var bingIg: String = ""
    @Volatile private var bingIid: String = "translator.5028"
    @Volatile private var bingKey: String = ""
    @Volatile private var bingToken: String = ""
    @Volatile private var bingSessionAtMs: Long = 0L

    fun targetLanguageCode(providerId: String = "bing"): String {
        val lang = Locale.getDefault().language.lowercase()
        return if (lang == "zh" || lang.isBlank()) {
            when (providerId) {
                "bing" -> "zh-Hans"
                else -> "zh-CN"
            }
        } else lang
    }

    fun buildExtractSegmentsJs(maxBatch: Int = 60): String {
        val targetIsZh = targetLanguageCode("google").startsWith("zh")
        return """
        (function(){
          try {
            window.__csciOrig = window.__csciOrig || {};
            window.__csciNextTid = window.__csciNextTid || 1;
            var blockSel = 'p,h1,h2,h3,h4,h5,h6,li,blockquote,figcaption,dt,dd,td,th,summary';
            var leafSel = 'article a, main a, article span, main span, article div, main div';
            var nodes = Array.prototype.slice.call(document.querySelectorAll(blockSel));
            var picked = new Set();
            var candidates = [];
            var vh = window.innerHeight || 800;
            function tryAdd(el, isLeaf) {
              if (!el || picked.has(el)) return;
              if (el.getAttribute('data-csci-done') === '1') return;
              if (el.closest('script,style,noscript,code,pre,textarea,input,select,svg,button,[data-csci-tr="1"]')) return;
              if (el.querySelector(blockSel)) return;
              if (isLeaf && el.children.length > 0) return;
              var txt = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
              if (txt.length < (isLeaf ? 6 : 3) || txt.length > 1000) return;
              if (/^[\d\s.,:%+\-/$€¥£@#]+$/.test(txt)) return;
              var rect = el.getBoundingClientRect();
              if (rect.width < 20 || rect.height < 8) return;
              if ($targetIsZh) {
                var zhCount = (txt.match(/[\u4e00-\u9fff]/g) || []).length;
                if (zhCount > 0 && zhCount / txt.length > 0.5) return;
              }
              var inView = rect.bottom >= -120 && rect.top <= vh + 320;
              var dist = inView ? Math.abs(rect.top) : Math.abs(rect.top) + 10000;
              picked.add(el);
              candidates.push({ el: el, txt: txt, dist: dist });
            }
            for (var i = 0; i < nodes.length; i++) tryAdd(nodes[i], false);
            var leaves = document.querySelectorAll(leafSel);
            for (var k = 0; k < leaves.length && candidates.length < 220; k++) {
              var lf = leaves[k];
              if (lf.closest(blockSel)) continue;
              tryAdd(lf, true);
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

    val enableScrollAutoTranslateJs: String = """
        (function(){
          try {
            window.__csciAutoTrOn = true;
            if (window.__csciAutoTrHooked) return;
            window.__csciAutoTrHooked = true;
            var timer = null;
            window.addEventListener('scroll', function(){
              if (!window.__csciAutoTrOn) return;
              if (timer) clearTimeout(timer);
              timer = setTimeout(function(){
                if (window.__csciAutoTrOn && window.CsciTranslateBridge) {
                  window.CsciTranslateBridge.requestMore();
                }
              }, 420);
            }, { passive: true });
          } catch (e) {}
        })();
    """.trimIndent()

    val restoreOriginalJs: String = """
        (function(){
          try {
            window.__csciAutoTrOn = false;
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
    ): Result<TranslationBatchOutcome> {
        if (segments.isEmpty()) return Result.success(TranslationBatchOutcome(emptyMap(), ""))

        if (providerId == "ai") {
            return if (!aiConfigured) {
                Result.failure(IllegalStateException("请先在「设置 → AI 助手」开启并配置渠道"))
            } else {
                translateBatchWithAi(aiClient, aiProvider, segments, targetLanguageCode("google"))
                    .map { TranslationBatchOutcome(it, "AI (${aiProvider.name})") }
            }
        }

        val baseOrder = when (providerId) {
            "google" -> listOf("google", "bing", "mymemory")
            "mymemory" -> listOf("mymemory", "bing", "google")
            else -> listOf("bing", "mymemory", "google")
        }
        // Prioritize engines not in cooldown, keeping failed ones as last fallback
        val order = baseOrder.sortedBy { if (isEngineCoolingDown(it)) 1 else 0 }

        var lastError: Throwable? = null
        for (engine in order) {
            val res = when (engine) {
                "bing" -> translateBatchWithBingWeb(segments, targetLanguageCode("bing"))
                "google" -> translateBatchWithGoogle(segments, targetLanguageCode("google"))
                else -> translateBatchWithMyMemory(segments, targetLanguageCode("mymemory"))
            }
            if (res.isSuccess && res.getOrNull()?.isNotEmpty() == true) {
                markEngineOk(engine)
                val label = when (engine) {
                    "bing" -> "微软翻译"
                    "google" -> "Google"
                    else -> "MyMemory"
                }
                return Result.success(TranslationBatchOutcome(res.getOrThrow(), label))
            }
            markEngineFailed(engine)
            lastError = res.exceptionOrNull()
        }

        // Last resort: if user has AI configured, fall back seamlessly!
        if (aiConfigured) {
            val aiRes = translateBatchWithAi(aiClient, aiProvider, segments, targetLanguageCode("google"))
            if (aiRes.isSuccess && aiRes.getOrNull()?.isNotEmpty() == true) {
                return Result.success(TranslationBatchOutcome(aiRes.getOrThrow(), "AI 回退"))
            }
        }

        return Result.failure(lastError ?: IllegalStateException("所有翻译通道均暂不可用，请检查网络或配置 AI 渠道"))
    }

    /**
     * Direct Bing CN web translator (cn.bing.com/translator + ttranslatev3).
     * Works natively in mainland China without the deprecated edge.microsoft.com/translate/auth (404).
     */
    private suspend fun translateBatchWithBingWeb(
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            ensureBingSession()
            val result = LinkedHashMap<Int, String>()
            val joined = segments.joinToString("\n[[CSCI_SEP]]\n") { it.text }
            val form = FormBody.Builder()
                .add("fromLang", "auto-detect")
                .add("to", targetLang)
                .add("text", joined)
                .add("token", bingToken)
                .add("key", bingKey)
                .build()
            val url = "https://cn.bing.com/ttranslatev3?isVertical=1&IG=$bingIg&IID=$bingIid"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_EDGE_UA)
                .header("Referer", "https://cn.bing.com/translator")
                .post(form)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    bingSessionAtMs = 0L
                    error("微软翻译 HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                val arr = json.parseToJsonElement(body).jsonArray
                val fullText = arr.firstOrNull()
                    ?.jsonObject?.get("translations")
                    ?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("text")
                    ?.jsonPrimitive?.content.orEmpty()
                if (fullText.isBlank()) {
                    bingSessionAtMs = 0L
                    error("微软翻译返回为空")
                }
                val parts = fullText.split(Regex("""\s*\[\[CSCI_SEP]]\s*"""))
                if (parts.size == segments.size) {
                    segments.forEachIndexed { idx, seg ->
                        val tr = parts[idx].trim()
                        if (tr.isNotBlank()) result[seg.id] = tr
                    }
                } else {
                    // Fallback per-segment if delimiter got reformatted
                    for (seg in segments) {
                        val singleForm = FormBody.Builder()
                            .add("fromLang", "auto-detect")
                            .add("to", targetLang)
                            .add("text", seg.text)
                            .add("token", bingToken)
                            .add("key", bingKey)
                            .build()
                        val sReq = Request.Builder()
                            .url(url)
                            .header("User-Agent", DESKTOP_EDGE_UA)
                            .header("Referer", "https://cn.bing.com/translator")
                            .post(singleForm)
                            .build()
                        httpClient.newCall(sReq).execute().use { sr ->
                            if (sr.isSuccessful) {
                                val sBody = sr.body?.string().orEmpty()
                                val sArr = json.parseToJsonElement(sBody).jsonArray
                                val tr = sArr.firstOrNull()
                                    ?.jsonObject?.get("translations")
                                    ?.jsonArray?.firstOrNull()
                                    ?.jsonObject?.get("text")
                                    ?.jsonPrimitive?.content.orEmpty().trim()
                                if (tr.isNotBlank()) result[seg.id] = tr
                            }
                        }
                    }
                }
                result
            }
        }
    }

    private fun ensureBingSession() {
        val now = System.currentTimeMillis()
        if (bingToken.isNotBlank() && bingKey.isNotBlank() && bingIg.isNotBlank() && now - bingSessionAtMs < 12 * 60 * 1000L) {
            return
        }
        val req = Request.Builder()
            .url("https://cn.bing.com/translator")
            .header("User-Agent", DESKTOP_EDGE_UA)
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("获取微软翻译会话失败 HTTP ${resp.code}")
            val html = resp.body?.string().orEmpty()
            val ig = Regex("""IG:"([A-Za-z0-9]+)"""").find(html)?.groupValues?.get(1).orEmpty()
            val iid = Regex("""data-iid="([^"]+)"""").find(html)?.groupValues?.get(1).orEmpty().ifBlank { "translator.5028" }
            val paramsMatch = Regex("""params_AbusePreventionHelper\s*=\s*\[(\d+),"([^"]+)"""").find(html)
            if (paramsMatch == null || ig.isBlank()) {
                error("微软翻译会话解析失败")
            }
            bingIg = ig
            bingIid = iid
            bingKey = paramsMatch.groupValues[1]
            bingToken = paramsMatch.groupValues[2]
            bingSessionAtMs = now
        }
    }

    private suspend fun translateBatchWithGoogle(
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val pairs = coroutineScope {
                segments.map { seg ->
                    async(Dispatchers.IO) {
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
                            if (translated.isNotBlank()) seg.id to translated else null
                        }
                    }
                }.awaitAll()
            }
            LinkedHashMap<Int, String>().apply {
                pairs.filterNotNull().forEach { (id, tr) -> put(id, tr) }
            }
        }
    }

    private suspend fun translateBatchWithMyMemory(
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val pairs = coroutineScope {
                segments.map { seg ->
                    async(Dispatchers.IO) {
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
                            if (tr.isNotBlank() && !tr.startsWith("MYMEMORY WARNING", true)) seg.id to tr else null
                        }
                    }
                }.awaitAll()
            }
            LinkedHashMap<Int, String>().apply {
                pairs.filterNotNull().forEach { (id, tr) -> put(id, tr) }
            }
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

    private const val DESKTOP_EDGE_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"
}
