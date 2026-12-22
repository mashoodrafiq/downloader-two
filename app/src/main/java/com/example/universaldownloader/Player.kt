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
            val item = MediaItem.Builder()
                .setUri(uri)
                .setSubtitleConfigurations(listOf(config))
                .build()
            player.setMediaItem(item, player.currentPosition)
            player.prepare()
            hasSub = true
            showSubtitles(true)
            hint = "Subtitle added"
        }
        player.play()
    }

    fun pickSubtitle() {
        player.pause()
        picker.launch(arrayOf("*/*"))
    }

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
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
            activity.requestedOrientation = oldOrientation
            window.attributes = window.attributes.apply { screenBrightness = oldBrightness }
        }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            delay(500)
        }
    }
    LaunchedEffect(hint) {
        delay(1000)
        hint = ""
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { PlayerView(it).apply { useController = false; keepScreenOn = true } },
            update = {
                it.player = player
                it.resizeMode = if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            modifier = Modifier.fillMaxSize()
        )
        Box(Modifier.fillMaxSize()
            .pointerInput(player) {
                detectTapGestures(
                    onTap = { controls = !controls },
                    onDoubleTap = {
                        val step = if (it.x < size.width / 2) -10000L else 10000L
                        player.seekTo((player.currentPosition + step).coerceAtLeast(0L))
                        hint = if (step < 0) "-10 sec" else "+10 sec"
                    })
            }
            .pointerInput(Unit) {
                var left = true
                var level = 0f
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                detectVerticalDragGestures(onDragStart = {
                    left = it.x < size.width / 2
                    level = if (left) audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
                        else window.attributes.screenBrightness.let { b -> if (b < 0) 0.5f else b }
                }) { change, drag ->
                    change.consume()
                    level = (level - drag / size.height).coerceIn(0f, 1f)
                    if (left) {
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (level * max).toInt(), 0)
                        hint = "Volume ${(level * 100).toInt()}%"
                    } else {
                        window.attributes = window.attributes.apply {
                            screenBrightness = level.coerceAtLeast(0.01f)
                        }
                        hint = "Brightness ${(level * 100).toInt()}%"
                    }
                }
            })
        if (hint.isNotEmpty()) Text(hint, Modifier.align(Alignment.Center), color = Color.White)
        if (controls) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp)) {
            Slider(
                value = position.toFloat(),
                onValueChange = { position = it.toLong(); player.seekTo(position) },
                valueRange = 0f..player.duration.coerceAtLeast(1L).toFloat()
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Button({ if (player.isPlaying) player.pause() else player.play() }) { Text("⏯") }
                Button({ if (hasSub) showSubtitles(!subOn) else pickSubtitle() }) {
                    Text(if (subOn) "CC ✓" else "CC")
                }
                if (hasSub) Button({ pickSubtitle() }) { Text("SRT") }
                Button({
                    speed = if (speed >= 2f) 0.5f else speed + 0.25f
                    player.setPlaybackSpeed(speed)
                }) { Text("${speed}x") }
                Button({ zoom = !zoom }) { Text(if (zoom) "Fit" else "Zoom") }
                Button({ rotate(!portrait) }) { Text("⟳") }
            }
        }
    }
}
