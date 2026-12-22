package com.example.universaldownloader

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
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

    fun rotate(toPortrait: Boolean) {
        portrait = toPortrait
        activity.requestedOrientation =
            if (toPortrait) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    BackHandler { onClose() }

    DisposableEffect(player) {
        val oldBrightness = window.attributes.screenBrightness
        val oldOrientation = activity.requestedOrientation
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    rotate(videoSize.height > videoSize.width)
                }
            }
        }
        player.addListener
