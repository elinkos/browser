package com.example.common

import com.example.data.room.BookmarkEntity
import java.util.UUID

object NetscapeBookmarksCodec {

    fun encode(bookmarks: List<BookmarkEntity>): String {
        val folders = bookmarks.filter { it.isFolder }.associateBy { it.id }
        val byParent = bookmarks.groupBy { it.parentId }

        val sb = StringBuilder()
        sb.appendLine("<!DOCTYPE NETSCAPE-Bookmark-file-1>")
        sb.appendLine("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">")
        sb.appendLine("<TITLE>CSCI Browser Bookmarks</TITLE>")
        sb.appendLine("<H1>Bookmarks</H1>")
        sb.appendLine("<DL><p>")

        fun appendNode(parentId: String, indent: String) {
            val children = byParent[parentId].orEmpty()
            for (item in children) {
                if (item.isFolder) {
                    sb.appendLine("$indent<DT><H3>${escapeHtml(item.title)}</H3>")
                    sb.appendLine("$indent<DL><p>")
                    appendNode(item.id, "$indent    ")
                    sb.appendLine("$indent</DL><p>")
                } else {
                    sb.appendLine("$indent<DT><A HREF=\"${escapeAttr(item.url)}\" ADD_DATE=\"${item.createdAt / 1000}\">${escapeHtml(item.title)}</A>")
                }
            }
        }

        appendNode(BookmarkEntity.ROOT_ID, "    ")
        // Also append any orphan bookmarks whose parentId isn't root or known folder
        val orphans = bookmarks.filter {
            it.parentId != BookmarkEntity.ROOT_ID && !folders.containsKey(it.parentId) && !it.isFolder
        }
        for (orphan in orphans) {
            sb.appendLine("    <DT><A HREF=\"${escapeAttr(orphan.url)}\" ADD_DATE=\"${orphan.createdAt / 1000}\">${escapeHtml(orphan.title)}</A>")
        }

        sb.appendLine("</DL><p>")
        return sb.toString()
    }

    fun decode(html: String, existingUrls: Set<String>): List<BookmarkEntity> {
        val anchorRegex = Regex("""<A\s+[^>]*HREF\s*=\s*"([^"]+)"[^>]*>(.*?)</A>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val seen = existingUrls.toMutableSet()
        val imported = mutableListOf<BookmarkEntity>()
        val now = System.currentTimeMillis()

        for (match in anchorRegex.findAll(html)) {
            val rawUrl = unescapeHtml(match.groupValues[1].trim())
            if (!rawUrl.startsWith("http://", true) && !rawUrl.startsWith("https://", true)) continue
            if (!seen.add(rawUrl)) continue
            val title = unescapeHtml(match.groupValues[2].replace(Regex("<[^>]+>"), "").trim()).ifEmpty { rawUrl }
            imported.add(
                BookmarkEntity(
                    id = UUID.randomUUID().toString(),
                    parentId = BookmarkEntity.IMPORTED_FOLDER_ID,
                    isFolder = false,
                    title = title,
                    url = rawUrl,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        return imported
    }

    private fun escapeHtml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun escapeAttr(input: String): String = escapeHtml(input).replace("\"", "&quot;")

    private fun unescapeHtml(input: String): String = input
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
}
