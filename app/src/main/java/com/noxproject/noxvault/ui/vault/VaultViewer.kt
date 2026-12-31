package com.noxproject.noxvault.ui.vault

import android.media.MediaPlayer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.noxproject.noxvault.data.vault.VaultItem
import com.noxproject.noxvault.data.vault.VaultMediaDataSource
import com.noxproject.noxvault.data.vault.VaultStore
import com.noxproject.noxvault.ui.theme.NoxColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Full-screen viewer over [items]. Everything is decrypted in memory only: photos are decoded from bytes,
 * videos stream from the encrypted file through a MediaDataSource into a secure surface.
 */
@Composable
fun VaultViewer(
    vault: VaultStore,
    items: List<VaultItem>,
    startId: String,
    onClose: () -> Unit,
    onDelete: (VaultItem) -> Unit,
    onEdit: (VaultItem) -> Unit
) {
    // Close when nothing is left (done in an effect, never directly during composition).
    LaunchedEffect(items.isEmpty()) { if (items.isEmpty()) onClose() }
    if (items.isEmpty()) return

    BackHandler { onClose() }

    val start = remember { items.indexOfFirst { it.id == startId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = start) { items.size }
    var chrome by remember { mutableStateOf(true) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            key = { items.getOrNull(it)?.id ?: it }
        ) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            val active = pager.currentPage == page
            if (item.video) {
                VideoPage(vault, item, active, chrome) { chrome = !chrome }
            } else {
                PhotoPage(vault, item, active) { chrome = !chrome }
            }
        }

        if (chrome) {
            val current = items.getOrNull(pager.currentPage)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x99000000))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, "Back", tint = Color.White) }
                Text(
                    "${pager.currentPage + 1} / ${items.size}",
                    color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f)
                )
                if (current != null && current.isImage) {
                    TextButton(onClick = { onEdit(current) }) { Text("Edit", color = Color.White) }
                }
                if (current != null) {
                    IconButton(onClick = { onDelete(current) }) { Icon(Icons.Filled.Delete, "Delete", tint = NoxColors.Danger) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------ photo

@Composable
private fun PhotoPage(vault: VaultStore, item: VaultItem, active: Boolean, onToggleChrome: () -> Unit) {
    val bmp by produceState<ImageBitmap?>(null, item.id) {
        value = withContext(Dispatchers.IO) {
            try { vault.decodePhoto(item, 2560)?.asImageBitmap() } catch (e: Throwable) { null }
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(active) {
        if (!active) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    fun clamp(o: Offset, s: Float): Offset {
        val maxX = box.width * (s - 1f) / 2f
        val maxY = box.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onToggleChrome() },
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            offset = Offset.Zero
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val down = event.changes.count { it.pressed }
                        if (down >= 1 && (down >= 2 || scale > 1f)) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid()
                            val newScale = (scale * zoom).coerceIn(1f, 6f)
                            if (!centroid.isSpecified || zoom.isNaN() || newScale.isNaN()) {
                                // nothing usable in this event
                            } else if (newScale <= 1f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                val z = newScale / scale
                                val c = centroid - Offset(box.width / 2f, box.height / 2f)
                                offset = clamp(offset * z + c * (1f - z) + pan, newScale)
                                scale = newScale
                            }
                            event.changes.forEach { ch: PointerInputChange -> if (ch.positionChanged()) ch.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        } else {
            Text(
                "Opening…", color = NoxColors.Slate, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.Center), textAlign = TextAlign.Center
            )
        }
    }
}

// ------------------------------------------------------------------------------------------ video

private fun fmt(ms: Int): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun VideoPage(vault: VaultStore, item: VaultItem, active: Boolean, showControls: Boolean, onToggleChrome: () -> Unit) {
    var surface by remember { mutableStateOf<Surface?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var prepared by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var pos by remember { mutableIntStateOf(0) }
    var dur by remember { mutableIntStateOf(item.durationMs.toInt()) }
    var vw by remember { mutableIntStateOf(0) }
    var vh by remember { mutableIntStateOf(0) }
    var drag by remember { mutableStateOf<Float?>(null) }

    // The player only exists while this page is the visible one and its surface exists.
    DisposableEffect(active, surface) {
        val s = surface
        if (!active || s == null) {
            onDispose { }
        } else {
            var mp: MediaPlayer? = null
            try {
                val reader = vault.openReader(item)
                val p = MediaPlayer()
                mp = p
                p.setDataSource(VaultMediaDataSource(reader))
                p.setSurface(s)
                p.setOnPreparedListener {
                    prepared = true
                    dur = it.duration
                    it.start()
                    playing = true
                }
                p.setOnVideoSizeChangedListener { _, w, h ->
                    vw = w
                    vh = h
                }
                p.setOnCompletionListener {
                    playing = false
                    pos = dur
                }
                p.setOnErrorListener { _, _, _ ->
                    failed = true
                    true
                }
                p.prepareAsync()
                player = p
            } catch (e: Exception) {
                failed = true
            }
            onDispose {
                player = null
                prepared = false
                playing = false
                try { mp?.release() } catch (_: Exception) { }
            }
        }
    }

    LaunchedEffect(playing, prepared) {
        while (playing && prepared) {
            try { pos = player?.currentPosition ?: pos } catch (_: Exception) { }
            delay(300)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onToggleChrome() }) },
        contentAlignment = Alignment.Center
    ) {
        val ratio = if (vw > 0 && vh > 0) vw.toFloat() / vh else null
        AndroidView(
            factory = { c ->
                SurfaceView(c).apply {
                    setSecure(true)
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) { surface = h.surface }
                        override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) { }
                        override fun surfaceDestroyed(h: SurfaceHolder) { surface = null }
                    })
                }
            },
            modifier = if (ratio != null) Modifier.fillMaxWidth().aspectRatio(ratio) else Modifier.fillMaxSize()
        )

        if (failed) {
            Text("This video can't be played.", color = NoxColors.Slate, fontSize = 14.sp)
        }

        if (showControls && !failed) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0x99000000))
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            val p = player
                            if (p != null && prepared) {
                                try {
                                    if (playing) {
                                        p.pause()
                                        playing = false
                                    } else {
                                        if (pos >= dur - 200) p.seekTo(0)
                                        p.start()
                                        playing = true
                                    }
                                } catch (_: Exception) { }
                            }
                        }
                    ) { Text(if (playing) "Pause" else "Play", color = Color.White, fontSize = 15.sp) }
                    Slider(
                        value = (drag ?: pos.toFloat()).coerceIn(0f, maxOf(dur, 1).toFloat()),
                        onValueChange = { drag = it },
                        onValueChangeFinished = {
                            drag?.let {
                                try { player?.seekTo(it.toInt()) } catch (_: Exception) { }
                                pos = it.toInt()
                            }
                            drag = null
                        },
                        valueRange = 0f..maxOf(dur, 1).toFloat(),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Text("${fmt(pos)} / ${fmt(dur)}", color = Color.White, fontSize = 12.sp, modifier = Modifier.width(84.dp))
                }
            }
        }
    }
}
