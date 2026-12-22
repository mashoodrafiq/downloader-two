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
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button({ if (player.isPlaying) player.pause() else player.play() }) { Text("⏯") }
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
