package com.example.core.web

import android.content.Context
import com.example.common.AiProviderConfig
import com.example.services.ai.AiChatClient
import com.example.services.ai.AiChatMessage
import com.example.services.ai.AiStreamEvent
import com.example.ui.TranslationMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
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
 * Immersive-Translate-grade non-destructive translator:
 * 1. Recursive open Shadow DOM traversal + live element registry (`window.__csciElMap`) + per-root scoped `<style>`.
 * 2. Site-specific adapter rules (GitHub, Reddit, X/Twitter, Hacker News, YouTube, StackOverflow, Wikipedia) + generic fallback.
 * 3. True `IntersectionObserver` viewport queue + `MutationObserver` dynamic SPA capture.
 * 4. Character-budget smart batching + streaming AI line-by-line rendering + Bing/Google batching with per-item fallback.
 * 5. Persistent on-disk translation cache (`csci_tr_cache.json`) for instant 0ms re-visits across app restarts.
 */
object InPageTranslator {

    private val json = Json { ignoreUnknownKeys = true }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = com.example.common.SharedHttpClient.base.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .build()

    private val textCache = ConcurrentHashMap<String, String>()
    private val cacheLock = Any()
    @Volatile private var cacheFile: File? = null
    @Volatile private var cacheLoaded: Boolean = false
    @Volatile private var lastCachePersistMs: Long = 0L
    private const val MAX_CACHE_ENTRIES = 3500

    private val failedEngineUntilMs = ConcurrentHashMap<String, Long>()
    private const val COOLDOWN_MS = 45 * 1000L
    private const val BATCH_DELIM = "\n<###>\n"
    private val BATCH_DELIM_REGEX = Regex("""\s*<###>\s*""", RegexOption.IGNORE_CASE)
    private val AI_LINE_REGEX = Regex("""^(?:[-*•]\s*)?[\[【(]?(\d+)[\]】).:：]\s*(.+)$""")

    private val bingSessionLock = Any()
    @Volatile private var bingIg: String = ""
    @Volatile private var bingIid: String = "translator.5028"
    @Volatile private var bingKey: String = ""
    @Volatile private var bingToken: String = ""
    @Volatile private var bingSessionAtMs: Long = 0L

    fun initDiskCache(context: Context) {
        if (cacheLoaded) return
        cacheFile = File(context.applicationContext.cacheDir, "csci_tr_cache.json")
        cacheLoaded = true
        ioScope.launch {
            runCatching {
                val f = cacheFile ?: return@launch
                if (!f.exists()) return@launch
                val raw = f.readText(Charsets.UTF_8)
                if (raw.isBlank()) return@launch
                val loaded = json.decodeFromString<Map<String, String>>(raw)
                loaded.entries.take(MAX_CACHE_ENTRIES).forEach { (k, v) ->
                    textCache.putIfAbsent(k, v)
                }
            }
        }
    }

    private fun putCache(key: String, value: String) {
        if (key.length > 1600 || value.isBlank()) return
        textCache[key] = value
        schedulePersistCache()
    }

