package com.example.universaldownloader

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object Subtitles {
    private const val BASE = "https://api.opensubtitles.com/api/v1"
    private val http = OkHttpClient()

    private fun req(url: String) = Request.Builder().url(url)
        .header("Api-Key", BuildConfig.OS_KEY)
        .header("User-Agent", "UniversalDownloader v1.0")
        .header("Accept", "application/json")

    fun search(name: String, lang: String): List<Pair<String, String>> {
        val query = name.substringBeforeLast('.').replace(Regex("[._]"), " ")
        val url = "$BASE/subtitles?languages=$lang&query=" + java.net.URLEncoder.encode(query, "UTF-8")
        http.newCall(req(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("Search failed ${r.code}")
            val data = JsonParser.parseString(r.body!!.string()).asJsonObject.getAsJsonArray("data")
            return data.take(10).map {
                val a = it.asJsonObject.getAsJsonObject("attributes")
                val fileId = a.getAsJsonArray("files")[0].asJsonObject["file_id"].asString
                a["release"].asString to fileId
            }
        }
    }

    fun download(context: Context, fileId: String, videoName: String): String {
        val body = "{\"file_id\":$fileId}".toRequestBody("application/json".toMediaType())
        val link = http.newCall(req("$BASE/download").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) error("Download failed ${r.code}")
            JsonParser.parseString(r.body!!.string()).asJsonObject["link"].asString
        }
        val text = http.newCall(Request.Builder().url(link).build()).execute().use { it.body!!.bytes() }
        val name = videoName.substringBeforeLast('.') + ".srt"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/x-subrip")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Cannot save subtitle")
        context.contentResolver.openOutputStream(uri)!!.use { it.write(text) }
        return uri.toString()
    }
}
