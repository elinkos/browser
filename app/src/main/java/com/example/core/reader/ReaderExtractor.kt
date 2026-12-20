package com.example.core.reader

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ReaderArticle(
    val title: String = "",
    val byline: String = "",
    val siteName: String = "",
    val paragraphs: List<String> = emptyList(),
    val textLength: Int = 0
)

enum class ReaderTheme(val id: String, val labelZh: String, val labelEn: String) {
    PAPER("paper", "素白", "Paper"),
    SEPIA("sepia", "护眼羊皮", "Sepia"),
    NIGHT("night", "深邃夜间", "Night");

    fun next(): ReaderTheme {
        val idx = (ordinal + 1) % entries.size
        return entries[idx]
    }

    companion object {
        fun fromId(id: String?): ReaderTheme = entries.find { it.id == id } ?: PAPER
    }
}

object ReaderExtractor {

    private val json = Json { ignoreUnknownKeys = true }

    val extractionJs: String = """
        (function() {
          try {
            var title = document.title || '';
            var h1 = document.querySelector('h1');
            if (h1 && h1.innerText && h1.innerText.trim().length > 4) {
              title = h1.innerText.trim();
            }
            var metaAuthor = document.querySelector('meta[name="author"], meta[property="article:author"]');
            var byline = metaAuthor ? (metaAuthor.content || '') : '';
            var metaSite = document.querySelector('meta[property="og:site_name"]');
            var siteName = metaSite ? (metaSite.content || '') : location.hostname;

            var candidates = Array.from(document.querySelectorAll('article, main, [role="main"], .post-content, .article-content, .entry-content, #content, body'));
            var bestNode = document.body;
            var bestScore = -1;
            for (var i = 0; i < candidates.length; i++) {
              var node = candidates[i];
              var text = (node.innerText || '').trim();
              var pCount = node.querySelectorAll('p').length;
              var score = text.length + pCount * 120;
              if (node.tagName === 'ARTICLE' || node.tagName === 'MAIN') score *= 1.3;
              if (score > bestScore) {
                bestScore = score;
                bestNode = node;
              }
            }

            var blocks = Array.from(bestNode.querySelectorAll('h1, h2, h3, p, li, blockquote'));
            var paras = [];
            var seen = new Set();
            for (var j = 0; j < blocks.length; j++) {
              var el = blocks[j];
              if (el.closest('nav, header, footer, aside, .sidebar, .comment, .comments')) continue;
              var t = (el.innerText || '').replace(/\s+/g, ' ').trim();
              if (t.length < 18 && el.tagName !== 'H2' && el.tagName !== 'H3') continue;
              if (!seen.has(t)) {
                seen.add(t);
                var prefix = (el.tagName === 'H2' || el.tagName === 'H3') ? '## ' : (el.tagName === 'BLOCKQUOTE' ? '> ' : '');
                paras.push(prefix + t);
              }
            }
            if (paras.length === 0 && bestNode.innerText) {
              paras = bestNode.innerText.split(/\n+/).map(function(s){ return s.trim(); }).filter(function(s){ return s.length > 20; }).slice(0, 80);
            }
            var totalLen = paras.join('\n').length;
            return JSON.stringify({
              title: title,
              byline: byline,
              siteName: siteName,
              paragraphs: paras.slice(0, 300),
              textLength: totalLen
            });
          } catch (e) {
            return JSON.stringify({ title: document.title || '', paragraphs: [], textLength: 0 });
          }
        })();
    """.trimIndent()

    fun parseResult(rawEval: String?): ReaderArticle? {
        if (rawEval.isNullOrBlank() || rawEval == "null") return null
        val unquoted = if (rawEval.startsWith("\"") && rawEval.endsWith("\"")) {
            runCatching { json.decodeFromString<String>(rawEval) }.getOrNull() ?: return null
        } else {
            rawEval
        }
        return runCatching { json.decodeFromString<ReaderArticle>(unquoted) }.getOrNull()
    }
}