    private fun schedulePersistCache(force: Boolean = false) {
        val f = cacheFile ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastCachePersistMs < 4000L) return
        lastCachePersistMs = now
        ioScope.launch {
            synchronized(cacheLock) {
                runCatching {
                    val entries = textCache.entries.toList()
                    val snapshot = if (entries.size > MAX_CACHE_ENTRIES) {
                        entries.takeLast(MAX_CACHE_ENTRIES).associate { it.key to it.value }
                    } else {
                        entries.associate { it.key to it.value }
                    }
                    val tmp = File(f.parentFile, "${f.name}.tmp")
                    tmp.writeText(json.encodeToString(snapshot), Charsets.UTF_8)
                    if (!tmp.renameTo(f)) {
                        tmp.copyTo(f, overwrite = true)
                        tmp.delete()
                    }
                }
            }
        }
    }

    /**
     * Packs segments into batches bounded by BOTH max item count and max character count
     * so one huge paragraph never stalls an entire batch.
     */
    fun packBatches(segments: List<TranslatableSegment>, providerId: String): List<List<TranslatableSegment>> {
        val (maxItems, maxChars) = when (providerId) {
            "ai" -> 6 to 1500
            "mymemory" -> 4 to 550
            "google" -> 12 to 2600
            else -> 10 to 2400
        }
        val out = mutableListOf<List<TranslatableSegment>>()
        var cur = mutableListOf<TranslatableSegment>()
        var curChars = 0
        for (seg in segments) {
            val len = seg.text.length
            if (cur.isNotEmpty() && (cur.size >= maxItems || curChars + len > maxChars)) {
                out.add(cur)
                cur = mutableListOf()
                curChars = 0
            }
            cur.add(seg)
            curChars += len
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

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
            window.__csciTrCss = [
              'font.csci-tr-target{display:block;margin:0.28em 0 0.08em 0;padding:0.05em 0 0.05em 0.48em;border-left:2px solid rgba(15,118,110,0.68);color:inherit;opacity:0.92;font-size:0.95em;font-weight:400;line-height:1.55;word-break:break-word;white-space:normal;background:transparent;}',
              'font.csci-tr-target.csci-tr-inline{display:inline;margin:0 0 0 0.28em;padding:0;border-left:none;opacity:0.92;}',
              ':host(.csci-tr-replace) font.csci-tr-target, html.csci-tr-replace font.csci-tr-target{margin:0;padding:0;border-left:none;opacity:1;font-size:inherit;}'
            ].join('\n');
            window.__csciEnsureRootStyle = function(root){
              if (!root || (root.getElementById && root.getElementById('__csci_tr_style__'))) return;
              if (root.querySelector && root.querySelector('#__csci_tr_style__')) return;
              var s = document.createElement('style');
              s.id = '__csci_tr_style__';
              s.textContent = window.__csciTrCss;
              var host = (root === document) ? (document.head || document.documentElement) : root;
              if (host) host.appendChild(s);
            };
            window.__csciEnsureRootStyle(document);
            window.__csciTrMode = ${if (isReplace) "'replace'" else "'bilingual'"};
            window.__csciStyledRoots = window.__csciStyledRoots || [];
            document.documentElement.classList.toggle('csci-tr-replace', $isReplace);
            for (var r = 0; r < window.__csciStyledRoots.length; r++) {
              var sr = window.__csciStyledRoots[r];
              if (sr && sr.host) sr.host.classList.toggle('csci-tr-replace', $isReplace);
            }
            window.__csciApplyTextVisibility && window.__csciApplyTextVisibility($isReplace);
          } catch (e) {}
        })();
        """.trimIndent()
    }

    fun buildSwitchModeJs(mode: TranslationMode): String {
        val isReplace = mode == TranslationMode.REPLACE
        return """
        (function(){
          try {
            window.__csciTrMode = ${if (isReplace) "'replace'" else "'bilingual'"};
            document.documentElement.classList.toggle('csci-tr-replace', $isReplace);
            var roots = window.__csciStyledRoots || [];
            for (var r = 0; r < roots.length; r++) {
              if (roots[r] && roots[r].host) roots[r].host.classList.toggle('csci-tr-replace', $isReplace);
            }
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
            if (!window.__csciElMap) window.__csciElMap = {};
            if (!window.__csciVisibleQueue) window.__csciVisibleQueue = [];
            if (!window.__csciObservedSet) window.__csciObservedSet = new WeakSet();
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
            window.__csciPingTranslate = function(delayMs) {
              if (!window.__csciAutoTrOn) return;
              if (timer) clearTimeout(timer);
              timer = setTimeout(function(){
                if (window.__csciAutoTrOn && window.CsciTranslateBridge) {
                  window.CsciTranslateBridge.requestMore();
                }
              }, delayMs || 220);
            };
            if (window.IntersectionObserver) {
              window.__csciIo = new IntersectionObserver(function(entries){
                if (!window.__csciAutoTrOn) return;
                var added = false;
                for (var i = 0; i < entries.length; i++) {
                  var ent = entries[i];
                  if (!ent.isIntersecting) continue;
                  var el = ent.target;
                  if (el.getAttribute('data-csci-done') === '1' || el.getAttribute('data-csci-inflight') === '1') {
                    window.__csciIo.unobserve(el);
                    continue;
                  }
                  var tid = el.getAttribute('data-csci-tid');
                  if (tid && window.__csciVisibleQueue.indexOf(tid) < 0) {
                    window.__csciVisibleQueue.push(tid);
                    added = true;
                  }
                  window.__csciIo.unobserve(el);
                }
                if (added) window.__csciPingTranslate(120);
              }, { rootMargin: '320px 0px 380px 0px', threshold: 0.01 });
            }
            window.addEventListener('scroll', function(){ window.__csciPingTranslate(260); }, { passive: true });
            window.addEventListener('resize', function(){ window.__csciPingTranslate(260); }, { passive: true });
            var mutTimer = null;
            if (window.MutationObserver && document.body) {
              window.__csciTrObs = new MutationObserver(function(muts){
                if (!window.__csciAutoTrOn || mutTimer) return;
                var meaningful = false;
                for (var i = 0; i < muts.length; i++) {
                  var t = muts[i].target;
                  if (t && t.closest && t.closest('.csci-tr-target')) continue;
                  var added = muts[i].addedNodes;
                  if (added && added.length > 0) {
                    for (var j = 0; j < added.length; j++) {
                      var txt = (added[j].textContent || '').trim();
                      if (txt.length >= 12) { meaningful = true; break; }
                    }
                    if (meaningful) break;
                  }
                }
                if (meaningful) {
                  mutTimer = setTimeout(function(){
                    mutTimer = null;
                    window.__csciPingTranslate(260);
                  }, 1200);
                }
              });
              window.__csciTrObs.observe(document.body, { childList: true, subtree: true });
            }
          } catch (e) {}
        })();
    """.trimIndent()

    /**
     * Deep extractor with:
     * - Site-specific rules (GitHub, Reddit, X/Twitter, Hacker News, YouTube, StackOverflow, Wikipedia)
     * - Recursive open Shadow DOM traversal
     * - IntersectionObserver viewport-first queueing
     * - Live element map (`window.__csciElMap[tid]`) so Shadow DOM nodes are always reachable!
     */
    fun buildExtractSegmentsJs(maxBatch: Int = 22): String {
        val targetIsZh = targetLanguageCode("google").startsWith("zh")
        return """
        (function(){
          try {
            window.__csciNextTid = window.__csciNextTid || 1;
            window.__csciMeta = window.__csciMeta || {};
            window.__csciElMap = window.__csciElMap || {};
            window.__csciVisibleQueue = window.__csciVisibleQueue || [];
            window.__csciObservedSet = window.__csciObservedSet || new WeakSet();
            window.__csciStyledRoots = window.__csciStyledRoots || [];

            var host = (location.hostname || '').toLowerCase();
            var siteRules = [
              { match: /(^|\.)github\.com$/, sel: '.markdown-body p,.markdown-body li,.markdown-body h1,.markdown-body h2,.markdown-body h3,.markdown-body h4,.markdown-body td,.comment-body p,.comment-body li,.js-issue-title,[data-testid="issue-title"],.f4.my-3', skip: '.blob-code,.highlight,.react-code-text,.commit-tease,.file-navigation,.js-repo-nav,.UnderlineNav,.js-file-line' },
              { match: /(^|\.)reddit\.com$/, sel: 'h1,h2,h3,[slot="title"],[slot="text-body"] p,[slot="comment"] p,shreddit-comment p,.md p,.RichTextJSON-root p', skip: 'faceplate-timeago,.author-name-meta,[data-testid="comment_author_link"]' },
              { match: /(^|\.)(x|twitter)\.com$/, sel: '[data-testid="tweetText"],[data-testid="UserDescription"],[data-testid="card.layoutLarge.detail"] span', skip: '[data-testid="User-Name"],time' },
              { match: /news\.ycombinator\.com$/, sel: '.titleline > a,.commtext,.toptext', skip: '.sitebit,.subline,.pagetop,.hnuser' },
              { match: /(^|\.)youtube\.com$/, sel: '#video-title,yt-formatted-string#content-text,#description-inline-expander yt-attributed-string,h1.ytd-watch-metadata yt-formatted-string', skip: '#channel-name,#metadata-line' },
              { match: /(^|\.)(stackoverflow|stackexchange)\.com$/, sel: '.s-prose p,.s-prose li,.s-prose h1,.s-prose h2,.s-prose h3,.s-prose h4,.question-hyperlink,.comment-copy', skip: '.s-code-block,.post-tag,.user-details' },
              { match: /(^|\.)wikipedia\.org$/, sel: '#mw-content-text .mw-parser-output > p,#mw-content-text li,#mw-content-text h2,#mw-content-text h3,.mw-page-title-main', skip: '.mw-editsection,.reference,.navbox,.reflist,.thumbcaption .magnify' }
            ];
            var activeRule = null;
            for (var rIdx = 0; rIdx < siteRules.length; rIdx++) {
              if (siteRules[rIdx].match.test(host)) { activeRule = siteRules[rIdx]; break; }
            }

            var baseSkip = 'script,style,noscript,code,pre,textarea,input,select,svg,button,nav,header,footer,[role="navigation"],[role="menu"],[role="tablist"],[role="toolbar"],[contenteditable="true"],.csci-tr-target';
            var skipClosest = activeRule ? (baseSkip + ',' + activeRule.skip) : baseSkip;
            var blockSel = activeRule ? (activeRule.sel + ',p,h1,h2,h3,h4,h5,h6,li,blockquote,figcaption,dd,dt,td,th,summary,caption') : 'p,h1,h2,h3,h4,h5,h6,li,blockquote,figcaption,dd,dt,td,th,summary,caption';
            var leafSel = 'article div,main div,section div,.markdown-body div,[data-testid="tweetText"],yt-formatted-string,div.title,span.titleline,.commtext,.comment,a.title';

            // Collect document + all reachable open Shadow DOM roots (skip heavy SVG/script subtrees)
            var roots = [document];
            function collectShadowRoots(root, depth) {
              if (!root || depth > 4 || roots.length > 60) return;
              var all = root.querySelectorAll ? root.querySelectorAll('*:not(script):not(style):not(svg):not(path):not(noscript):not(iframe):not(img):not(br):not(hr)') : [];
              for (var i = 0; i < all.length && roots.length <= 60; i++) {
                var sr = all[i].shadowRoot;
                if (sr) {
                  roots.push(sr);
                  collectShadowRoots(sr, depth + 1);
                }
              }
            }
            collectShadowRoots(document, 0);

            function getOwnText(el) {
              var parts = [];
              for (var i = 0; i < el.childNodes.length; i++) {
                var ch = el.childNodes[i];
                if (ch.nodeType === 3) {
                  var v = (ch.nodeValue || '').trim();
                  if (v) parts.push(v);
                } else if (ch.nodeType === 1 && !ch.classList.contains('csci-tr-target')) {
                  var tag = ch.tagName;
                  if (tag === 'A' || tag === 'STRONG' || tag === 'B' || tag === 'EM' || tag === 'I' || tag === 'SPAN' || tag === 'SMALL' || tag === 'MARK' || tag === 'CODE' || tag === 'ABBR' || tag === 'TIME') {
                    var t = (ch.innerText || ch.textContent || '').trim();
                    if (t) parts.push(t);
                  }
                }
              }
              return parts.join(' ').replace(/\s+/g, ' ').trim();
            }

            function hasBlockChild(el) {
              return !!el.querySelector('p,h1,h2,h3,h4,h5,h6,blockquote,ul,ol,table,pre,article,section,div');
            }

            var picked = new Set();
            var candidates = [];
            var vh = window.innerHeight || 800;

            function consider(el, root, isLeaf) {
              if (!el || picked.has(el)) return;
              if (el.getAttribute('data-csci-done') === '1' || el.getAttribute('data-csci-inflight') === '1') return;
              if (el.closest && el.closest(skipClosest)) return;
              if (el.getAttribute('translate') === 'no' || (el.classList && el.classList.contains('notranslate'))) return;

              var isSiteDirect = activeRule && el.matches && el.matches(activeRule.sel);
              if (isLeaf && !isSiteDirect) {
                if (el.children.length > 3) return;
                if (el.querySelector('p,h1,h2,h3,h4,h5,h6,ul,ol,table,div,article,section,img,svg,video,button,input')) return;
              } else if (el.tagName === 'LI') {
                if (el.querySelector('p,blockquote,table,pre,div')) return;
              } else if (!isSiteDirect && hasBlockChild(el)) {
                return;
              }

              var cs = window.getComputedStyle(el);
              if (cs.display === 'none' || cs.visibility === 'hidden') return;
              if (!isSiteDirect && cs.display === 'grid') return;
              if (!isSiteDirect && (cs.display === 'flex' || cs.display === 'inline-flex') && isLeaf && el.children.length > 1) return;

              var raw = (isLeaf || isSiteDirect) ? (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim() : getOwnText(el);
              if (raw.length < 3 || raw.length > 1400) return;
              if (/^[\d\s.,:%+\-/$€¥£@#()\[\]/|~_*]+$/.test(raw)) return;
              if (/^https?:\/\/\S+$/i.test(raw)) return;

              var rect = el.getBoundingClientRect();
              if (rect.width < 20 || rect.height < 10) return;
              if ($targetIsZh) {
                var zhCount = (raw.match(/[\u4e00-\u9fff]/g) || []).length;
                if (zhCount > 0 && zhCount / raw.length > 0.45) return;
              }

              var tid = el.getAttribute('data-csci-tid');
              if (!tid) {
                tid = String(window.__csciNextTid++);
                el.setAttribute('data-csci-tid', tid);
                window.__csciElMap[tid] = el;
                window.__csciMeta[tid] = {
                  inline: (cs.display === 'inline' || cs.display === 'inline-block' || el.tagName === 'SPAN' || el.tagName === 'A'),
                  root: root
                };
              }
              if (window.__csciIo && !window.__csciObservedSet.has(el)) {
                window.__csciObservedSet.add(el);
                window.__csciIo.observe(el);
              }
              var inView = rect.bottom >= -200 && rect.top <= vh + 500;
              var qBonus = (window.__csciVisibleQueue.indexOf(tid) >= 0) ? -50000 : 0;
              var dist = qBonus + (inView ? Math.abs(rect.top) : Math.abs(rect.top) + 10000);
              picked.add(el);
              candidates.push({ el: el, tid: tid, txt: raw, dist: dist });
            }

            for (var ri = 0; ri < roots.length; ri++) {
              var rt = roots[ri];
              if (!rt.querySelectorAll) continue;
              var blocks = rt.querySelectorAll(blockSel);
              for (var i = 0; i < blocks.length && candidates.length < 400; i++) consider(blocks[i], rt, false);
              var leaves = rt.querySelectorAll(leafSel);
              for (var k = 0; k < leaves.length && candidates.length < 420; k++) {
                if (!leaves[k].closest || !leaves[k].closest(blockSel)) consider(leaves[k], rt, true);
              }
            }

            candidates.sort(function(a, b){ return a.dist - b.dist; });
            var take = candidates.slice(0, $maxBatch);
            var out = [];
            for (var j = 0; j < take.length; j++) {
              var c = take[j];
              c.el.setAttribute('data-csci-inflight', '1');
              var qi = window.__csciVisibleQueue.indexOf(c.tid);
              if (qi >= 0) window.__csciVisibleQueue.splice(qi, 1);
              out.push({ id: Number(c.tid), text: c.txt });
            }
            return JSON.stringify({ segments: out, remaining: Math.max(0, candidates.length - take.length) });
          } catch (e) {
            return '{"segments":[],"remaining":0}';
          }
        })();
        """.trimIndent()
    }

    /**
     * Releases `data-csci-inflight` using `window.__csciElMap` so even Shadow DOM elements retry!
     */
    fun buildReleaseInflightJs(ids: Collection<Int>): String {
        if (ids.isEmpty()) return ""
        val joined = ids.joinToString(",")
        return """
        (function(){
          try {
            var ids = [$joined];
            for (var i = 0; i < ids.length; i++) {
              var el = (window.__csciElMap && window.__csciElMap[ids[i]]) || document.querySelector('[data-csci-tid="' + ids[i] + '"]');
              if (el && el.getAttribute('data-csci-done') !== '1') {
                el.removeAttribute('data-csci-inflight');
              }
            }
          } catch (e) {}
        })();
        """.trimIndent()
    }

    /**
     * NON-DESTRUCTIVE injection working across BOTH light DOM and nested open Shadow DOM!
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
              var meta = window.__csciMeta && window.__csciMeta[tid];
              var el = (window.__csciElMap && window.__csciElMap[tid]) || document.querySelector('[data-csci-tid="' + tid + '"]');
              if (!el) return;
              if (meta && meta.root && meta.root !== document && window.__csciEnsureRootStyle) {
                window.__csciEnsureRootStyle(meta.root);
                if (window.__csciStyledRoots && window.__csciStyledRoots.indexOf(meta.root) < 0) {
                  window.__csciStyledRoots.push(meta.root);
                  if (meta.root.host) meta.root.host.classList.toggle('csci-tr-replace', hideOrig);
                }
              }
              el.removeAttribute('data-csci-inflight');
              el.setAttribute('data-csci-done', '1');
              var existing = el.querySelector(':scope > font.csci-tr-target');
              if (existing) { existing.textContent = m[tid]; return; }
              backupTextNodes(el);
              var target = document.createElement('font');
              var isInline = meta && meta.inline;
              target.className = isInline ? 'csci-tr-target csci-tr-inline' : 'csci-tr-target';
              target.setAttribute('translate', 'no');
              target.textContent = m[tid];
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
            window.__csciVisibleQueue = [];
            if (window.__csciIo) { try { window.__csciIo.disconnect(); } catch(_){} }
            if (window.__csciTrObs) { try { window.__csciTrObs.disconnect(); } catch(_){} }
            window.__csciAutoTrHooked = false;
            document.documentElement.classList.remove('csci-tr-replace');
            var roots = window.__csciStyledRoots || [];
            for (var r = 0; r < roots.length; r++) {
              if (roots[r] && roots[r].host) roots[r].host.classList.remove('csci-tr-replace');
            }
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
            if (window.__csciElMap) {
              Object.keys(window.__csciElMap).forEach(function(tid){
                var el = window.__csciElMap[tid];
                if (!el) return;
                el.querySelectorAll(':scope > font.csci-tr-target').forEach(function(n){ n.remove(); });
                el.removeAttribute('data-csci-done');
                el.removeAttribute('data-csci-inflight');
              });
            }
            document.querySelectorAll('font.csci-tr-target').forEach(function(n){ n.remove(); });
            document.querySelectorAll('[data-csci-done]').forEach(function(n){ n.removeAttribute('data-csci-done'); });
            document.querySelectorAll('[data-csci-inflight]').forEach(function(n){ n.removeAttribute('data-csci-inflight'); });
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

    suspend fun translateBatchStreaming(
        providerId: String,
        segments: List<TranslatableSegment>,
        aiClient: AiChatClient,
        aiProvider: AiProviderConfig,
        aiConfigured: Boolean,
        isIncognito: Boolean = false,
        onSegmentReady: suspend (id: Int, translated: String, engineLabel: String) -> Unit
    ): Result<TranslationBatchOutcome> {
        if (segments.isEmpty()) return Result.success(TranslationBatchOutcome(emptyMap(), ""))

        val target = targetLanguageCode(providerId)
        val cached = LinkedHashMap<Int, String>()
        val missing = mutableListOf<TranslatableSegment>()
        for (seg in segments) {
            val hit = textCache["$providerId:$target:${seg.text}"]
            if (hit != null) {
                cached[seg.id] = hit
                onSegmentReady(seg.id, hit, "${engineDisplayLabel(providerId)} 缓存")
            } else {
                missing.add(seg)
            }
        }
        if (missing.isEmpty()) {
            return Result.success(TranslationBatchOutcome(cached, "${engineDisplayLabel(providerId)} 缓存"))
        }

        if (providerId == "ai") {
            if (!aiConfigured) {
                return Result.failure(IllegalStateException("请先在「设置 → AI 助手」开启并配置渠道"))
            }
            val label = "AI (${aiProvider.name})"
            val streamRes = translateBatchWithAiStreaming(
                aiClient = aiClient,
                provider = aiProvider,
                segments = missing,
                targetLang = targetLanguageCode("google"),
                onLineReady = { id, tr ->
                    val orig = missing.find { it.id == id }?.text
                    if (orig != null && !isIncognito) putCache("$providerId:$target:$orig", tr)
                    onSegmentReady(id, tr, label)
                }
            )
            return streamRes.map { map ->
                TranslationBatchOutcome(cached + map, label)
            }
        }

        val baseOrder = when (providerId) {
            "google" -> listOf("google", "bing", "mymemory")
            "mymemory" -> listOf("mymemory", "bing", "google")
            else -> listOf("bing", "google", "mymemory")
        }
        val order = baseOrder.sortedBy { if (isEngineCoolingDown(it)) 1 else 0 }

        var lastError: Throwable? = null
        val accumulated = LinkedHashMap<Int, String>(cached)
        var remaining = missing.toList()
        var lastLabel = engineDisplayLabel(providerId)

        for (engine in order) {
            if (remaining.isEmpty()) break
            val res = when (engine) {
                "bing" -> translateBatchWithBingWeb(remaining, targetLanguageCode("bing"))
                "google" -> translateBatchWithGoogle(remaining, targetLanguageCode("google"))
                else -> translateBatchWithMyMemory(remaining, targetLanguageCode("mymemory"))
            }
            val map = res.getOrNull()
            if (!map.isNullOrEmpty()) {
                markEngineOk(engine)
                lastLabel = engineDisplayLabel(engine)
                for ((id, tr) in map) {
                    val orig = remaining.find { it.id == id }?.text
                    if (orig != null && !isIncognito) putCache("$providerId:$target:$orig", tr)
                    accumulated[id] = tr
                    onSegmentReady(id, tr, lastLabel)
                }
                remaining = remaining.filterNot { it.id in map.keys }
                if (remaining.isEmpty()) {
                    return Result.success(TranslationBatchOutcome(accumulated, lastLabel))
                }
            } else {
                val errMsg = res.exceptionOrNull()?.message.orEmpty()
                if (errMsg.isNotBlank() && !errMsg.contains("分段")) {
                    markEngineFailed(engine)
                }
                lastError = res.exceptionOrNull()
            }
        }

        if (remaining.isNotEmpty() && aiConfigured) {
            val aiLabel = "AI 回退"
            val aiRes = translateBatchWithAiStreaming(
                aiClient = aiClient,
                provider = aiProvider,
                segments = remaining,
                targetLang = targetLanguageCode("google"),
                onLineReady = { id, tr ->
                    val orig = remaining.find { it.id == id }?.text
                    if (orig != null && !isIncognito) putCache("$providerId:$target:$orig", tr)
                    onSegmentReady(id, tr, aiLabel)
                }
            )
            aiRes.getOrNull()?.forEach { (id, tr) -> accumulated[id] = tr }
            if (accumulated.size > cached.size) {
                lastLabel = aiLabel
            }
        }

        return if (accumulated.isNotEmpty()) {
            Result.success(TranslationBatchOutcome(accumulated, lastLabel))
        } else {
            Result.failure(lastError ?: IllegalStateException("翻译通道暂不可用，请检查网络或配置 AI 渠道"))
        }
    }

    private fun engineDisplayLabel(engine: String): String = when (engine) {
        "bing" -> "微软翻译"
        "google" -> "Google"
        "mymemory" -> "MyMemory"
        "ai" -> "AI"
        else -> "微软翻译"
    }

    private suspend fun translateBatchWithBingWeb(
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            ensureBingSession()
            val result = LinkedHashMap<Int, String>()
            if (segments.size > 1) {
                val joined = segments.joinToString(BATCH_DELIM) { it.text }
                val batchText = runCatching { callBingTranslateApi(joined, targetLang) }.getOrNull()
                if (!batchText.isNullOrBlank()) {
                    val parts = batchText.split(BATCH_DELIM_REGEX)
                    if (parts.size == segments.size) {
                        segments.forEachIndexed { idx, seg ->
                            val tr = parts[idx].trim()
                            if (tr.isNotBlank()) result[seg.id] = tr
                        }
                        if (result.isNotEmpty()) return@runCatching result
                    }
                }
            }
            val sem = Semaphore(4)
            val pairs = coroutineScope {
                segments.map { seg ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            runCatching {
                                val tr = callBingTranslateApi(seg.text, targetLang).trim()
                                if (tr.isNotBlank()) seg.id to tr else null
                            }.getOrNull()
                        }
                    }
                }.awaitAll()
            }
            pairs.filterNotNull().forEach { (id, tr) -> result[id] = tr }
            if (result.isEmpty()) error("微软翻译返回为空")
            result
        }
    }

    private fun callBingTranslateApi(text: String, targetLang: String): String {
        val form = FormBody.Builder()
            .add("fromLang", "auto-detect")
            .add("to", targetLang)
            .add("text", text)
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
            return fullText
        }
    }

    private fun ensureBingSession() {
        val now = System.currentTimeMillis()
        if (bingToken.isNotBlank() && bingKey.isNotBlank() && bingIg.isNotBlank() && now - bingSessionAtMs < 12 * 60 * 1000L) {
            return
        }
        synchronized(bingSessionLock) {
            val now2 = System.currentTimeMillis()
            if (bingToken.isNotBlank() && bingKey.isNotBlank() && bingIg.isNotBlank() && now2 - bingSessionAtMs < 12 * 60 * 1000L) {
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
                bingSessionAtMs = now2
            }
        }
    }

    private suspend fun translateBatchWithGoogle(
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val result = LinkedHashMap<Int, String>()
            if (segments.size > 1) {
                val joined = segments.joinToString(BATCH_DELIM) { it.text }
                if (joined.length <= 3600) {
                    val full = runCatching { callGoogleTranslateApi(joined, targetLang) }.getOrNull()
                    if (!full.isNullOrBlank()) {
                        val parts = full.split(BATCH_DELIM_REGEX)
                        if (parts.size == segments.size) {
                            segments.forEachIndexed { idx, seg ->
                                val tr = parts[idx].trim()
                                if (tr.isNotBlank()) result[seg.id] = tr
                            }
                            if (result.isNotEmpty()) return@runCatching result
                        }
                    }
                }
            }
            val sem = Semaphore(4)
            val pairs = coroutineScope {
                segments.map { seg ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val translated = callGoogleTranslateApi(seg.text, targetLang).trim()
                            if (translated.isNotBlank()) seg.id to translated else null
                        }
                    }
                }.awaitAll()
            }
            pairs.filterNotNull().forEach { (id, tr) -> result[id] = tr }
            if (result.isEmpty()) error("Google 翻译返回为空")
            result
        }
    }

    private fun callGoogleTranslateApi(text: String, targetLang: String): String {
        val encoded = URLEncoder.encode(text, StandardCharsets.UTF_8.name())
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
            return buildString {
                for (item in parts) append(item.jsonArray[0].jsonPrimitive.content)
            }
        }
    }

    private fun detectSourceLangForMyMemory(sample: String): String {
        return when {
            Regex("""[\u3040-\u30ff]""").containsMatchIn(sample) -> "ja"
            Regex("""[\uac00-\ud7af]""").containsMatchIn(sample) -> "ko"
            Regex("""[\u0400-\u04ff]""").containsMatchIn(sample) -> "ru"
            Regex("""[\u0600-\u06ff]""").containsMatchIn(sample) -> "ar"
            else -> "en"
        }
    }

    private suspend fun translateBatchWithMyMemory(
        segments: List<TranslatableSegment>,
        targetLang: String
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val sem = Semaphore(3)
            val pairs = coroutineScope {
                segments.map { seg ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val srcLang = detectSourceLangForMyMemory(seg.text)
                            val encoded = URLEncoder.encode(seg.text.take(450), StandardCharsets.UTF_8.name())
                            val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=$srcLang|$targetLang"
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
                    }
                }.awaitAll()
            }
            LinkedHashMap<Int, String>().apply {
                pairs.filterNotNull().forEach { (id, tr) -> put(id, tr) }
            }
        }
    }

    suspend fun translateBatchWithAiStreaming(
        aiClient: AiChatClient,
        provider: AiProviderConfig,
        segments: List<TranslatableSegment>,
        targetLang: String,
        onLineReady: suspend (Int, String) -> Unit
    ): Result<Map<Int, String>> {
        val validIds = segments.map { it.id }.toSet()
        val numbered = segments.joinToString("\n") { "[${it.id}] ${it.text.replace("\n", " ")}" }
        val langLabel = if (targetLang.startsWith("zh")) "简体中文" else targetLang
        val sys = "翻译为自然地道的${langLabel}。逐行输出`[ID] 译文`，保持所有ID完整，禁止解释或代码块。"

        val result = LinkedHashMap<Int, String>()
        val lineBuffer = StringBuilder()
        var streamError: String? = null

        suspend fun processLine(rawLine: String) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("```")) return
            val m = AI_LINE_REGEX.find(trimmed) ?: return
            val id = m.groupValues[1].toIntOrNull() ?: return
            val text = m.groupValues[2].trim()
            if (id in validIds && text.isNotEmpty() && id !in result) {
                result[id] = text
                onLineReady(id, text)
            }
        }

        aiClient.streamChat(
            provider = provider,
            messages = listOf(
                AiChatMessage("system", sys),
                AiChatMessage("user", numbered)
            )
        ).collect { ev ->
            when (ev) {
                is AiStreamEvent.Delta -> {
                    lineBuffer.append(ev.text)
                    while (true) {
                        val nl = lineBuffer.indexOf("\n")
                        if (nl < 0) break
                        val line = lineBuffer.substring(0, nl)
                        lineBuffer.delete(0, nl + 1)
                        processLine(line)
                    }
                }
                is AiStreamEvent.Done -> {
                    if (lineBuffer.isNotEmpty()) {
                        processLine(lineBuffer.toString())
                        lineBuffer.clear()
                    }
                }
                is AiStreamEvent.Error -> {
                    streamError = ev.message
                }
            }
        }

        if (result.isEmpty()) {
            val once = aiClient.completeOnce(provider, sys, numbered, temperature = 0.1)
            once.onSuccess { raw ->
                raw.lines().forEach { processLine(it) }
            }.onFailure { err ->
                return Result.failure(IllegalStateException(streamError ?: err.message ?: "AI 翻译失败"))
            }
        }

        return if (result.isNotEmpty()) {
            Result.success(result)
        } else {
            Result.failure(IllegalStateException(streamError ?: "AI 返回格式异常，请重试或切换模型"))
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
