package com.example.universaldownloader

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun BrowserScreen(onDownload: (String) -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var canBack by remember { mutableStateOf(false) }

    BackHandler(canBack) { web?.goBack() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({ web?.loadUrl("https://www.instagram.com/") }) { Text("Instagram") }
            TextButton({ web?.loadUrl("https://m.facebook.com/") }) { Text("Facebook") }
            TextButton({ web?.loadUrl("https://www.snapchat.com/") }) { Text("Snapchat") }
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

                        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                            canBack = view.canGoBack()
                        }
                    }
                    loadUrl("https://www.instagram.com/")
                    web = this
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth()
        )
        Button(
            {
                CookieManager.getInstance().flush()
                web?.url?.let(onDownload)
            },
            Modifier.fillMaxWidth().padding(8.dp)
        ) { Text("Download this page") }
    }
}
