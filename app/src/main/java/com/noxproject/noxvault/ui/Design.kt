package com.noxproject.noxvault.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noxproject.noxvault.ui.theme.NoxColors

// ------------------------------------------------------------------------------------ backdrop

/** Pure black with a faint accent glow at the top. */
fun Modifier.noxBackdrop(accent: Color): Modifier = this.drawBehind {
    drawRect(Color.Black)
    drawRect(
        Brush.radialGradient(
            colors = listOf(accent.copy(alpha = 0.16f), Color.Transparent),
            center = Offset(size.width / 2f, 0f),
            radius = size.width * 0.95f
        )
    )
}

val CardBrush = Brush.verticalGradient(listOf(Color(0xFF131416), Color(0xFF0A0A0C)))

// ------------------------------------------------------------------------------------ emblems

private fun DrawScope.glowRing(accent: Color, rot: Float, pulse: Float) {
    val r = size.minDimension / 2f
    drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.30f), Color.Transparent), center, r), r)
    drawCircle(Color(0xFF0C0D0F), r * 0.80f * pulse)
    drawCircle(NoxColors.Line, r * 0.80f * pulse, style = Stroke(1.dp.toPx()))
    rotate(rot, center) {
        drawCircle(
            Brush.sweepGradient(listOf(Color.Transparent, accent, Color.Transparent), center),
            r * 0.86f * pulse,
            style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun emblemMotion(): Pair<Float, Float> {
    val t = rememberInfiniteTransition(label = "emblem")
    val rot by t.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "rot")
    val pulse by t.animateFloat(
        0.97f, 1.03f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse"
    )
    return rot to pulse
}

private fun DrawScope.padlock(color: Color, scale: Float, strokeW: Float) {
    val r = size.minDimension / 2f * scale
    val bodyW = r * 0.80f
    val bodyH = r * 0.62f
    val top = center.y - bodyH * 0.10f
    val left = center.x - bodyW / 2f
    drawArc(
        color, 180f, 180f, false,
        topLeft = Offset(center.x - bodyW * 0.30f, top - bodyH * 0.62f),
        size = Size(bodyW * 0.60f, bodyH * 0.90f),
        style = Stroke(strokeW, cap = StrokeCap.Round)
    )
    drawRoundRect(color, Offset(left, top), Size(bodyW, bodyH), CornerRadius(bodyW * 0.14f))
    drawCircle(Color(0xFF0C0D0F), bodyH * 0.11f, Offset(center.x, top + bodyH * 0.40f))
    drawRect(Color(0xFF0C0D0F), Offset(center.x - bodyH * 0.035f, top + bodyH * 0.42f), Size(bodyH * 0.07f, bodyH * 0.28f))
}

@Composable
fun LockEmblem(size: Dp = 190.dp, accent: Color = MaterialTheme.colorScheme.primary) {
    val (rot, pulse) = emblemMotion()
    Canvas(Modifier.size(size)) {
        glowRing(accent, rot, pulse)
        padlock(accent, 0.62f, 5.dp.toPx())
    }
}

@Composable
fun VaultEmblem(size: Dp = 190.dp, accent: Color = MaterialTheme.colorScheme.primary) {
    val (rot, pulse) = emblemMotion()
    Canvas(Modifier.size(size)) {
        glowRing(accent, rot, pulse)
        photoFrame(accent, 0.60f, 3.5.dp.toPx())
    }
}

@Composable
fun ShieldEmblem(size: Dp = 190.dp, accent: Color = MaterialTheme.colorScheme.primary) {
    val (rot, pulse) = emblemMotion()
    Canvas(Modifier.size(size)) {
        glowRing(accent, rot, pulse)
        val r = this.size.minDimension / 2f * 0.55f
        val p = Path().apply {
            moveTo(center.x, center.y - r)
            lineTo(center.x + r * 0.82f, center.y - r * 0.55f)
            lineTo(center.x + r * 0.82f, center.y + r * 0.10f)
            cubicTo(center.x + r * 0.82f, center.y + r * 0.62f, center.x + r * 0.35f, center.y + r * 0.92f, center.x, center.y + r)
            cubicTo(center.x - r * 0.35f, center.y + r * 0.92f, center.x - r * 0.82f, center.y + r * 0.62f, center.x - r * 0.82f, center.y + r * 0.10f)
            lineTo(center.x - r * 0.82f, center.y - r * 0.55f)
            close()
        }
        drawPath(p, accent.copy(alpha = 0.18f))
        drawPath(p, accent, style = Stroke(3.5.dp.toPx(), join = StrokeJoin.Round))
        val tick = Path().apply {
            moveTo(center.x - r * 0.32f, center.y + r * 0.02f)
            lineTo(center.x - r * 0.07f, center.y + r * 0.28f)
            lineTo(center.x + r * 0.38f, center.y - r * 0.24f)
        }
        drawPath(tick, accent, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun DrawScope.photoFrame(color: Color, scale: Float, strokeW: Float) {
    val r = size.minDimension / 2f * scale
    val w = r * 1.35f
    val h = r * 1.05f
    val tl = Offset(center.x - w / 2f, center.y - h / 2f)
    drawRoundRect(color, tl, Size(w, h), CornerRadius(w * 0.12f), style = Stroke(strokeW))
    drawCircle(color, h * 0.10f, Offset(tl.x + w * 0.70f, tl.y + h * 0.30f))
    val m = Path().apply {
        moveTo(tl.x + w * 0.10f, tl.y + h * 0.84f)
        lineTo(tl.x + w * 0.38f, tl.y + h * 0.46f)
        lineTo(tl.x + w * 0.56f, tl.y + h * 0.68f)
        lineTo(tl.x + w * 0.70f, tl.y + h * 0.55f)
        lineTo(tl.x + w * 0.90f, tl.y + h * 0.84f)
    }
    drawPath(m, color, style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Small tab icons. */
@Composable
fun LockGlyph(tint: Color, size: Dp = 24.dp) {
    Canvas(Modifier.size(size)) { padlock(tint, 0.95f, 2.2.dp.toPx()) }
}

@Composable
fun PhotoGlyph(tint: Color, size: Dp = 24.dp) {
    Canvas(Modifier.size(size)) { photoFrame(tint, 0.95f, 2.dp.toPx()) }
}

// ------------------------------------------------------------------------------------ bottom tabs

enum class Tab { LOCK, VAULT }

@Composable
fun NoxTabBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().background(Color(0xFF070708))) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(NoxColors.Line))
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            TabItem("App Lock", selected == Tab.LOCK, accent, { LockGlyph(it) }) { onSelect(Tab.LOCK) }
            TabItem("Vault", selected == Tab.VAULT, accent, { PhotoGlyph(it) }) { onSelect(Tab.VAULT) }
        }
    }
}

@Composable
private fun TabItem(label: String, active: Boolean, accent: Color, icon: @Composable (Color) -> Unit, onClick: () -> Unit) {
    val tint by animateColorAsState(if (active) accent else NoxColors.Slate, tween(220), label = "tint")
    val pill by animateColorAsState(if (active) accent.copy(alpha = 0.14f) else Color.Transparent, tween(220), label = "pill")
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(pill)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        icon(tint)
        Spacer(Modifier.height(3.dp))
        Text(label, color = tint, fontSize = 12.sp)
    }
}

// ------------------------------------------------------------------------------------ misc

@Composable
fun StepDots(count: Int, index: Int) {
    val accent = MaterialTheme.colorScheme.primary
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val w by androidx.compose.animation.core.animateDpAsState(if (i == index) 22.dp else 7.dp, tween(250), label = "dot")
            val c by animateColorAsState(if (i == index) accent else NoxColors.Line, tween(250), label = "dotc")
            Box(Modifier.height(7.dp).size(width = w, height = 7.dp).clip(RoundedCornerShape(4.dp)).background(c))
        }
    }
}

fun Modifier.glassBorder(accent: Color): Modifier =
    this.border(1.dp, Brush.verticalGradient(listOf(accent.copy(alpha = 0.35f), NoxColors.Line)), RoundedCornerShape(16.dp))
