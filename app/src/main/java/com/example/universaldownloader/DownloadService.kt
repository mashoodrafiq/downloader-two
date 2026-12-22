package com.example.universaldownloader

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.chaquo.python.Python
import com.google.gson.Gson
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

data class Task(val id: String, val name: String, val percent: Int = 0, val status: String = "Downloading")
val tasks = MutableStateFlow<Map<String, Task>>(emptyMap())

fun setTask(id: String, change: (Task) -> Task) =
    tasks.update { m -> m[id]?.let { m + (id to change(it)) } ?: m }

class Progress(private val id: String) {
    fun onProgress(percent: Int) { setTask(id) { it.copy(percent = percent) } }
}

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var active = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val url = intent?.getStringExtra("url") ?: return START_NOT_STICKY
        val selector = intent.getStringExtra("selector")
        val title = intent.getStringExtra("title") ?: "download"
        val id = System.currentTimeMillis().toString()
        val note = NotificationCompat.Builder(this, "dl")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading").setOngoing(true).build()
        ServiceCompat.startForeground(this, 1, note,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        active++
        tasks.update { it + (id to Task(id, title)) }
        scope.launch {
            val dir = File(cacheDir, id).apply { mkdirs() }
            try {
                withContext(Dispatchers.IO) {
                    if (selector == null) direct(url, dir, title, id) else media(url, selector, dir, title, id)
                }
                setTask(id) { it.copy(percent = 100, status = "Saved to Downloads") }
            } catch (e: Exception) {
                if (e.message?.contains("Cancelled") == true) tasks.update { it - id }
                else setTask(id) { it.copy(status = "Failed: ${e.message}") }
            } finally {
                dir.deleteRecursively()
                if (--active == 0) {
                    ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").take(80)

    private fun media(url: String, selector: String, dir: File, title: String, id: String) {
        val json = Python.getInstance().getModule("downloader")
            .callAttr("download", url, selector, dir.path, id, Progress(id)).toString()
        val files = Gson().fromJson(json, Array<String>::class.java).map { File(it) }
        val result = if (files.size == 2) {
            val video = files.first { it.extension == "mp4" }
            val audio = files.first { it != video }
            File(dir, "merged.mp4").also { merge(video, audio, it) }
        } else files.single()
        publish(this, result, "${safe(title)}.${result.extension}")
    }

    private fun direct(url: String, dir: File, title: String, id: String) {
        OkHttpClient().newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("Server error ${r.code}")
            val body = r.body ?: error("Empty file")
            val total = body.contentLength()
            val file = File(dir, safe(title))
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    var done = 0L
                    while (true) {
                        if (tasks.value[id]?.status == "Cancelling") error("Cancelled")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) setTask(id) { it.copy(percent = (done * 100 / total).toInt()) }
                    }
                }
            }
            publish(this, file, file.name)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
