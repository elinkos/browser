package com.example.app

import android.content.Context
import com.example.common.CrashLogManager
import com.example.core.adblock.AdBlockEngine
import com.example.core.web.WebRuntimePolicy
import com.example.core.web.WebRuntimeRegistry
import com.example.core.web.WebViewStateStore
import com.example.data.repository.AdBlockRepository
import com.example.data.repository.AiSettingsRepository
import com.example.data.repository.BookmarkRepository
import com.example.data.repository.DownloadRepository
import com.example.data.repository.HistoryRepository
import com.example.data.repository.PasswordVaultRepository
import com.example.data.repository.ReadingListRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.ShortcutRepository
import com.example.data.repository.SiteConfigRepository
import com.example.data.repository.SpaceRepository
import com.example.data.repository.SyncConfigRepository
import com.example.data.repository.TabSessionRepository
import com.example.data.repository.TranslationProviderRepository
import com.example.data.repository.UserscriptRepository
import com.example.data.room.CsciDatabase
import com.example.services.ai.AiChatClient
import com.example.services.capture.MultiThreadDownloader
import com.example.services.sync.SyncCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BrowserAppRuntime(context: Context) {

    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database = CsciDatabase.build(appContext)
    val crashLogManager = CrashLogManager(appContext)

    val settingsRepo = SettingsRepository(appContext)
    val spaceRepo = SpaceRepository(appContext)
    val translationRepo = TranslationProviderRepository(appContext)
    val aiSettingsRepo = AiSettingsRepository(appContext)
    val userscriptRepo = UserscriptRepository(appContext)
    val siteConfigRepo = SiteConfigRepository(appContext)
    val adBlockRepo = AdBlockRepository(appContext)
    val syncConfigRepo = SyncConfigRepository(appContext)
    val passwordVaultRepo = PasswordVaultRepository(appContext)
    val bookmarkTagsRepo = com.example.data.repository.BookmarkTagsRepository(appContext)

    val bookmarkRepo = BookmarkRepository(database.bookmarkDao(), database.bookmarkArchiveDao())
    val historyRepo = HistoryRepository(database.historyDao(), database.searchHistoryDao())
    val readingListRepo = ReadingListRepository(appContext, database.readingListDao())
    val shortcutRepo = ShortcutRepository(database.shortcutDao())
    val tabSessionRepo = TabSessionRepository(database.tabSessionDao(), database.recentlyClosedDao())
    val downloadRepo = DownloadRepository(database.downloadDao())

    val adBlockEngine = AdBlockEngine(adBlockRepo)
    val stateStore = WebViewStateStore(appContext)
    val webRegistry = WebRuntimeRegistry(
        context = appContext,
        stateStore = stateStore,
        adBlockEngine = adBlockEngine,
        readingSnapshotsDir = readingListRepo.snapshotsDir
    )

    val aiClient = AiChatClient()
    val multiThreadDownloader = MultiThreadDownloader(appContext)
    val syncCoordinator = SyncCoordinator(syncConfigRepo, bookmarkRepo, historyRepo, bookmarkTagsRepo)

    @Volatile
    var currentActiveTabId: String? = null

    init {
        appScope.launch {
            settingsRepo.ensureDeviceId()
            shortcutRepo.seedDefaultsIfEmpty()
            val adSettings = adBlockRepo.settings.first()
            adBlockEngine.reloadFromDisk(adSettings)
            if (adSettings.masterEnabled && adSettings.autoUpdateEnabled && adSettings.consentAccepted) {
                adBlockEngine.updateSubscriptions(adSettings, force = false)
            }
        }
    }

    fun onTrimMemory(level: Int) {
        appScope.launch(Dispatchers.Main) {
            val settings = settingsRepo.settings.first()
            val normalCap = WebRuntimePolicy.maxLiveWebViews(appContext, settings.lowMemoryMode)
            val targetCap = WebRuntimePolicy.targetCapacityOnTrim(level, normalCap)
            webRegistry.trimToCapacity(targetCap, currentActiveTabId)
        }
    }
}
