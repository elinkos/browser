package com.example

import android.Manifest
import android.app.PictureInPictureParams
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Rational
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.common.FullscreenOrientation
import com.example.common.SitePermissionType
import com.example.common.UrlUtils
import com.example.ui.AppNavHost
import com.example.ui.BrowserViewModel
import com.example.ui.theme.CsciBrowserTheme

class MainActivity : ComponentActivity() {

    private val viewModel: BrowserViewModel by viewModels()

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                viewModel.submitAddressInput(spoken)
            }
        }
    }

    private val roleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { /* Role status automatically reflects in Settings */ }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceIntentInternal()
        } else {
            viewModel.showBanner("需要麦克风权限才能使用语音搜索")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.runtime.webRegistry.attachActivity(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_YES
        }
        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val ui by viewModel.uiState.collectAsStateWithLifecycle()

            val singleFileLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                viewModel.deliverFileChooserResult(if (uri != null) arrayOf(uri) else null)
            }
            val multiFileLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                viewModel.deliverFileChooserResult(if (uris.isNotEmpty()) uris.toTypedArray() else null)
            }
            val runtimePermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { /* Handled alongside web prompt */ }

            LaunchedEffect(ui.pendingFileChooser) {
                val pending = ui.pendingFileChooser ?: return@LaunchedEffect
                val mimeTypes = pending.acceptTypes
                    .flatMap { it.split(",") }
                    .map { it.trim() }
                    .filter { it.contains("/") }
                    .ifEmpty { listOf("*/*") }
                    .toTypedArray()
                if (pending.multiple) {
                    multiFileLauncher.launch(mimeTypes)
                } else {
                    singleFileLauncher.launch(mimeTypes)
                }
            }

            LaunchedEffect(ui.pendingPermission) {
                val pending = ui.pendingPermission ?: return@LaunchedEffect
                val needed = buildList {
                    if (SitePermissionType.LOCATION in pending.types) {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                    if (SitePermissionType.CAMERA in pending.types) {
                        add(Manifest.permission.CAMERA)
                    }
                    if (SitePermissionType.MICROPHONE in pending.types) {
                        add(Manifest.permission.RECORD_AUDIO)
                    }
                }.filter {
                    ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
                }
                if (needed.isNotEmpty()) {
                    runtimePermissionLauncher.launch(needed.toTypedArray())
                }
            }

            // Fullscreen video system bars, cutout, & orientation management
            LaunchedEffect(ui.fullscreenView, ui.forceLandscape, settings.fullscreenOrientation) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                val isFullscreenVideo = ui.fullscreenView != null
                if (isFullscreenVideo) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                    }
                    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                    requestedOrientation = when {
                        ui.forceLandscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        settings.fullscreenOrientation == FullscreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        settings.fullscreenOrientation == FullscreenOrientation.SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                } else if (ui.forceLandscape) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                    }
                    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                        }
                    }
                    controller.show(WindowInsetsCompat.Type.systemBars())
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }

            // Block screenshots and Recents thumbnails while viewing Incognito tabs
            LaunchedEffect(ui.activeTab?.isIncognito) {
                if (ui.activeTab?.isIncognito == true) {
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            CsciBrowserTheme(
                themeMode = settings.themeMode,
                accent = settings.themeAccent
            ) {
                AppNavHost(
                    viewModel = viewModel,
                    onVoiceSearch = { launchVoiceSearch() },
                    onRequestDefaultBrowser = { requestDefaultBrowserRole() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.checkClipboardOnResume(this)
    }

    override fun onStop() {
        viewModel.saveStateOnBackground()
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && viewModel.uiState.value.fullscreenView != null) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            runCatching { enterPictureInPictureMode(params) }
        }
    }

    override fun onDestroy() {
        if (isFinishing && viewModel.settings.value.clearCacheOnExit) {
            viewModel.runtime.webRegistry.clearBrowsingData(clearCache = true, clearCookies = false)
        }
        viewModel.runtime.webRegistry.detachActivity(this, isFinishing)
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && event.isCtrlPressed) {
            when (keyCode) {
                KeyEvent.KEYCODE_T -> {
                    viewModel.createNewTab()
                    return true
                }
                KeyEvent.KEYCODE_W -> {
                    viewModel.uiState.value.activeTab?.id?.let { viewModel.closeTab(it) }
                    return true
                }
                KeyEvent.KEYCODE_L -> {
                    viewModel.setAddressEditing(true)
                    return true
                }
                KeyEvent.KEYCODE_R -> {
                    viewModel.reloadOrStop()
                    return true
                }
            }
        }
        if (keyCode == KeyEvent.KEYCODE_F5) {
            viewModel.reloadOrStop()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val url = intent.dataString
                if (!url.isNullOrBlank() && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                    viewModel.createNewTab(url, select = true)
                }
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val extracted = UrlUtils.extractHttpUrlFromText(text)
                if (!extracted.isNullOrBlank()) {
                    viewModel.createNewTab(extracted, select = true)
                } else if (!text.isNullOrBlank()) {
                    val searchUrl = UrlUtils.buildSearchUrl(text, viewModel.settings.value.activeSearchEngine.searchUrlTemplate)
                    viewModel.createNewTab(searchUrl, select = true)
                }
            }
        }
    }

    private fun launchVoiceSearch() {
        val hasAudio = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasAudio) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startVoiceIntentInternal()
    }

    private fun startVoiceIntentInternal() {
        val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        }
        val started = runCatching {
            voiceLauncher.launch(speechIntent)
            true
        }.getOrDefault(false)
        if (!started) {
            val webSearchFallback = Intent(Intent.ACTION_WEB_SEARCH)
            val fallbackStarted = runCatching {
                startActivity(webSearchFallback)
                true
            }.getOrDefault(false)
            if (!fallbackStarted) {
                viewModel.showBanner("当前系统未安装语音识别引擎（可在系统设置或安装讯飞/Google 语音组件后使用）")
            }
        }
    }

    private fun requestDefaultBrowserRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val rm = getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                    roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                } else {
                    viewModel.showBanner("已是默认浏览器或系统暂不支持角色切换")
                }
            }.onFailure {
                viewModel.showBanner("当前系统暂不支持一键设为默认浏览器，请前往系统设置手动修改")
            }
        }
    }
}
