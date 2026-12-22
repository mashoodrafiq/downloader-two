package com.example.universaldownloader

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.text.format.Formatter
import android.webkit.URLUtil
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.chaquo.python.Python
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class Option(val label: String, val selector: String)
data class Info(val title: String, val options: List<Option>)
data class Video(val uri: Uri, val name: String, val size: Long)

class MainActivity : ComponentActivity() {
    private var link by mutableStateOf("")
    private var tab by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readShare(intent)
        val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
        if (Build.VERSION.SDK_INT >= 33) ask.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        else if (Build.VERSION.SDK_INT < 29) ask.launch(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE))
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShare(intent)
    }

    private fun readShare(i: Intent?) {
        i?.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
            link = Regex("https?://\\S+").find(text)?.value ?: text
            tab = 0
        }
    }

    private fun start(url: String, title: String, selector: String?) {
        ContextCompat.startForegroundService(this, Intent(this, DownloadService::class.java)
            .putExtra("url", url).putExtra("title", title).putExtra("selector", selector))
    }

    private fun isSocial(url: String): Boolean {
        val host = Uri.parse(url).host?.lowercase() ?: return false
        return listOf("facebook.com", "fb.watch", "fb.com", "instagram.com", "snapchat.com",
            "tiktok.com", "youtube.com", "youtu.be", "twitter.com", "x.com")
            .any { host == it || host.endsWith(".$it") }
    }

    private fun isDirect(url: String): Boolean =
                !isSocial(url) && !url.contains(".m3u8") &&
        OkHttpClient().newCall(Request.Builder().url(url).head().build()).execute().use {
            val type = it.header("Content-Type") ?: ""
            it.isSuccessful && type.isNotEmpty() && !type.startsWith("text/html")
        }

    private fun loadVideos(): List<Video> {
        val result = mutableListOf<Video>()
        val base = MediaStore.Files.getContentUri("external")
        val cols = arrayOf(MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.SIZE)
        contentResolver.query(base, cols, "mime_type LIKE 'video/%'", null,
            "date_added DESC")?.use { c ->
            while (c.moveToNext()) {
                result.add(Video(ContentUris.withAppendedId(base, c.getLong(0)),
                    c.getString(1) ?: "Video", c.getLong(2)))
            }
        }
        return result
    }

    @Composable
    private fun App() {
        var playing by remember { mutableStateOf<Uri?>(null) }
        val current = playing
        if (current != null) {
            PlayerScreen(current) { playing = null }
            return
        }
        Scaffold(bottomBar = {
            NavigationBar {
                listOf("Home", "Videos", "Browser", "Settings").forEachIndexed { i, name ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Text(listOf("🏠", "🎬", "🌐", "⚙️")[i]) }, label = { Text(name) })
                }
            }
        }) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (tab) {
                    0 -> Screen()
                    1 -> Videos { playing = it }
                    2 -> BrowserScreen { url -> link = url; tab = 0 }
                    else -> Settings()
                }
            }
        }
    }

    @Composable
    private fun Videos(play: (Uri) -> Unit) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var videos by remember { mutableStateOf(emptyList<Video>()) }
        var status by remember { mutableStateOf("") }
        val list by tasks.collectAsState()
        LaunchedEffect(list.values.map { it.status }) {
            videos = withContext(Dispatchers.IO) { loadVideos() }
        }
        fun findSubtitle(v: Video) {
            status = "Searching subtitles..."
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        var found = Subtitles.search(v.name, "ur")
                        if (found.isEmpty()) found = Subtitles.search(v.name, "en")
                        if (found.isEmpty()) error("No subtitles found")
                        Subtitles.download(context, found.first().second, v.name)
                    }
                    status = "Subtitle saved to Downloads"
                } catch (e: Exception) {
                    status = "Failed: ${e.message}"
                }
            }
        }
        LazyColumn(Modifier.padding(16.dp)) {
            if (status.isNotEmpty()) item { Text(status) }
            if (videos.isEmpty()) item { Text("No videos yet") }
            items(videos) { v ->
                Column(Modifier.fillMaxWidth().clickable { play(v.uri) }.padding(vertical = 12.dp)) {
                    Text("▶  ${v.name}")
                    Text(Formatter.formatFileSize(context, v.size),
                        style = MaterialTheme.typography.bodySmall)
                    TextButton({ findSubtitle(v) }) { Text("Find subtitles") }
                }
            }
        }
    }

    @Composable
    private fun Settings() {
        val context = LocalContext.current
        val stat = StatFs(Environment.getExternalStorageDirectory().path)
        val free = stat.availableBytes
        val total = stat.totalBytes
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Storage", style = MaterialTheme.typography.titleLarge)
            LinearProgressIndicator((total - free).toFloat() / total, Modifier.fillMaxWidth())
            Text(Formatter.formatFileSize(context, free) + " free of " + Formatter.formatFileSize(context, total))
        }
    }

    @Composable
    private fun Screen() {
        var info by remember { mutableStateOf<Pair<String, Info>?>(null) }
        var message by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val list by tasks.collectAsState()
        val scope = rememberCoroutineScope()
        val clipboard = LocalClipboardManager.current

        fun fetch() {
            val url = link.trim()
            info = null
            message = ""
            busy = true
            scope.launch {
                try {
                    if (withContext(Dispatchers.IO) { isDirect(url) }) {
                        start(url, URLUtil.guessFileName(url, null, null), null)
                    } else {
                        val json = withContext(Dispatchers.IO) {
                            Python.getInstance().getModule("downloader").callAttr("get_info", url).toString()
                        }
                        info = url to Gson().fromJson(json, Info::class.java)
                    }
                } catch (e: Exception) {
                    message = e.message ?: "Could not read this link"
                }
                busy = false
            }
        }

        LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), label = { Text("Paste link") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ link = clipboard.getText()?.text ?: "" }) { Text("Paste") }
                    OutlinedButton({ link = ""; info = null }) { Text("Clear") }
                    Button({ fetch() }, enabled = !busy && link.isNotBlank()) { Text("Fetch") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
            }
            info?.let { (url, data) ->
                item { Text(data.title, style = MaterialTheme.typography.titleMedium) }
                items(data.options) { o ->
                    Button({ start(url, data.title, o.selector) }, Modifier.fillMaxWidth()) { Text(o.label) }
                }
            }
            items(list.values.toList().reversed()) { t ->
                LaunchedEffect(t.id, t.status) {
                    if (t.status.startsWith("Saved")) {
                        delay(3000)
                        tasks.value = tasks.value - t.id
                    }
                }
                Text("${t.name}\n${t.status} ${t.percent}%")
                LinearProgressIndicator(t.percent / 100f, Modifier.fillMaxWidth())
                if (t.status == "Downloading") TextButton({
                    Python.getInstance().getModule("downloader").callAttr("cancel", t.id)
                    setTask(t.id) { it.copy(status = "Cancelling") }
                }) { Text("Cancel") }
                if (t.status.startsWith("Failed")) TextButton({ tasks.value = tasks.value - t.id }) { Text("Remove") }
            }
        }
    }
}
