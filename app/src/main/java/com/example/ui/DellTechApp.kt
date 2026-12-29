package com.example.ui

import android.app.Activity
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.AppMenuSheet
import com.example.ui.components.BottomControlBar
import com.example.ui.components.DellTechWebCallbacks
import com.example.ui.components.OfflineErrorScreen
import com.example.ui.components.ShowControlsPill
import com.example.ui.components.SplashOverlay
import com.example.ui.components.applyDesktopMode
import com.example.ui.components.createConfiguredWebView
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DellTechApp(viewModel: WebAppViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var customVideoView by remember { mutableStateOf<View?>(null) }
    var customVideoCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var lastBackPressTime by remember { mutableLongStateOf(0L) }
    var wasOffline by remember { mutableStateOf(!uiState.isOnline) }

    val showMessage: (Int) -> Unit = { resId ->
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = context.getString(resId),
                duration = SnackbarDuration.Short,
            )
        }
    }

    // Zero-permission Android Photo Picker for image/video file inputs (Play Policy compliant)
    val singleMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        callback?.onReceiveValue(if (uri != null) arrayOf(uri) else emptyArray())
    }

    val multiMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        callback?.onReceiveValue(uris.toTypedArray())
    }

    // Zero-permission Storage Access Framework picker for general documents
    val singleDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        callback?.onReceiveValue(if (uri != null) arrayOf(uri) else emptyArray())
    }

    val multiDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        callback?.onReceiveValue(uris.toTypedArray())
    }

    val launchFileChooser: (ValueCallback<Array<Uri>>, Array<String>, Boolean) -> Boolean =
        { callback, acceptTypes, allowMultiple ->
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = callback

            val cleanedTypes = acceptTypes
                .flatMap { it.split(",") }
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }

            val allImages = cleanedTypes.isNotEmpty() && cleanedTypes.all { it.startsWith("image/") }
            val allVideos = cleanedTypes.isNotEmpty() && cleanedTypes.all { it.startsWith("video/") }
            val allVisualMedia = cleanedTypes.isNotEmpty() &&
                cleanedTypes.all { it.startsWith("image/") || it.startsWith("video/") }

            try {
                when {
                    allImages -> {
                        val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        if (allowMultiple) multiMediaPicker.launch(req) else singleMediaPicker.launch(req)
                    }
                    allVideos -> {
                        val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        if (allowMultiple) multiMediaPicker.launch(req) else singleMediaPicker.launch(req)
                    }
                    allVisualMedia -> {
                        val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        if (allowMultiple) multiMediaPicker.launch(req) else singleMediaPicker.launch(req)
                    }
                    else -> {
                        val mimeFilter = if (cleanedTypes.isEmpty()) arrayOf("*/*") else cleanedTypes.toTypedArray()
                        if (allowMultiple) {
                            multiDocumentPicker.launch(mimeFilter)
                        } else {
                            singleDocumentPicker.launch(mimeFilter)
                        }
                    }
                }
                true
            } catch (_: Exception) {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = null
                false
            }
        }

    // Apply desktop/mobile User-Agent updates smoothly
    LaunchedEffect(uiState.preferences.desktopMode) {
        webViewRef?.let { webView ->
            applyDesktopMode(webView, uiState.preferences.desktopMode)
        }
    }

    // Automatically recover when device reconnects after being offline
    LaunchedEffect(uiState.isOnline) {
        if (uiState.isOnline && wasOffline) {
            val status = uiState.pageStatus
            if (status is PageStatus.Error && status.type == PageErrorType.OFFLINE) {
                viewModel.onRetryStarted()
                val wv = webViewRef
                if (wv?.url.isNullOrBlank()) {
                    wv?.loadUrl(uiState.homeUrl)
                } else {
                    wv?.reload()
                }
            } else {
                showMessage(R.string.msg_back_online)
            }
        }
        wasOffline = !uiState.isOnline
    }

    // Keep WebView lifecycle in sync with Compose host lifecycle
    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            val wv = webViewRef ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> wv.onResume()
                Lifecycle.Event.ON_PAUSE -> {
                    wv.onPause()
                    CookieManager.getInstance().flush()
                }
                Lifecycle.Event.ON_DESTROY -> {
                    CookieManager.getInstance().flush()
                    wv.stopLoading()
                    wv.destroy()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Handle fullscreen video exit, WebView history back, or double-tap-to-exit
    BackHandler(enabled = true) {
        when {
            customVideoView != null -> {
                customVideoCallback?.onCustomViewHidden()
                customVideoView = null
                customVideoCallback = null
                viewModel.setFullscreenVideo(false)
            }
            uiState.isMenuOpen -> {
                viewModel.setMenuOpen(false)
            }
            webViewRef?.canGoBack() == true -> {
                webViewRef?.goBack()
            }
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressTime < 2000L) {
                    (context as? Activity)?.finish()
                } else {
                    lastBackPressTime = now
                    showMessage(R.string.msg_press_back_again)
                }
            }
        }
    }

    val errorState = uiState.pageStatus as? PageStatus.Error

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.ime),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = if (uiState.preferences.fullScreenMode) {
                        Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    } else {
                        Modifier
                    },
                )
            },
            bottomBar = {
                AnimatedVisibility(
                    visible = !uiState.preferences.fullScreenMode && !uiState.isFullscreenVideo,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    BottomControlBar(
                        canGoBack = uiState.canGoBack,
                        canGoForward = uiState.canGoForward,
                        onBack = { webViewRef?.takeIf { it.canGoBack() }?.goBack() },
                        onForward = { webViewRef?.takeIf { it.canGoForward() }?.goForward() },
                        onHome = {
                            viewModel.onRetryStarted()
                            webViewRef?.loadUrl(uiState.homeUrl)
                        },
                        onReload = {
                            viewModel.onRetryStarted()
                            webViewRef?.reload()
                        },
                        onOpenMenu = { viewModel.setMenuOpen(true) },
                    )
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = {
                        viewModel.onRefreshStarted()
                        val wv = webViewRef
                        if (wv != null) {
                            wv.reload()
                        } else {
                            viewModel.onRetryStarted()
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            createConfiguredWebView(
                                context = ctx,
                                homeUrl = uiState.homeUrl,
                                desktopMode = uiState.preferences.desktopMode,
                                callbacks = DellTechWebCallbacks(
                                    onPageStarted = viewModel::onPageStarted,
                                    onProgressChanged = viewModel::onProgressChanged,
                                    onPageFinished = viewModel::onPageFinished,
                                    onTitleChanged = viewModel::onTitleChanged,
                                    onHistoryUpdated = viewModel::onHistoryUpdated,
                                    onPageError = { type, code, failingUrl ->
                                        viewModel.onPageError(type, code, failingUrl)
                                        if (type == PageErrorType.SSL_ERROR) {
                                            showMessage(R.string.msg_ssl_blocked)
                                        }
                                    },
                                    onExternalLinkResult = { opened ->
                                        if (!opened) showMessage(R.string.msg_no_app_found)
                                    },
                                    onDownloadResult = { started ->
                                        showMessage(
                                            if (started) R.string.msg_download_started
                                            else R.string.msg_download_failed,
                                        )
                                    },
                                    onShowFileChooser = launchFileChooser,
                                    onShowCustomView = { view, callback ->
                                        customVideoView = view
                                        customVideoCallback = callback
                                        viewModel.setFullscreenVideo(true)
                                    },
                                    onHideCustomView = {
                                        customVideoView = null
                                        customVideoCallback = null
                                        viewModel.setFullscreenVideo(false)
                                    },
                                ),
                            ).also { webView ->
                                webViewRef = webView
                                if (uiState.isOnline) {
                                    webView.loadUrl(uiState.homeUrl)
                                }
                            }
                        },
                    )
                }

                // Native offline / load-error / SSL-error overlay
                if (errorState != null) {
                    OfflineErrorScreen(
                        errorType = errorState.type,
                        detailCode = errorState.detailCode,
                        hostDisplay = stringResource(R.string.website_display_host),
                        onRetry = {
                            viewModel.onRetryStarted()
                            val targetUrl = errorState.failingUrl?.takeIf { it.startsWith("https://") }
                                ?: uiState.currentUrl.takeIf { it.startsWith("https://") }
                                ?: uiState.homeUrl
                            webViewRef?.loadUrl(targetUrl)
                        },
                        onOpenInBrowser = {
                            val target = errorState.failingUrl ?: uiState.currentUrl
                            val opened = WebIntents.openExternalUrl(context, target)
                            if (!opened) showMessage(R.string.msg_no_app_found)
                        },
                    )
                }

                // Sleek top linear progress bar while loading pages
                AnimatedVisibility(
                    visible = uiState.progress in 1..99 && !uiState.isSplashVisible && errorState == null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    LinearProgressIndicator(
                        progress = { uiState.progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = MaterialTheme.colorScheme.secondary,
                        trackColor = Color.Transparent,
                    )
                }

                // Floating restore pill when bottom control bar is hidden
                if (uiState.preferences.fullScreenMode && !uiState.isFullscreenVideo) {
                    ShowControlsPill(
                        onClick = { viewModel.setFullScreenMode(false) },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(end = 16.dp, bottom = 16.dp),
                    )
                }
            }
        }

        // HTML5 fullscreen video container
        customVideoView?.let { videoView ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            (videoView.parent as? ViewGroup)?.removeView(videoView)
                            addView(
                                videoView,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                ),
                            )
                        }
                    },
                )
            }
        }

        // Branded animated splash overlay on cold start
        SplashOverlay(
            visible = uiState.isSplashVisible,
            progress = uiState.progress,
        )

        // Utility & Preferences Bottom Sheet
        if (uiState.isMenuOpen) {
            AppMenuSheet(
                pageTitle = uiState.pageTitle,
                currentUrl = uiState.currentUrl,
                themeMode = uiState.preferences.themeMode,
                desktopMode = uiState.preferences.desktopMode,
                fullScreenMode = uiState.preferences.fullScreenMode,
                onDismiss = { viewModel.setMenuOpen(false) },
                onShare = {
                    WebIntents.shareLink(context, uiState.currentUrl, uiState.pageTitle)
                },
                onCopyLink = {
                    WebIntents.copyLink(context, uiState.currentUrl)
                    showMessage(R.string.msg_link_copied)
                },
                onOpenInBrowser = {
                    val opened = WebIntents.openExternalUrl(context, uiState.currentUrl)
                    if (!opened) showMessage(R.string.msg_no_app_found)
                },
                onClearCache = {
                    webViewRef?.clearCache(true)
                    showMessage(R.string.msg_cache_cleared)
                    webViewRef?.reload()
                },
                onThemeModeSelected = viewModel::setThemeMode,
                onDesktopModeToggle = { enabled ->
                    viewModel.setDesktopMode(enabled)
                    showMessage(if (enabled) R.string.msg_desktop_on else R.string.msg_desktop_off)
                },
                onFullScreenModeToggle = { enabled ->
                    viewModel.setFullScreenMode(enabled)
                    if (enabled) showMessage(R.string.msg_fullscreen_hint)
                },
            )
        }
    }
}
