package com.example.core.web

import android.content.Context
import android.os.Build
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import kotlinx.serialization.json.Json
import kotlin.math.abs

enum class SelectionAction {
    ASK_AI,
    AI_TRANSLATE,
    WEB_TRANSLATE,
    SEARCH,
    SHARE
}

class AiSelectionWebView(
    context: Context,
    private val onSelectionAction: (SelectionAction, String) -> Unit
) : WebView(context) {

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        }
    }

    var pullToRefreshListener: ((progress: Float, releaseTrigger: Boolean) -> Unit)? = null
    var onWebViewTouched: (() -> Unit)? = null

    private val density = context.resources.displayMetrics.density
    private val pullDeadzonePx = 36f * density      // Ignore accidental micro-drags/taps
    private val pullThresholdPx = 148f * density    // Deliberate pull (~148dp) like Chrome

    private var pullStartX = 0f
    private var pullStartY = 0f
    private var isPullTracking = false
    private var isPullEngaged = false

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event != null) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    onWebViewTouched?.invoke()
                    if (!hasFocus()) {
                        requestFocusFromTouch()
                    }
                    if (pullToRefreshListener != null && scrollY == 0 && !canScrollVertically(-1)) {
                        pullStartX = event.x
                        pullStartY = event.y
                        isPullTracking = true
                        isPullEngaged = false
                    } else {
                        isPullTracking = false
                        isPullEngaged = false
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    // Never trigger pull-to-refresh during pinch-to-zoom / multi-touch
                    if (isPullEngaged) pullToRefreshListener?.invoke(0f, false)
                    isPullTracking = false
                    isPullEngaged = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isPullTracking && event.pointerCount == 1) {
                        val dx = event.x - pullStartX
                        val dy = event.y - pullStartY
                        // Cancel if user scrolled down or dragged horizontally
                        if (scrollY > 0 || canScrollVertically(-1) || dy < -8f || abs(dx) > abs(dy) * 0.85f) {
                            if (isPullEngaged) pullToRefreshListener?.invoke(0f, false)
                            isPullTracking = false
                            isPullEngaged = false
                        } else if (dy > pullDeadzonePx) {
                            isPullEngaged = true
                            val progress = ((dy - pullDeadzonePx) / (pullThresholdPx - pullDeadzonePx)).coerceIn(0f, 1.2f)
                            pullToRefreshListener?.invoke(progress, false)
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isPullTracking && isPullEngaged) {
                        val dy = event.y - pullStartY
                        val trigger = event.actionMasked == MotionEvent.ACTION_UP &&
                            dy >= pullThresholdPx &&
                            scrollY == 0 &&
                            !canScrollVertically(-1)
                        pullToRefreshListener?.invoke(0f, trigger)
                    } else if (isPullEngaged) {
                        pullToRefreshListener?.invoke(0f, false)
                    }
                    isPullTracking = false
                    isPullEngaged = false
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        val wrapped = wrapCallback(callback)
        return super.startActionMode(wrapped, type)
    }

    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? {
        val wrapped = wrapCallback(callback)
        return super.startActionMode(wrapped)
    }

    private fun wrapCallback(original: ActionMode.Callback?): ActionMode.Callback? {
        if (original == null) return null
        return object : ActionMode.Callback2() {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                val created = original.onCreateActionMode(mode, menu)
                menu.add(0, ID_ASK_AI, 0, "问 AI")
                menu.add(0, ID_AI_TRANSLATE, 1, "AI 翻译")
                menu.add(0, ID_WEB_TRANSLATE, 2, "网页翻译")
                menu.add(0, ID_WEB_SEARCH, 3, "搜索")
                menu.add(0, ID_SHARE_TEXT, 4, "分享")
                return created
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean =
                original.onPrepareActionMode(mode, menu)

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                val action = when (item.itemId) {
                    ID_ASK_AI -> SelectionAction.ASK_AI
                    ID_AI_TRANSLATE -> SelectionAction.AI_TRANSLATE
                    ID_WEB_TRANSLATE -> SelectionAction.WEB_TRANSLATE
                    ID_WEB_SEARCH -> SelectionAction.SEARCH
                    ID_SHARE_TEXT -> SelectionAction.SHARE
                    else -> null
                }
                if (action != null) {
                    evaluateJavascript("(function(){return window.getSelection().toString();})()") { raw ->
                        val clean = decodeJsString(raw)
                        if (clean.isNotBlank()) {
                            onSelectionAction(action, clean)
                        }
                    }
                    mode.finish()
                    return true
                }
                return original.onActionItemClicked(mode, item)
            }

            override fun onDestroyActionMode(mode: ActionMode) {
                original.onDestroyActionMode(mode)
            }
        }
    }

    companion object {
        private const val ID_ASK_AI = 99001
        private const val ID_AI_TRANSLATE = 99002
        private const val ID_WEB_TRANSLATE = 99003
        private const val ID_WEB_SEARCH = 99004
        private const val ID_SHARE_TEXT = 99005

        private val jsStringJson = Json { ignoreUnknownKeys = true }

        fun decodeJsString(raw: String?): String {
            if (raw.isNullOrBlank() || raw == "null" || raw == "undefined") return ""
            val trimmed = raw.trim()
            if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length >= 2) {
                runCatching { return jsStringJson.decodeFromString<String>(trimmed) }
                return trimmed.substring(1, trimmed.length - 1)
                    .replace("\\n", "\n")
                    .replace("\\r", "\r")
                    .replace("\\t", "\t")
                    .replace("\\\"", "\"")
                    .replace("\\/", "/")
                    .replace("\\\\", "\\")
            }
            return trimmed
        }
    }
}
