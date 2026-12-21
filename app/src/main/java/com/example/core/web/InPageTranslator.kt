package com.example.core.web

import com.example.common.AiProviderConfig
import com.example.services.ai.AiChatClient
import com.example.ui.TranslationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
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

object InPageTranslator {

    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun targetLanguageCode(): String {
        val lang = Locale.getDefault().language.lowercase()
        return if (lang == "zh") "zh-CN" else lang.ifBlank { "zh-CN" }
    }

    val extractSegmentsJs: String = """
        (function(){
          try {
            window.__csciOrig = window.__csciOrig || {};
            var selector = 'p,h1,h2,h3,h4,h5,h6,li,blockquote,figcaption,dt,dd,td,th';
            var nodes = document.querySelectorAll(selector);
            var out = [];
            var nextId = 1;
            var targetIsZh = '${targetLanguageCode()}'.indexOf('zh') === 0;
            for (var i = 0; i < nodes.length && out.length < 120; i++) {
              var el = nodes[i];
              if (el.closest('script,style,noscript,code,pre,textarea,input,svg,[data-csci-tr="1"]')) continue;
              if (el.querySelector('p,h1,h2,h3,h4,h5,h6,li,blockquote,div > p')) continue;
              var txt = (el.innerText || '').trim();
              if (txt.length < 4 || txt.length > 900) continue;
              var rect = el.getBoundingClientRect();
              if (rect.width === 0 || rect.height === 0) continue;
              if (targetIsZh) {
                var zhCount = (txt.match(/[\u4e00-\u9fff]/g) || []).length;
                if (zhCount > 0 && zhCount / txt.length > 0.55) continue;
              }
              var tid = el.getAttribute('data-csci-tid');
              if (!tid) {
                tid = String(nextId++);
                el.setAttribute('data-csci-tid', tid);
                window.__csciOrig[tid] = el.innerHTML;
              }
              out.push({ id: Number(tid), text: txt });
            }
            return JSON.stringify(out);
          } catch (e) {
            return '[]';
          }
        })();
    """.trimIndent()

    val restoreOriginalJs: String = """
        (function(){
          try {
            document.querySelectorAll('[data-csci-tr="1"]').forEach(function(n){ n.remove(); });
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
                  var span = document.createElement('span');
                  span.setAttribute('data-csci-tr', '1');
                  span.style.cssText = 'display:block;margin-top:0.28em;opacity:0.9;font-size:0.94em;line-height:1.5;border-left:2px solid rgba(18,108,106,0.5);padding-left:0.5em;';
                  span.textContent = "$escaped";
                  el.appendChild(span);
                } else {
                  el.textContent = "$escaped";
                }
              } catch (e) {}
            })();
        """.trimIndent()
    }

    fun parseSegments(rawJsResult: String?): List<TranslatableSegment> {
        val decoded = AiSelectionWebView.decodeJsString(rawJsResult)
        if (decoded.isBlank() || decoded == "[]") return emptyList()
        return runCatching {
            json.decodeFromString<List<TranslatableSegment>>(decoded)
        }.getOrDefault(emptyList())
    }

    suspend fun translateBatchWithAi(
        aiClient: AiChatClient,
        provider: AiProviderConfig,
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> {
        val numbered = segments.joinToString("\n") { "[${it.id}] ${it.text.replace("\n", " ")}" }
        val langLabel = if (targetLang.startsWith("zh")) "简体中文" else targetLang
        val sys = "你是专业网页翻译插件。请将每行 `[ID] 原文` 翻译为自然流畅的${langLabel}，严格保持 `[ID] 译文` 格式，逐行对应，不要输出多余说明。"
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

    suspend fun translateSingleFree(text: String, targetLang: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(text, StandardCharsets.UTF_8.name())
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonArray
                val parts = root[0].jsonArray
                buildString {
                    for (item in parts) {
                        append(item.jsonArray[0].jsonPrimitive.content)
                    }
                }.trim()
            }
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
