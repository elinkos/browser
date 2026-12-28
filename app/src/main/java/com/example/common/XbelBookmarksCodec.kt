package com.example.common

import com.example.data.room.BookmarkEntity
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.UUID

/**
 * Standard XBEL 1.0 (XML Bookmark Exchange Language) codec.
 * Fully compatible with Floccus (Chrome / Edge / Firefox / Android) for cross-browser WebDAV sync.
 */
object XbelBookmarksCodec {

    fun encode(
        bookmarks: List<BookmarkEntity>,
        tagsById: Map<String, List<String>> = emptyMap()
    ): String {
        val active = bookmarks.filter { it.deletedAt == null }
        val byParent = active.groupBy { it.parentId }
        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<!DOCTYPE xbel PUBLIC "+//IDN python.org//DTD XML Bookmark Exchange Language 1.0//EN//XML" "http://pyxml.sourceforge.net/topics/dtds/xbel.dtd">""")
        sb.appendLine("""<xbel version="1.0">""")
        sb.appendLine("""  <title>CSCI Browser Bookmarks</title>""")
        writeChildren(sb, BookmarkEntity.ROOT_ID, byParent, tagsById, 2)
        sb.appendLine("</xbel>")
        return sb.toString()
    }

    private fun writeChildren(
        sb: StringBuilder,
        parentId: String,
        byParent: Map<String, List<BookmarkEntity>>,
        tagsById: Map<String, List<String>>,
        indent: Int
    ) {
        val pad = " ".repeat(indent)
        val children = byParent[parentId].orEmpty().sortedWith(
            compareByDescending<BookmarkEntity> { it.isFolder }.thenBy { it.position }.thenBy { it.createdAt }
        )
        for (item in children) {
            if (item.isFolder) {
                sb.appendLine("""$pad<folder id="${xmlEscape(item.id)}">""")
                sb.appendLine("""$pad  <title>${xmlEscape(item.title)}</title>""")
                writeChildren(sb, item.id, byParent, tagsById, indent + 2)
                sb.appendLine("""$pad</folder>""")
            } else if (item.url.isNotBlank()) {
                val ts = (item.updatedAt / 1000L).coerceAtLeast(0L)
                sb.appendLine("""$pad<bookmark href="${xmlEscape(item.url)}" added="$ts" modified="$ts">""")
                sb.appendLine("""$pad  <title>${xmlEscape(item.title.ifBlank { item.url })}</title>""")
                val tags = tagsById[item.id].orEmpty().filter { it.isNotBlank() }
                if (tags.isNotEmpty()) {
                    sb.appendLine("""$pad  <desc>tags:${xmlEscape(tags.joinToString(","))}</desc>""")
                }
                sb.appendLine("""$pad</bookmark>""")
            }
        }
    }

    data class DecodedXbel(
        val bookmarks: List<BookmarkEntity>,
        val tagsById: Map<String, List<String>>
    )

    fun decode(xmlText: String, existingUrls: Set<String> = emptySet()): DecodedXbel {
        if (xmlText.isBlank()) return DecodedXbel(emptyList(), emptyMap())
        val items = mutableListOf<BookmarkEntity>()
        val tagsMap = LinkedHashMap<String, List<String>>()
        val seenUrls = existingUrls.map { it.trim().lowercase() }.toMutableSet()

        runCatching {
            val factory = XmlPullParserFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://xmlpull.org/v1/doc/features.html#process-docdecl", false) }
            }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xmlText))

            val folderStack = ArrayDeque<String>()
            folderStack.addLast(BookmarkEntity.ROOT_ID)
            var currentBookmarkUrl: String? = null
            var currentBookmarkId: String? = null
            var currentFolderIdPending: String? = null
            var currentTitle = ""
            var currentDesc = ""
            var inTitle = false
            var inDesc = false
            var pos = 0

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name?.lowercase()) {
                            "folder" -> {
                                val fid = parser.getAttributeValue(null, "id")?.takeIf { it.isNotBlank() }
                                    ?: "xbel_f_${UUID.randomUUID().toString().take(8)}"
                                currentFolderIdPending = fid
                                currentTitle = ""
                                folderStack.addLast(fid)
                            }
                            "bookmark" -> {
                                currentBookmarkUrl = parser.getAttributeValue(null, "href")?.trim()
                                currentBookmarkId = UUID.randomUUID().toString()
                                currentTitle = ""
                                currentDesc = ""
                            }
                            "title" -> inTitle = true
                            "desc" -> inDesc = true
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val txt = parser.text.orEmpty()
                        if (inTitle) currentTitle += txt
                        if (inDesc) currentDesc += txt
                    }
                    XmlPullParser.END_TAG -> {
                        when (parser.name?.lowercase()) {
                            "title" -> {
                                inTitle = false
                                if (currentBookmarkUrl == null && currentFolderIdPending != null && folderStack.size >= 2) {
                                    val fid = currentFolderIdPending!!
                                    val parentId = folderStack.elementAt(folderStack.size - 2)
                                    val cleanTitle = currentTitle.trim().ifBlank { "文件夹" }
                                    if (items.none { it.id == fid }) {
                                        items.add(
                                            BookmarkEntity(
                                                id = fid,
                                                parentId = parentId,
                                                isFolder = true,
                                                title = cleanTitle,
                                                position = pos++
                                            )
                                        )
                                    }
                                    currentFolderIdPending = null
                                }
                            }
                            "desc" -> inDesc = false
                            "bookmark" -> {
                                val url = currentBookmarkUrl.orEmpty()
                                val bmId = currentBookmarkId.orEmpty()
                                val key = url.lowercase()
                                if (url.isNotBlank() && key !in seenUrls && bmId.isNotBlank()) {
                                    seenUrls.add(key)
                                    val parentId = folderStack.lastOrNull() ?: BookmarkEntity.ROOT_ID
                                    items.add(
                                        BookmarkEntity(
                                            id = bmId,
                                            parentId = parentId,
                                            isFolder = false,
                                            title = currentTitle.trim().ifBlank { UrlUtils.extractHost(url).ifBlank { url } },
                                            url = url,
                                            position = pos++
                                        )
                                    )
                                    val descTrim = currentDesc.trim()
                                    if (descTrim.startsWith("tags:", ignoreCase = true)) {
                                        val tags = descTrim.substring(5)
                                            .split(",", "，", ";")
                                            .map { it.trim() }
                                            .filter { it.isNotEmpty() }
                                            .distinct()
                                            .take(8)
                                        if (tags.isNotEmpty()) tagsMap[bmId] = tags
                                    }
                                }
                                currentBookmarkUrl = null
                                currentBookmarkId = null
                                currentTitle = ""
                                currentDesc = ""
                            }
                            "folder" -> {
                                if (folderStack.size > 1) folderStack.removeLast()
                                currentFolderIdPending = null
                            }
                        }
                    }
                }
                event = parser.next()
            }
        }
        return DecodedXbel(items, tagsMap)
    }

    private fun xmlEscape(raw: String): String {
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
