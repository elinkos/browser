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
import java.util.concurrent.ConcurrentHashMap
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

/**
 * Non-destructive Immersive-Translate-faithful DOM translator:
 * - NEVER moves or wraps existing child nodes (preserves React/Vue fibers, `>` CSS selectors, flex/grid items, links, icons).
 * - Appends a single `<font class="csci-tr-target" translate="no">` sibling/child with clean scoped CSS.
 * - Covers both semantic text blocks (p/h1-h6/li/blockquote/td/th/dd/dt/figcaption/summary) AND safe leaf text divs/spans/links.
 * - Replace mode safely hides original text nodes via saved WeakMap values without destroying nested links/images/SVGs.
 */
object InPageTranslator {

    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val textCache = ConcurrentHashMap<String, String>()
    private val failedEngineUntilMs = ConcurrentHashMap<String, Long>()
    private const val COOLDOWN_MS = 10 * 60 * 1000L

    @Volatile private var bingIg: String = ""
    @Volatile private var bingIid: String = "translator.5028"
    @Volatile private var bingKey: String = ""
    @Volatile private var bingToken: String = ""
    @Volatile private var bingSessionAtMs: Long = 0L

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

    fun targetLanguageCode(providerId: String = "bing"): String {
        val lang = Locale.getDefault().language.lowercase()
        return if (lang == "zh" || lang.isBlank()) {
            when (providerId) {
                "bing" -> "zh-Hans"
                else -> "zh-CN"
            }
        } else lang
    }

    fun buildEnsureStyleJs(mode: TranslationMode): String {
        val isReplace = mode == TranslationMode.REPLACE
        return """
        (function(){
          try {
            var id = '__csci_tr_style__';
            if (!document.getElementById(id)) {
              var s = document.createElement('style');
              s.id = id;
              s.textContent = [
                'font.csci-tr-target{display:block;margin:0.3em 0 0.08em 0;padding:0.06em 0 0.06em 0.5em;border-left:2px solid rgba(15,118,110,0.65);color:inherit;opacity:0.9;font-size:0.95em;font-weight:400;line-height:1.55;word-break:break-word;white-space:normal;background:transparent;}',
                'font.csci-tr-target.csci-tr-inline{display:inline;margin:0 0 0 0.3em;padding:0;border-left:none;opacity:0.9;}',
                'html.csci-tr-replace font.csci-tr-target{margin:0;padding:0;border-left:none;opacity:1;font-size:inherit;}'
              ].join('\n');
              (document.head || document.documentElement).appendChild(s);
            }
            window.__csciTrMode = ${if (isReplace) "'replace'" else "'bilingual'"};
            window.__csciApplyTextVisibility && window.__csciApplyTextVisibility($isReplace);
            document.documentElement.classList.toggle('csci-tr-replace', $isReplace);
          } catch (e) {}
        })();
        """.trimIndent()
    }

    /**
     * Switches between Bilingual and Replace WITHOUT destroying any element nodes, links, or React fibers.
     */
    fun buildSwitchModeJs(mode: TranslationMode): String {
        val isReplace = mode == TranslationMode.REPLACE
        return """
        (function(){
          try {
            window.__csciTrMode = ${if (isReplace) "'replace'" else "'bilingual'"};
            document.documentElement.classList.toggle('csci-tr-replace', $isReplace);
            if (window.__csciApplyTextVisibility) window.__csciApplyTextVisibility($isReplace);
          } catch (e) {}
        })();
        """.trimIndent()
    }

    val enableScrollAutoTranslateJs: String = """
        (function(){
          try {
            window.__csciAutoTrOn = true;
            if (!window.__csciTextBackups) window.__csciTextBackups = [];
            if (!window.__csciApplyTextVisibility) {
              window.__csciApplyTextVisibility = function(hideOrig) {
                var list = window.__csciTextBackups || [];
                for (var i = 0; i < list.length; i++) {
                  var item = list[i];
                  if (item.node && item.node.nodeType === 3) {
                    item.node.nodeValue = hideOrig ? '' : item.orig;
                  }
                }
              };
            }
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
              }, 380);
            }, { passive: true });
          } catch (e) {}
        })();
    """.trimIndent()

