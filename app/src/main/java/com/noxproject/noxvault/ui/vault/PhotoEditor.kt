package com.noxproject.noxvault.ui.vault

import android.graphics.Bitmap
import android.graphics.PointF
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noxproject.noxvault.data.vault.CropPreset
import com.noxproject.noxvault.data.vault.EditRegion
import com.noxproject.noxvault.data.vault.EditState
import com.noxproject.noxvault.data.vault.ObscureMode
import com.noxproject.noxvault.data.vault.EditStroke
import com.noxproject.noxvault.data.vault.PhotoEdit
import com.noxproject.noxvault.data.vault.PhotoFilter
import com.noxproject.noxvault.data.vault.VaultItem
import com.noxproject.noxvault.data.vault.VaultStore
import com.noxproject.noxvault.ui.theme.NoxColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Tool(val label: String) { CROP("Crop"), ROTATE("Rotate"), ADJUST("Adjust"), FILTERS("Filters"), DRAW("Draw"), HIDE("Hide") }

private val PenColors = listOf(Color.White, Color(0xFFE0605E), Color(0xFFB5946B), Color(0xFF6B8EAE), Color(0xFF7A9E7E), Color.Black)

/** Non-destructive photo editor. Works on a small preview; the full-size photo is processed only when saving. */
@Composable
fun PhotoEditor(vault: VaultStore, item: VaultItem, onClose: () -> Unit, onSaved: (replaced: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val preview by androidx.compose.runtime.produceState<Bitmap?>(null, item.id) {
        value = withContext(Dispatchers.IO) { try { vault.decodePhoto(item, 1280) } catch (e: Throwable) { null } }
    }

    var state by remember { mutableStateOf(EditState()) }
    var tool by remember { mutableStateOf(Tool.CROP) }
    var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var saving by remember { mutableStateOf(false) }
    var askSave by remember { mutableStateOf(false) }
    var askDiscard by remember { mutableStateOf(false) }

    var penColor by remember { mutableStateOf(PenColors[1]) }
    var penWidth by remember { mutableFloatStateOf(0.012f) }
    var current by remember { mutableStateOf<List<PointF>>(emptyList()) }
    var hideMode by remember { mutableStateOf(ObscureMode.PIXELATE) }
    var boxStart by remember { mutableStateOf<Offset?>(null) }
    var boxEnd by remember { mutableStateOf<Offset?>(null) }

    val changed = state != EditState()

    // Re-render the preview whenever geometry / colour changes (strokes are drawn as a live overlay).
    val renderKey = state.copy(strokes = emptyList())
    LaunchedEffect(preview, renderKey) {
        val src = preview ?: return@LaunchedEffect
        shown = withContext(Dispatchers.Default) { PhotoEdit.render(src, renderKey, false).asImageBitmap() }
    }

    fun tryClose() {
        if (changed && !saving) askDiscard = true else onClose()
    }
    BackHandler { tryClose() }

    fun geometry(newState: EditState) {
        // Pen strokes are positioned on the final image, so they are cleared when the framing changes.
        state = newState.copy(strokes = emptyList(), regions = emptyList())
    }

    fun save(replace: Boolean) {
        val src = state
        askSave = false
        saving = true
        vault.beginOp()
        scope.launch {
            val ok = withContext(Dispatchers.Default) {
                try {
                    val full = vault.decodePhoto(item, 4096) ?: error("decode")
                    val out = PhotoEdit.render(full, src, true)
                    vault.saveEdited(out, item, replace)
                    true
                } catch (e: Throwable) { false }
            }
            vault.endOp()
            saving = false
            if (ok) onSaved(replace) else Toast.makeText(ctx, "Could not save the edit.", Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { tryClose() }) { Icon(Icons.Filled.Close, "Close", tint = NoxColors.Text) }
            Text("Edit photo", color = NoxColors.Text, fontSize = 18.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { state = EditState(); current = emptyList() }, enabled = changed && !saving) { Text("Reset") }
            TextButton(onClick = { askSave = true }, enabled = changed && !saving) { Text("Save") }
        }
        if (saving) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary, trackColor = NoxColors.Line)

        // ---- canvas
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { box = it }
        ) {
            val img = shown
            if (img == null) {
                Text("Opening…", color = NoxColors.Slate, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
            } else {
                Image(bitmap = img, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())

                val bw = img.width.toFloat()
                val bh = img.height.toFloat()
                val sc = minOf(box.width / bw, box.height / bh)
                val fw = bw * sc
                val fh = bh * sc
                val left = (box.width - fw) / 2f
                val top = (box.height - fh) / 2f

                Canvas(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(tool, hideMode, fw, fh) {
                            if (tool == Tool.HIDE && fw > 0f) {
                                detectDragGestures(
                                    onDragStart = { o -> boxStart = o; boxEnd = o },
                                    onDrag = { change, _ -> boxEnd = change.position },
                                    onDragEnd = {
                                        val a = boxStart
                                        val b = boxEnd
                                        if (a != null && b != null) {
                                            val l = ((minOf(a.x, b.x) - left) / fw).coerceIn(0f, 1f)
                                            val r = ((maxOf(a.x, b.x) - left) / fw).coerceIn(0f, 1f)
                                            val t = ((minOf(a.y, b.y) - top) / fh).coerceIn(0f, 1f)
                                            val bt = ((maxOf(a.y, b.y) - top) / fh).coerceIn(0f, 1f)
                                            if (r - l > 0.015f && bt - t > 0.015f) {
                                                state = state.copy(regions = state.regions + EditRegion(l, t, r, bt, hideMode))
                                            }
                                        }
                                        boxStart = null
                                        boxEnd = null
                                    },
                                    onDragCancel = { boxStart = null; boxEnd = null }
                                )
                            }
                        }
                        .pointerInput(tool, penColor, penWidth, fw, fh) {
                            if (tool == Tool.DRAW && fw > 0f) {
                                detectDragGestures(
                                    onDragStart = { o ->
                                        current = listOf(PointF(((o.x - left) / fw).coerceIn(0f, 1f), ((o.y - top) / fh).coerceIn(0f, 1f)))
                                    },
                                    onDrag = { change, _ ->
                                        val o = change.position
                                        current = current + PointF(((o.x - left) / fw).coerceIn(0f, 1f), ((o.y - top) / fh).coerceIn(0f, 1f))
                                    },
                                    onDragEnd = {
                                        if (current.isNotEmpty()) {
                                            state = state.copy(strokes = state.strokes + EditStroke(penColor.toArgb(), penWidth, current))
                                        }
                                        current = emptyList()
                                    },
                                    onDragCancel = { current = emptyList() }
                                )
                            }
                        }
                ) {
                    fun draw(color: Color, width: Float, pts: List<PointF>) {
                        val w = width * minOf(fw, fh)
                        if (pts.size == 1) {
                            drawCircle(color, w / 2f, Offset(left + pts[0].x * fw, top + pts[0].y * fh))
                        } else if (pts.size > 1) {
                            val p = Path()
                            p.moveTo(left + pts[0].x * fw, top + pts[0].y * fh)
                            for (i in 1 until pts.size) p.lineTo(left + pts[i].x * fw, top + pts[i].y * fh)
                            drawPath(p, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                    state.strokes.forEach { draw(Color(it.color), it.width, it.points) }
                    if (current.isNotEmpty()) draw(penColor, penWidth, current)
                    val a = boxStart
                    val b = boxEnd
                    if (a != null && b != null) {
                        drawRect(
                            Color.White,
                            topLeft = Offset(minOf(a.x, b.x), minOf(a.y, b.y)),
                            size = androidx.compose.ui.geometry.Size(kotlin.math.abs(a.x - b.x), kotlin.math.abs(a.y - b.y)),
                            style = Stroke(2f)
                        )
                    }
                }
            }
        }

        // ---- tool options
        Column(
            Modifier.fillMaxWidth().background(Color(0xFF0A0A0C)).padding(horizontal = 12.dp, vertical = 10.dp).height(104.dp),
            verticalArrangement = Arrangement.Center
        ) {
            when (tool) {
                Tool.CROP -> Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CropPreset.values().forEach { c ->
                        Chip(c.label, state.crop == c) { geometry(state.copy(crop = c)) }
                    }
                }

                Tool.ROTATE -> Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { geometry(state.copy(rotation = (state.rotation + 270) % 360)) }) { Text("Rotate left") }
                    TextButton(onClick = { geometry(state.copy(rotation = (state.rotation + 90) % 360)) }) { Text("Rotate right") }
                    TextButton(onClick = { geometry(state.copy(flipH = !state.flipH)) }) { Text("Flip") }
                }

                Tool.ADJUST -> Column {
                    AdjustRow("Brightness", state.brightness) { state = state.copy(brightness = it) }
                    AdjustRow("Contrast", state.contrast) { state = state.copy(contrast = it) }
                    AdjustRow("Saturation", state.saturation) { state = state.copy(saturation = it) }
                }

                Tool.FILTERS -> Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PhotoFilter.values().forEach { f -> Chip(f.label, state.filter == f) { state = state.copy(filter = f) } }
                }

                Tool.HIDE -> Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ObscureMode.values().forEach { m -> Chip(m.label, hideMode == m) { hideMode = m } }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { if (state.regions.isNotEmpty()) state = state.copy(regions = state.regions.dropLast(1)) }) { Text("Undo") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Drag a box over what you want to hide.", color = NoxColors.Slate, fontSize = 12.sp)
                }

                Tool.DRAW -> Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PenColors.forEach { c ->
                            Box(
                                Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (c == penColor) 3.dp else 1.dp, if (c == penColor) MaterialTheme.colorScheme.primary else NoxColors.Line, CircleShape)
                                    .clickable { penColor = c }
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { if (state.strokes.isNotEmpty()) state = state.copy(strokes = state.strokes.dropLast(1)) }) { Text("Undo") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Size", color = NoxColors.Slate, fontSize = 12.sp, modifier = Modifier.width(60.dp))
                        Slider(value = penWidth, onValueChange = { penWidth = it }, valueRange = 0.004f..0.04f, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // ---- tool tabs
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF070708)).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Tool.values().forEach { t ->
                Text(
                    t.label,
                    color = if (tool == t) MaterialTheme.colorScheme.primary else NoxColors.Slate,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { tool = t }
                        .padding(horizontal = 7.dp, vertical = 10.dp)
                )
            }
        }
    }

    if (askSave) {
        VDialog(
            title = "Save edit",
            onDismiss = { askSave = false },
            confirmText = "Replace original",
            onConfirm = { save(true) },
            dismissText = "Cancel"
        ) {
            Body("Replace the original photo, or keep it and add the edited version as a new copy?")
            TextButton(onClick = { save(false) }) { Text("Save as a copy") }
        }
    }
    if (askDiscard) {
        VDialog(
            title = "Discard edits?",
            onDismiss = { askDiscard = false },
            confirmText = "Discard",
            onConfirm = { askDiscard = false; onClose() },
            dismissText = "Keep editing"
        ) { Body("Your changes have not been saved.") }
    }
}

@Composable
private fun AdjustRow(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = NoxColors.Slate, fontSize = 12.sp, modifier = Modifier.width(84.dp))
        Slider(value = value, onValueChange = onChange, valueRange = -1f..1f, modifier = Modifier.weight(1f))
    }
}
