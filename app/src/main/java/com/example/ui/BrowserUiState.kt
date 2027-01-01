package com.example.ui

import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import com.example.common.SitePermissionType
import com.example.core.reader.ReaderArticle
import com.example.core.reader.ReaderTheme
import com.example.core.web.JsDialogRequest
import com.example.core.web.PageErrorInfo
import com.example.services.ai.AiChatMessage
import com.example.services.ai.SpeedReadResult

data class BrowserTab(
    val id: String,
    val spaceId: String,
    val url: String = "",
    val title: String = "",
    val isHome: Boolean = true,
    val isIncognito: Boolean = false,
    val isPinned: Boolean = false,
    val groupName: String? = null,
    val desktopMode: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val hasVideo: Boolean = false,
    val videoSpeed: Float = 1.0f,
    val error: PageErrorInfo? = null,
    val favicon: Bitmap? = null
)

enum class SuggestionKind {
    OPEN_URL,
    SEARCH_QUERY,
    ASK_AI,
    SEARCH_HISTORY,
    HISTORY,
    BOOKMARK,
    ARCHIVE_FTS
}

enum class MediaKind(val labelZh: String) {
    VIDEO("视频"),
    AUDIO("音频"),
    STREAM("流媒体")
}

data class SniffedMediaItem(
    val url: String,
    val kind: MediaKind,
    val ext: String
)

data class AddressSuggestion(
    val title: String,
    val subtitle: String,
    val target: String,
    val kind: SuggestionKind
)

data class LongPressTarget(
    val type: Int,
    val extra: String
)

data class PendingWebPermission(
    val host: String,
    val types: List<SitePermissionType>,
    val geoOrigin: String? = null,
    val geoCallback: GeolocationPermissions.Callback? = null,
    val webRequest: PermissionRequest? = null
)

data class PendingFileChooser(
    val callback: ValueCallback<Array<Uri>>,
    val acceptTypes: Array<String>,
    val multiple: Boolean
)

data class PendingDownloadRequest(
    val url: String,
    val userAgent: String,
    val contentDisposition: String,
    val mimeType: String,
    val suggestedFileName: String
)

data class PendingExternalAppRequest(
    val tabId: String,
    val url: String,
    val appLabel: String,
    val scheme: String,
    val fallbackUrl: String?
)

data class PendingSavePasswordPrompt(
    val host: String,
    val username: String,
    val plainPassword: String,
    val isUpdate: Boolean = false
)

data class VaultOfferItem(
    val id: String,
    val host: String,
    val username: String
)

data class VaultAutofillOffer(
    val host: String,
    val username: String,
    val credentialId: String,
    val matchCount: Int = 1,
    val matchIds: List<String> = listOf(credentialId),
    val items: List<VaultOfferItem> = listOf(VaultOfferItem(credentialId, host, username)),
    val showPicker: Boolean = false
)

data class AiSheetState(
    val visible: Boolean = false,
    val isSpeedReadTab: Boolean = false,
    val messages: List<AiChatMessage> = emptyList(),
    val isStreaming: Boolean = false,
    val speedRead: SpeedReadResult? = null,
    val speedReadLoading: Boolean = false,
    val errorMessage: String? = null
)

data class ReaderUiState(
    val visible: Boolean = false,
    val loading: Boolean = false,
    val article: ReaderArticle? = null,
    val theme: ReaderTheme = ReaderTheme.PAPER,
    val fontSizeSp: Int = 17,
    val isSpeaking: Boolean = false
)

data class ClosedTabUndo(
    val tab: BrowserTab,
    val index: Int,
    val eventId: Long = System.currentTimeMillis()
)

enum class TranslationMode(val labelZh: String) {
    BILINGUAL("双语"),
    REPLACE("译文")
}

data class TranslationUiState(
    val active: Boolean = false,
    val loading: Boolean = false,
    val mode: TranslationMode = TranslationMode.BILINGUAL,
    val providerId: String = "bing",
    val doneCount: Int = 0,
    val totalCount: Int = 0,
    val remainingCount: Int = 0,
    val engineLabel: String = "",
    val errorMessage: String? = null
)

data class BrowserUiState(
    val tabs: List<BrowserTab> = emptyList(),
    val activeTabId: String = "",
    val addressInput: String = "",
    val addressFillSeq: Int = 0,
    val isAddressEditing: Boolean = false,
    val suggestions: List<AddressSuggestion> = emptyList(),
    val clipboardUrlPrompt: String? = null,
    val findInPageVisible: Boolean = false,
    val findQuery: String = "",
    val findMatchIndex: Int = 0,
    val findMatchTotal: Int = 0,
    val isActiveBookmarked: Boolean = false,
    val blockedOnPageCount: Int = 0,
    val sniffedMedia: List<SniffedMediaItem> = emptyList(),
    val fullscreenView: View? = null,
    val fullscreenCallback: WebChromeClient.CustomViewCallback? = null,
    val forceLandscape: Boolean = false,
    val jsDialog: JsDialogRequest? = null,
    val longPressTarget: LongPressTarget? = null,
    val pendingPermission: PendingWebPermission? = null,
    val pendingFileChooser: PendingFileChooser? = null,
    val pendingDownload: PendingDownloadRequest? = null,
    val pendingWifiDownloadConfirm: Pair<PendingDownloadRequest, String>? = null,
    val pendingExternalApp: PendingExternalAppRequest? = null,
    val pendingSavePassword: PendingSavePasswordPrompt? = null,
    val vaultAutofillOffer: VaultAutofillOffer? = null,
    val pageSourceModalText: String? = null,
    val readerState: ReaderUiState = ReaderUiState(),
    val aiSheet: AiSheetState = AiSheetState(),
    val translationState: TranslationUiState = TranslationUiState(),
    val statusBannerMessage: String? = null,
    val recentlyClosedUndoTab: ClosedTabUndo? = null
) {
    val activeTab: BrowserTab?
        get() = tabs.find { it.id == activeTabId } ?: tabs.firstOrNull()
}
