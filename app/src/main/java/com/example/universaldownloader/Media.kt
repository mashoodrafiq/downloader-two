package com.example.universaldownloader

import android.content.ContentValues
import android.content.Context
import android.media.*
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.nio.ByteBuffer

fun merge(a: File, b: File, out: File) {
    val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val sources = listOf(a, b).map { file ->
        val ex = MediaExtractor().apply { setDataSource(file.path) }
        ex.selectTrack(0)
        ex to muxer.addTrack(ex.getTrackFormat(0))
    }
    muxer.start()
    val buffer = ByteBuffer.allocate(8 * 1024 * 1024)
    val info = MediaCodec.BufferInfo()
    for ((ex, track) in sources) {
        while (true) {
            val size = ex.readSampleData(buffer, 0)
            if (size < 0) break
            val flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            info.set(0, size, ex.sampleTime, flags)
            muxer.writeSampleData(track, buffer, info)
            ex.advance()
        }
        ex.release()
    }
    muxer.stop()
    muxer.release()
}

fun publish(context: Context, file: File, name: String) {
    val mime = MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
        }
        val uri = context.contentResolver
            .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Cannot save file")
        context.contentResolver.openOutputStream(uri)!!.use { out ->
            file.inputStream().use { it.copyTo(out) }
        }
    } else {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        file.copyTo(File(dir, "${System.currentTimeMillis()}_$name"))
        MediaScannerConnection.scanFile(context, arrayOf(dir.path), null, null)
    }
}
