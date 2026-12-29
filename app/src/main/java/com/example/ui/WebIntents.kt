package com.example.ui

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.core.net.toUri
import com.example.R

object WebIntents {

    fun isSameSiteHost(url: Uri, homeHost: String): Boolean {
        val host = url.host?.lowercase() ?: return false
        val normalizedHome = homeHost.lowercase().removePrefix("www.")
        val normalizedHost = host.removePrefix("www.")
        return normalizedHost == normalizedHome || normalizedHost.endsWith(".$normalizedHome")
    }

    fun openExternalUrl(context: Context, rawUrl: String): Boolean {
        return try {
            val intent = if (rawUrl.startsWith("intent://", ignoreCase = true)) {
                val parsed = Intent.parseUri(rawUrl, Intent.URI_INTENT_SCHEME)
                if (parsed.resolveActivity(context.packageManager) != null) {
                    parsed
                } else {
                    val fallback = parsed.getStringExtra("browser_fallback_url")
                    if (!fallback.isNullOrBlank()) {
                        Intent(Intent.ACTION_VIEW, fallback.toUri())
                    } else {
                        return false
                    }
                }
            } else {
                Intent(Intent.ACTION_VIEW, rawUrl.toUri())
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun shareLink(context: Context, url: String, title: String?) {
        val shareText = if (!title.isNullOrBlank() && title != url) {
            "$title\n$url"
        } else {
            url
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
            if (!title.isNullOrBlank()) {
                putExtra(Intent.EXTRA_SUBJECT, title)
            }
        }
        val chooser = Intent.createChooser(intent, context.getString(R.string.share_chooser_title))
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (_: Exception) {
            // Ignored if no share targets exist
        }
    }

    fun copyLink(context: Context, url: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = ClipData.newPlainText(context.getString(R.string.app_name), url)
        clipboard?.setPrimaryClip(clip)
    }

    fun enqueueDownload(
        context: Context,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
    ): Boolean {
        return try {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(url.toUri()).apply {
                setMimeType(mimeType)
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrEmpty()) {
                    addRequestHeader("cookie", cookies)
                }
                addRequestHeader("User-Agent", userAgent)
                setTitle(fileName)
                setDescription(context.getString(R.string.app_name))
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                ?: return openExternalUrl(context, url)
            dm.enqueue(request)
            true
        } catch (_: Exception) {
            openExternalUrl(context, url)
        }
    }
}