    /**
     * Walks readable paragraphs AND standalone leaf content blocks (GitHub README, Reddit, HN, docs, blogs).
     * Strictly skips nav/header/footer/menu/toolbar/code/pre/flex-rows/buttons so layout never breaks.
     */
    fun buildExtractSegmentsJs(maxBatch: Int = 28): String {
        val targetIsZh = targetLanguageCode("google").startsWith("zh")
        return """
        (function(){
          try {
            window.__csciNextTid = window.__csciNextTid || 1;
            window.__csciMeta = window.__csciMeta || {};
            var blockSel = 'p,h1,h2,h3,h4,h5,h6,blockquote,figcaption,dd,dt,td,th,summary,article li,main li,.markdown-body li';
            var leafSel = 'article div,main div,.markdown-body div,[data-testid="tweetText"],yt-formatted-string';
            var skipClosest = 'script,style,noscript,code,pre,textarea,input,select,svg,button,nav,header,footer,[role="navigation"],[role="menu"],[role="tablist"],[role="toolbar"],[contenteditable="true"],.csci-tr-target';
            var picked = new Set();
            var candidates = [];
            var vh = window.innerHeight || 800;

            function getOwnText(el) {
              var parts = [];
              for (var i = 0; i < el.childNodes.length; i++) {
                var ch = el.childNodes[i];
                if (ch.nodeType === 3) {
                  var v = (ch.nodeValue || '').trim();
                  if (v) parts.push(v);
                } else if (ch.nodeType === 1 && !ch.classList.contains('csci-tr-target')) {
                  var tag = ch.tagName;
                  if (tag === 'A' || tag === 'STRONG' || tag === 'B' || tag === 'EM' || tag === 'I' || tag === 'SPAN' || tag === 'SMALL' || tag === 'MARK' || tag === 'CODE') {
                    var t = (ch.innerText || ch.textContent || '').trim();
                    if (t) parts.push(t);
                  }
                }
              }
              return parts.join(' ').replace(/\s+/g, ' ').trim();
            }

            function consider(el, isLeaf) {
              if (!el || picked.has(el)) return;
              if (el.getAttribute('data-csci-done') === '1') return;
              if (el.closest(skipClosest)) return;
              if (isLeaf && el.children.length > 2) return;
              if (isLeaf && el.querySelector('p,h1,h2,h3,h4,h5,h6,ul,ol,table,div,article,section,img,svg,video,button,input')) return;
              if (!isLeaf && el.tagName === 'LI' && el.querySelector('ul,ol')) {
                // Only use own text before nested list
              } else if (!isLeaf && el.querySelector('p,h1,h2,h3,h4,h5,h6,blockquote,ul,ol,table,pre')) {
                return;
              }
              var cs = window.getComputedStyle(el);
              if (cs.display === 'none' || cs.visibility === 'hidden') return;
              if (cs.display === 'flex' || cs.display === 'inline-flex' || cs.display === 'grid') return;
              if (cs.whiteSpace === 'nowrap' && isLeaf) return;

              var raw = isLeaf ? (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim() : getOwnText(el);
              if (raw.length < (isLeaf ? 10 : 4) || raw.length > 1200) return;
              if (/^[\d\s.,:%+\-/$€¥£@#()\[\]/]+$/.test(raw)) return;
              var rect = el.getBoundingClientRect();
              if (rect.width < 48 || rect.height < 12) return;
              if ($targetIsZh) {
                var zhCount = (raw.match(/[\u4e00-\u9fff]/g) || []).length;
                if (zhCount > 0 && zhCount / raw.length > 0.45) return;
              }
              var inView = rect.bottom >= -120 && rect.top <= vh + 420;
              var dist = inView ? Math.abs(rect.top) : Math.abs(rect.top) + 10000;
              picked.add(el);
              candidates.push({ el: el, txt: raw, dist: dist, inline: (cs.display === 'inline' || cs.display === 'inline-block') });
            }

            var blocks = document.querySelectorAll(blockSel);
            for (var i = 0; i < blocks.length; i++) consider(blocks[i], false);
            var leaves = document.querySelectorAll(leafSel);
            for (var k = 0; k < leaves.length && candidates.length < 240; k++) {
              if (!leaves[k].closest(blockSel)) consider(leaves[k], true);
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
                window.__csciMeta[tid] = { inline: c.inline };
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

    /**
     * NON-DESTRUCTIVE injection: leaves EVERY original DOM node untouched in place!
     * Appends a single `<font class="csci-tr-target" translate="no">` node.
     */
    fun buildApplyBatchJs(translations: Map<Int, String>): String {
        if (translations.isEmpty()) return ""
        val sb = StringBuilder("(function(){try{window.__csciTextBackups=window.__csciTextBackups||[];var m={")
        var first = true
        for ((id, text) in translations) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(id).append("\":\"").append(escapeJsString(text)).append('"')
        }
        sb.append(
            """
            };
            var hideOrig = (window.__csciTrMode === 'replace');
            function backupTextNodes(root) {
              var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, {
                acceptNode: function(n) {
                  if (!n.nodeValue || !n.nodeValue.trim()) return NodeFilter.FILTER_REJECT;
                  if (n.parentElement && n.parentElement.closest('.csci-tr-target,code,pre')) return NodeFilter.FILTER_REJECT;
                  return NodeFilter.FILTER_ACCEPT;
                }
              });
              var node;
              while ((node = walker.nextNode())) {
                if (!node.__csciBackedUp) {
                  node.__csciBackedUp = true;
                  window.__csciTextBackups.push({ node: node, orig: node.nodeValue });
                  if (hideOrig) node.nodeValue = '';
                }
              }
            }
            Object.keys(m).forEach(function(tid){
              var el = document.querySelector('[data-csci-tid="' + tid + '"]');
              if (!el) return;
              var existing = el.querySelector(':scope > font.csci-tr-target');
              if (existing) { existing.textContent = m[tid]; return; }
              backupTextNodes(el);
              var target = document.createElement('font');
              var isInline = window.__csciMeta && window.__csciMeta[tid] && window.__csciMeta[tid].inline;
              target.className = isInline ? 'csci-tr-target csci-tr-inline' : 'csci-tr-target';
              target.setAttribute('translate', 'no');
              target.textContent = m[tid];
              // Insert right before nested ul/ol inside LI if present; otherwise append cleanly
              var nestedList = (el.tagName === 'LI') ? el.querySelector(':scope > ul, :scope > ol') : null;
              if (nestedList) {
                el.insertBefore(target, nestedList);
              } else {
                el.appendChild(target);
              }
            });
            }catch(e){}})();
            """.trimIndent()
        )
        return sb.toString()
    }

    val restoreOriginalJs: String = """
        (function(){
          try {
            window.__csciAutoTrOn = false;
            window.__csciTrMode = 'bilingual';
            document.documentElement.classList.remove('csci-tr-replace');
            if (window.__csciTextBackups) {
              for (var i = 0; i < window.__csciTextBackups.length; i++) {
                var item = window.__csciTextBackups[i];
                if (item.node && item.node.nodeType === 3) {
                  item.node.nodeValue = item.orig;
                  item.node.__csciBackedUp = false;
                }
              }
              window.__csciTextBackups = [];
            }
            document.querySelectorAll('font.csci-tr-target').forEach(function(n){ n.remove(); });
            document.querySelectorAll('[data-csci-done]').forEach(function(n){ n.removeAttribute('data-csci-done'); });
          } catch (e) {}
        })();
    """.trimIndent()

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

        val target = targetLanguageCode(providerId)
        val cached = LinkedHashMap<Int, String>()
        val missing = mutableListOf<TranslatableSegment>()
        for (seg in segments) {
            val hit = textCache["$providerId:$target:${seg.text}"]
            if (hit != null) cached[seg.id] = hit else missing.add(seg)
        }
        if (missing.isEmpty()) {
            val label = when (providerId) {
                "ai" -> "AI 缓存"
                "google" -> "Google 缓存"
                "mymemory" -> "MyMemory 缓存"
                else -> "微软缓存"
            }
            return Result.success(TranslationBatchOutcome(cached, label))
        }

        if (providerId == "ai") {
            return if (!aiConfigured) {
                Result.failure(IllegalStateException("请先在「设置 → AI 助手」开启并配置渠道"))
            } else {
                translateBatchWithAi(aiClient, aiProvider, missing, targetLanguageCode("google"))
                    .map { map ->
                        map.forEach { (id, tr) ->
                            val orig = missing.find { it.id == id }?.text
                            if (orig != null) textCache["$providerId:$target:$orig"] = tr
                        }
                        TranslationBatchOutcome(cached + map, "AI (${aiProvider.name})")
                    }
            }
        }

        val baseOrder = when (providerId) {
            "google" -> listOf("google", "bing", "mymemory")
            "mymemory" -> listOf("mymemory", "bing", "google")
            else -> listOf("bing", "mymemory", "google")
        }
        val order = baseOrder.sortedBy { if (isEngineCoolingDown(it)) 1 else 0 }

        var lastError: Throwable? = null
        for (engine in order) {
            val res = when (engine) {
                "bing" -> translateBatchWithBingWeb(missing, targetLanguageCode("bing"))
                "google" -> translateBatchWithGoogle(missing, targetLanguageCode("google"))
                else -> translateBatchWithMyMemory(missing, targetLanguageCode("mymemory"))
            }
            if (res.isSuccess && res.getOrNull()?.isNotEmpty() == true) {
                markEngineOk(engine)
                val map = res.getOrThrow()
                map.forEach { (id, tr) ->
                    val orig = missing.find { it.id == id }?.text
                    if (orig != null) textCache["$providerId:$target:$orig"] = tr
                }
                val label = when (engine) {
                    "bing" -> "微软翻译"
                    "google" -> "Google"
                    else -> "MyMemory"
                }
                return Result.success(TranslationBatchOutcome(cached + map, label))
            }
            markEngineFailed(engine)
            lastError = res.exceptionOrNull()
        }

        if (aiConfigured) {
            val aiRes = translateBatchWithAi(aiClient, aiProvider, missing, targetLanguageCode("google"))
            if (aiRes.isSuccess && aiRes.getOrNull()?.isNotEmpty() == true) {
                return Result.success(TranslationBatchOutcome(cached + aiRes.getOrThrow(), "AI 回退"))
            }
        }

        return if (cached.isNotEmpty()) {
            Result.success(TranslationBatchOutcome(cached, "缓存"))
        } else {
            Result.failure(lastError ?: IllegalStateException("翻译通道暂不可用，请检查网络或配置 AI 渠道"))
        }
    }

    private suspend fun translateBatchWithBingWeb(
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            ensureBingSession()
            val result = LinkedHashMap<Int, String>()
            val joined = segments.joinToString("\n[[CSCI]]\n") { it.text }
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
                val parts = fullText.split(Regex("""\s*\[\[CSCI]]\s*"""))
                if (parts.size == segments.size) {
                    segments.forEachIndexed { idx, seg ->
                        val tr = parts[idx].trim()
                        if (tr.isNotBlank()) result[seg.id] = tr
                    }
                } else {
                    error("微软翻译分段不匹配")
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
                                for (item in parts) append(item.jsonArray[0].jsonPrimitive.content)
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
        val sys = "翻译为地道${langLabel}。严格按原行号输出`[ID] 译文`，禁止任何解释。"
        val res = aiClient.completeOnce(provider, sys, numbered, temperature = 0.1)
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
