package com.example.universaldownloader

import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.*
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream

private const val HOME = "https://www.google.com/"

private val pageSites = listOf("facebook.com", "instagram.com", "snapchat.com",
    "tiktok.com", "youtube.com", "youtu.be", "twitter.com", "x.com")

private val adHosts = listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com",
    "adservice.google.com", "imasdk.googleapis.com", "google-analytics.com", "adnxs.com",
    "adsrvr.org", "amazon-adsystem.com", "taboola.com", "outbrain.com", "criteo.com",
    "criteo.net", "pubmatic.com", "rubiconproject.com", "openx.net", "popads.net",
    "popcash.net", "propellerads.com", "onclickads.net", "adsterra.com", "exoclick.com",
    "juicyads.com", "trafficjunky.net", "mgid.com", "revcontent.com", "scorecardresearch.com",
    "hilltopads.net", "clickadu.com", "admaven.com", "adform.net", "smartadserver.com")

private fun matches(url: Uri, list: List<String>): Boolean {
    val host = url.host?.lowercase() ?: return false
    return list.any { host == it || host.endsWith(".$it") }
}

private fun site(url: Uri): String {
    val parts = (url.host?.lowercase() ?: "").split(".")
    val count = if (parts.size > 2 && parts.last().length == 2 && parts[parts.size - 2].length <= 3) 3 else 2
    return parts.takeLast(count).joinToString(".")
}

private fun isVideoPage(url: String): Boolean {
    if (!matches(Uri.parse(url), pageSites)) return false
    return listOf("/shorts/", "/watch", "/reel", "/video/", "youtu.be/").any { url.contains(it) }
}

private class Tab {
    lateinit var web: WebView
    var url by mutableStateOf(HOME)
    var title by mutableStateOf("New tab")
    var video by mutableStateOf("")
    var canBack by mutableStateOf(false)
}

private val tabs = mutableStateListOf<Tab>()
private var current by mutableStateOf(0)

private fun createTab(context: Context, start: String): Tab {
    val tab = Tab()
    val web = WebView(MutableContextWrapper(context))
    tab.web = web
    web.layoutParams = ViewGroup.LayoutParams(-1, -1)
    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.settings.setSupportMultipleWindows(true)
    CookieManager.getInstance().setAcceptCookie(true)
    web.webChromeClient = object : WebChromeClient() {
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture) return false
            val next = createTab((view.context as MutableContextWrapper).baseContext, "")
            tabs.add(next)
            current = tabs.lastIndex
            (resultMsg.obj as WebView.WebViewTransport).webView = next.web
            resultMsg.sendToTarget()
            return true
        }
    }
    web.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme
            if (scheme != "https" && scheme != "http") return true
            if (matches(request.url, adHosts)) return true
            if (!request.isForMainFrame) return false
            val from = view.url?.let { Uri.parse(it) } ?: return false
            val trusted = pageSites + "google.com"
            if (matches(from, trusted) || matches(request.url, trusted)) return false
            if (site(from) == site(request.url)) return false
            if (request.hasGesture()) {
                val base = (view.context as MutableContextWrapper).baseContext
                tabs.add(createTab(base, request.url.toString()))
                current = tabs.lastIndex
            }
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (matches(request.url, adHosts)) {
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            }
            val path = request.url.path?.lowercase() ?: ""
            if (path.endsWith(".m3u8") || path.endsWith(".mp4") || path.endsWith(".webm")) {
                if (tab.video.isEmpty() || (path.endsWith(".m3u8") && !tab.video.contains(".m3u8"))) {
                    tab.video = request.url.toString()
                }
            }
            return null
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            tab.video = ""
            tab.url = url
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (url != tab.url) tab.video = ""
            tab.url = url
            tab.canBack = view.canGoBack()
        }

        override fun onPageFinished(view: WebView, url: String) {
            tab.title = view.title ?: url
            tab.canBack = view.canGoBack()
        }
    }
    if (start.isNotEmpty()) web.loadUrl(start)
    return tab
}

private fun downloadLink(tab: Tab): String {
    if (matches(Uri.parse(tab.url), pageSites) || tab.video.isEmpty()) return tab.url
    val daily = Regex("dailymotion\\.com/cdn/manifest/video/([A-Za-z0-9]+)\\.m3u8").find(tab.video)
    return daily?.let { "https://www.dailymotion.com/video/" + it.groupValues[1] } ?: tab.video
}

@Composable
fun BrowserScreen(onDownload: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    remember { if (tabs.isEmpty()) tabs.add(createTab(context, HOME)) }
    val tab = tabs[current.coerceIn(0, tabs.lastIndex)]
    var address by remember(tab, tab.url) { mutableStateOf(tab.url) }
    var menu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val source = remember { MutableInteractionSource() }

    LaunchedEffect(tab) {
        var last = 0L
        source.interactions.collect {
            if (it is PressInteraction.Release) {
                val now = System.currentTimeMillis()
                if (now - last < 400) {
                    clipboard.setText(AnnotatedString(tab.url))
                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                }
                last = now
            }
        }
    }

    fun newTab() {
        tabs.add(createTab(context, HOME))
        current = tabs.lastIndex
    }

    fun close(index: Int) {
        val old = tabs.removeAt(index)
        (old.web.parent as? ViewGroup)?.removeView(old.web)
        old.web.destroy()
        if (index < current) current--
        if (tabs.isEmpty()) tabs.add(createTab(context, HOME))
        current = current.coerceIn(0, tabs.lastIndex)
    }

    fun back() {
        if (tab.web.canGoBack()) tab.web.goBack()
        else if (tabs.size > 1) close(current)
        else tab.web.loadUrl(HOME)
    }

    fun open() {
        val text = address.trim()
        tab.web.loadUrl(when {
            text.startsWith("http") -> text
            text.contains(".") && !text.contains(" ") -> "https://$text"
            else -> "https://www.google.com/search?q=" + Uri.encode(text)
        })
        tab.web.requestFocus()
    }

    fun download() {
        CookieManager.getInstance().flush()
        onDownload(downloadLink(tab))
    }

    BackHandler(tab.canBack || tabs.size > 1) { back() }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            address, { address = it }, Modifier.fillMaxWidth().padding(horizontal = 8.dp), singleLine = true,
            interactionSource = source,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { open() })
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically) {
            TextButton({ back() }) { Text("◀ Back") }
            TextButton({ tab.web.reload() }) { Text("⟳") }
            Box {
                TextButton({ menu = true }) { Text("Tabs (${tabs.size})") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("+ New tab") }, { newTab(); menu = false })
                    tabs.forEachIndexed { i, t ->
                        DropdownMenuItem(
                            { Text((if (i == current) "● " else "") + t.title.take(28)) },
                            { current = i; menu = false },
                            trailingIcon = { TextButton({ close(i); menu = false }) { Text("✕") } }
                        )
                    }
                }
            }
            TextButton({ download() }) { Text("⬇") }
        }
        if (tab.video.isNotEmpty() || isVideoPage(tab.url)) {
            Button({ download() }, Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                Text("⬇ Download video")
            }
        }
        AndroidView(
            factory = { FrameLayout(it) },
            update = { frame ->
                val web = tab.web
                if (web.parent !== frame) {
                    (web.parent as? ViewGroup)?.removeView(web)
                    frame.removeAllViews()
                    (web.context as MutableContextWrapper).baseContext = frame.context
                    frame.addView(web)
                }
            },
            onRelease = { it.removeAllViews() },
            modifier = Modifier.weight(1f).fillMaxWidth()
        )
    }
}
