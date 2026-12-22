package com.example.universaldownloader

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private var lastPage = "https://www.google.com/"

private val pageSites = listOf("facebook.com", "instagram.com", "snapchat.com",
    "tiktok.com", "youtube.com", "youtu.be", "twitter.com", "x.com")

@Composable
fun BrowserScreen(onDownload: (String) -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var canBack by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(lastPage) }
    var address by remember { mutableStateOf(lastPage) }
    var video by remember { mutableStateOf("") }

    BackHandler(canBack) { web?.goBack() }

    fun open() {
        val text = address.trim()
        val url = when {
            text.startsWith("http") -> text
            text.contains(".") && !text.contains(" ") -> "https://$text"
            else -> "https://www.google.com/search?q=" + Uri.encode(text)
        }
        web?.loadUrl(url)
        web?.requestFocus()
    }

    fun download() {
        CookieManager.getInstance().flush()
        val host = Uri.parse(page).host ?: ""
        val social = pageSites.any { host == it || host.endsWith(".$it") }
        onDownload(if (social || video.isEmpty()) page else video)
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ web?.goBack() }, enabled = canBack) { Text("◀") }
            OutlinedTextField(
                address, { address = it }, Modifier.weight(1f), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { open() })
            )
            TextButton({ web?.reload() }) { Text("⟳") }
            TextButton({ download() }) { Text("⬇") }
        }
        if (video.isNotEmpty()) {
            Button({ download() }, Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                Text("⬇ Download video")
            }
        }
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.url.scheme != "https" && request.url.scheme != "http"

                        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                            video = ""
                            page = url
                            address = url
                        }

                        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                            if (url != page) video = ""
                            page = url
                            address = url
                            lastPage = url
                            canBack = view.canGoBack()
                        }

                        override fun shouldInterceptRequest(
                            view: WebView, request: WebResourceRequest
                        ): WebResourceResponse? {
                            val path = request.url.path?.lowercase() ?: ""
                            val found = request.url.toString()
                            if (path.endsWith(".m3u8") || path.endsWith(".mp4") || path.endsWith(".webm")) {
                                view.post {
                                    if (video.isEmpty() || (path.endsWith(".m3u8") && !video.contains(".m3u8"))) {
                                        video = found
                                    }
                                }
                            }
                            return null
                        }
                    }
                    loadUrl(lastPage)
                    web = this
                }
            },
            onRelease = { it.destroy() },
            modifier = Modifier.weight(1f).fillMaxWidth()
        )
    }
}
