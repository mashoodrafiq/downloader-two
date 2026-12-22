package com.example.universaldownloader

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.webkit.URLUtil
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.chaquo.python.Python
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class Option(val label: String, val selector: String)
data class Info(val title: String, val options: List<Option>)

class MainActivity : ComponentActivity() {
    private var link by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readShare(intent)
        val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
        if (Build.VERSION.SDK_INT >= 33) ask.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        else if (Build.VERSION.SDK_INT < 29) ask.launch(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE))
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Screen() }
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
        }
    }

    private fun start(url: String, title: String, selector: String?) {
        ContextCompat.startForegroundService(this, Intent(this, DownloadService::class.java)
            .putExtra("url", url).putExtra("title", title).putExtra("selector", selector))
    }

    private fun isDirect(url: String): Boolean =
        OkHttpClient().newCall(Request.Builder().url(url).head().build()).execute().use {
            val type = it.header("Content-Type") ?: ""
            it.isSuccessful && type.isNotEmpty() && !type.startsWith("text/html")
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
