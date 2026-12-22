package com.example.universaldownloader

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(uri: Uri, onClose: () -> Unit) {
    val context = LocalContext.current
    val activity = context as Activity
    val window = activity.window
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            play()
        }
    }
    var controls by remember { mutableStateOf(true) }
    var zoom by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(1f) }
    var position by remember { mutableStateOf(0L) }
    var hint by remember { mutableStateOf("") }
    var portrait by remember { mutableStateOf(false) }
    var hasSub by remember(uri) { mutableStateOf(false) }
    var subOn by remember(uri) { mutableStateOf(false) }

    fun showSubtitles(on: Boolean) {
        subOn = on
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on)
            .build()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { sub ->
        if (sub != null) {
            val config = MediaItem.SubtitleConfiguration.Builder(sub)
                .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            val item = MediaItem.B
