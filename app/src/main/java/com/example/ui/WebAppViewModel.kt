package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AppPreferences
import com.example.data.NetworkMonitor
import com.example.data.PreferencesRepository
import com.example.data.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PageErrorType {
    OFFLINE,
    LOAD_FAILED,
    SSL_ERROR,
}

sealed interface PageStatus {
    data object Loading : PageStatus
    data object Loaded : PageStatus
    data class Error(
        val type: PageErrorType,
        val detailCode: String? = null,
        val failingUrl: String? = null,
    ) : PageStatus
}

data class WebAppUiState(
    val homeUrl: String,
    val currentUrl: String,
    val pageTitle: String = "",
    val progress: Int = 0,
    val isRefreshing: Boolean = false,
    val isSplashVisible: Boolean = true,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isOnline: Boolean = true,
    val isMenuOpen: Boolean = false,
    val isFullscreenVideo: Boolean = false,
    val pageStatus: PageStatus = PageStatus.Loading,
    val preferences: AppPreferences = AppPreferences(),
)

class WebAppViewModel(application: Application) : AndroidViewModel(application) {

    private val preferencesRepository = PreferencesRepository(application)
    private val networkMonitor = NetworkMonitor(application)
    private val homeUrl = application.getString(R.string.website_url)

    private val _uiState = MutableStateFlow(
        WebAppUiState(
            homeUrl = homeUrl,
            currentUrl = homeUrl,
            pageTitle = application.getString(R.string.app_name),
            isOnline = networkMonitor.isCurrentlyOnline(),
            pageStatus = if (networkMonitor.isCurrentlyOnline()) {
                PageStatus.Loading
            } else {
                PageStatus.Error(type = PageErrorType.OFFLINE, failingUrl = homeUrl)
            },
            isSplashVisible = networkMonitor.isCurrentlyOnline(),
        )
    )
    val uiState: StateFlow<WebAppUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                _uiState.update { it.copy(preferences = prefs) }
            }
        }

        viewModelScope.launch {
            networkMonitor.isOnline.collect { online ->
                _uiState.update { state ->
                    state.copy(isOnline = online)
                }
            }
        }

        // Safety fallback so the splash screen never blocks indefinitely on slow networks
        viewModelScope.launch {
            delay(2800L)
            dismissSplash()
        }
    }

    fun onPageStarted(url: String?) {
        _uiState.update { state ->
            state.copy(
                currentUrl = url ?: state.currentUrl,
                progress = if (state.progress < 12) 12 else state.progress,
                pageStatus = PageStatus.Loading,
            )
        }
    }

    fun onProgressChanged(progress: Int) {
        _uiState.update { state ->
            val hideSplash = state.isSplashVisible && progress >= 70
            state.copy(
                progress = progress.coerceIn(0, 100),
                isSplashVisible = if (hideSplash) false else state.isSplashVisible,
                isRefreshing = if (progress >= 100) false else state.isRefreshing,
            )
        }
    }

    fun onPageFinished(url: String?, title: String?, canGoBack: Boolean, canGoForward: Boolean) {
        _uiState.update { state ->
            val keepError = state.pageStatus is PageStatus.Error &&
                (state.pageStatus.failingUrl == null || state.pageStatus.failingUrl == url)
            state.copy(
                currentUrl = url ?: state.currentUrl,
                pageTitle = title?.takeIf { it.isNotBlank() } ?: state.pageTitle,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                progress = 100,
                isRefreshing = false,
                isSplashVisible = false,
                pageStatus = if (keepError) state.pageStatus else PageStatus.Loaded,
            )
        }
    }

    fun onTitleChanged(title: String?) {
        if (!title.isNullOrBlank()) {
            _uiState.update { it.copy(pageTitle = title) }
        }
    }

    fun onHistoryUpdated(canGoBack: Boolean, canGoForward: Boolean) {
        _uiState.update { it.copy(canGoBack = canGoBack, canGoForward = canGoForward) }
    }

    fun onPageError(type: PageErrorType, detailCode: String?, failingUrl: String?) {
        _uiState.update { state ->
            state.copy(
                progress = 100,
                isRefreshing = false,
                isSplashVisible = false,
                pageStatus = PageStatus.Error(
                    type = type,
                    detailCode = detailCode,
                    failingUrl = failingUrl,
                ),
            )
        }
    }

    fun onRefreshStarted() {
        _uiState.update { it.copy(isRefreshing = true, pageStatus = PageStatus.Loading) }
    }

    fun onRetryStarted() {
        val online = networkMonitor.isCurrentlyOnline()
        _uiState.update { state ->
            state.copy(
                isOnline = online,
                progress = 12,
                pageStatus = if (online) {
                    PageStatus.Loading
                } else {
                    PageStatus.Error(type = PageErrorType.OFFLINE, failingUrl = state.currentUrl)
                },
            )
        }
    }

    fun dismissSplash() {
        _uiState.update { it.copy(isSplashVisible = false) }
    }

    fun setMenuOpen(open: Boolean) {
        _uiState.update { it.copy(isMenuOpen = open) }
    }

    fun setFullscreenVideo(active: Boolean) {
        _uiState.update { it.copy(isFullscreenVideo = active) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun setDesktopMode(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setDesktopMode(enabled) }
    }

    fun setFullScreenMode(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setFullScreenMode(enabled) }
    }
}
