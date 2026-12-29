package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import com.example.ui.PageErrorType
import com.example.ui.WebIntents

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

class DellTechWebCallbacks(
    val onPageStarted: (String?) -> Unit,
    val onProgressChanged: (Int) -> Unit,
    val onPageFinished: (url: String?, title: String?, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    val onTitleChanged: (String?) -> Unit,
    val onHistoryUpdated: (canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    val onPageError: (PageErrorType, detailCode: String?, failingUrl: String?) -> Unit,
    val onExternalLinkResult: (opened: Boolean) -> Unit,
    val onDownloadResult: (started: Boolean) -> Unit,
    val onShowFileChooser: (
        callback: ValueCallback<Array<android.net.Uri>>,
        acceptTypes: Array<String>,
        allowMultiple: Boolean,
    ) -> Boolean,
    val onShowCustomView: (View, WebChromeClient.CustomViewCallback) -> Unit,
    val onHideCustomView: () -> Unit,
)

@SuppressLint("SetJavaScriptEnabled")
fun createConfiguredWebView(
    context: android.content.Context,
    homeUrl: String,
    desktopMode: Boolean,
    callbacks: DellTechWebCallbacks,
): WebView {
    val homeHost = homeUrl.toUri().host.orEmpty()
    val defaultMobileUa = WebSettings.getDefaultUserAgent(context)

    return WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = true
        isHorizontalScrollBarEnabled = false
        setTag(com.example.R.id.webview_mobile_ua_tag, defaultMobileUa)

        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = if (desktopMode) DESKTOP_USER_AGENT else defaultMobileUa
        }

        val configuredWebView = this
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(configuredWebView, true)
        }

        setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            val started = WebIntents.enqueueDownload(
                context = context,
                url = url,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
            )
            callbacks.onDownloadResult(started)
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()

                return when {
                    scheme == "http" || scheme == "https" -> {
                        if (WebIntents.isSameSiteHost(uri, homeHost)) {
                            false
                        } else {
                            val opened = WebIntents.openExternalUrl(context, uri.toString())
                            callbacks.onExternalLinkResult(opened)
                            true
                        }
                    }

                    else -> {
                        val opened = WebIntents.openExternalUrl(context, uri.toString())
                        callbacks.onExternalLinkResult(opened)
                        true
                    }
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                callbacks.onPageStarted(url)
                callbacks.onHistoryUpdated(view?.canGoBack() == true, view?.canGoForward() == true)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                CookieManager.getInstance().flush()
                callbacks.onPageFinished(
                    url,
                    view?.title,
                    view?.canGoBack() == true,
                    view?.canGoForward() == true,
                )
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                callbacks.onHistoryUpdated(view?.canGoBack() == true, view?.canGoForward() == true)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    val code = error?.errorCode
                    val isOfflineCode = code == ERROR_HOST_LOOKUP ||
                        code == ERROR_CONNECT ||
                        code == ERROR_TIMEOUT ||
                        code == ERROR_IO
                    val type = if (isOfflineCode) PageErrorType.OFFLINE else PageErrorType.LOAD_FAILED
                    val label = error?.description?.toString()?.takeIf { it.isNotBlank() }
                        ?: code?.toString()
                    callbacks.onPageError(type, label, request.url?.toString())
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?,
            ) {
                // Never bypass SSL verification; block unsafe connections explicitly.
                handler?.cancel()
                val primaryCode = error?.primaryError?.let { "SSL_$it" }
                callbacks.onPageError(PageErrorType.SSL_ERROR, primaryCode, error?.url)
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                callbacks.onProgressChanged(newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                callbacks.onTitleChanged(title)
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val tempWebView = WebView(context).apply {
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            popupView: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val targetUri = request?.url ?: return true
                            val scheme = targetUri.scheme?.lowercase().orEmpty()
                            if ((scheme == "http" || scheme == "https") &&
                                WebIntents.isSameSiteHost(targetUri, homeHost)
                            ) {
                                view?.loadUrl(targetUri.toString())
                            } else {
                                val opened = WebIntents.openExternalUrl(context, targetUri.toString())
                                callbacks.onExternalLinkResult(opened)
                            }
                            popupView?.destroy()
                            return true
                        }
                    }
                }
                transport.webView = tempWebView
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<android.net.Uri>>?,
                fileChooserParams: FileChooserParams?,
            ): Boolean {
                val callback = filePathCallback ?: return false
                val acceptTypes = fileChooserParams?.acceptTypes ?: emptyArray()
                val allowMultiple = fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                return callbacks.onShowFileChooser(callback, acceptTypes, allowMultiple)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view != null && callback != null) {
                    callbacks.onShowCustomView(view, callback)
                }
            }

            override fun onHideCustomView() {
                callbacks.onHideCustomView()
            }
        }
    }
}

fun applyDesktopMode(webView: WebView, desktopMode: Boolean) {
    val defaultMobileUa = webView.getTag(com.example.R.id.webview_mobile_ua_tag) as? String
        ?: WebSettings.getDefaultUserAgent(webView.context)
    val desiredUa = if (desktopMode) DESKTOP_USER_AGENT else defaultMobileUa
    if (webView.settings.userAgentString != desiredUa) {
        webView.settings.userAgentString = desiredUa
        webView.reload()
    }
}
