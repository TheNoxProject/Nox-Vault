package com.noxproject.noxvault.data.vault

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF

enum class CropPreset(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    SQUARE("1:1", 1f),
    R43("4:3", 4f / 3f),
    R34("3:4", 3f / 4f),
    R169("16:9", 16f / 9f),
    R916("9:16", 9f / 16f)
}

enum class PhotoFilter(val label: String) {
    NONE("None"), MONO("Mono"), SEPIA("Sepia"), WARM("Warm"), COOL("Cool"), VIVID("Vivid"), FADE("Fade")
}

/** A pen stroke in coordinates normalised to the final image (0..1). [width] is a fraction of the shorter side. */
class EditStroke(val color: Int, val width: Float, val points: List<PointF>)

enum class ObscureMode(val label: String) { PIXELATE("Pixelate"), BLUR("Blur"), BLACK("Black out") }

/** A rectangle (0..1 of the final image) to hide. */
data class EditRegion(val l: Float, val t: Float, val r: Float, val b: Float, val mode: ObscureMode)

data class EditState(
    val rotation: Int = 0,
    val flipH: Boolean = false,
    val crop: CropPreset = CropPreset.ORIGINAL,
    val filter: PhotoFilter = PhotoFilter.NONE,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val regions: List<EditRegion> = emptyList(),
    val strokes: List<EditStroke> = emptyList()
)

object PhotoEdit {

    private fun filterMatrix(f: PhotoFilter): ColorMatrix = when (f) {
        PhotoFilter.NONE -> ColorMatrix()
        PhotoFilter.MONO -> ColorMatrix().apply { setSaturation(0f) }
        PhotoFilter.SEPIA -> ColorMatrix(
            floatArrayOf(
                0.393f, 0.769f, 0.189f, 0f, 0f,
                0.349f, 0.686f, 0.168f, 0f, 0f,
                0.272f, 0.534f, 0.131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        PhotoFilter.WARM -> ColorMatrix(
            floatArrayOf(
                1.10f, 0f, 0f, 0f, 6f,
                0f, 1.0f, 0f, 0f, 0f,
                0f, 0f, 0.88f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        PhotoFilter.COOL -> ColorMatrix(
            floatArrayOf(
                0.90f, 0f, 0f, 0f, 0f,
                0f, 1.0f, 0f, 0f, 0f,
                0f, 0f, 1.12f, 0f, 6f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        PhotoFilter.VIVID -> ColorMatrix().apply {
            setSaturation(1.45f)
            postConcat(contrastMatrix(0.12f))
        }
        PhotoFilter.FADE -> ColorMatrix().apply {
            postConcat(contrastMatrix(-0.18f))
            postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, 22f, 0f, 1f, 0f, 0f, 22f, 0f, 0f, 1f, 0f, 22f, 0f, 0f, 0f, 1f, 0f)))
        }
    }

    private fun contrastMatrix(c: Float): ColorMatrix {
        val s = 1f + c
        val t = 128f * (1f - s)
        return ColorMatrix(floatArrayOf(s, 0f, 0f, 0f, t, 0f, s, 0f, 0f, t, 0f, 0f, s, 0f, t, 0f, 0f, 0f, 1f, 0f))
    }

    private fun brightnessMatrix(b: Float): ColorMatrix {
        val o = b * 110f
        return ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, o, 0f, 1f, 0f, 0f, o, 0f, 0f, 1f, 0f, o, 0f, 0f, 0f, 1f, 0f))
    }

    private fun needsColor(s: EditState) =
        s.filter != PhotoFilter.NONE || s.brightness != 0f || s.contrast != 0f || s.saturation != 0f

    /** Applies rotate/flip, crop, colour and (optionally) the pen strokes. Always returns a new, mutable bitmap. */
    fun render(src: Bitmap, s: EditState, withStrokes: Boolean): Bitmap {
        var b = src
        if (s.rotation != 0 || s.flipH) {
            val m = Matrix()
            if (s.flipH) m.postScale(-1f, 1f)
            m.postRotate(s.rotation.toFloat())
            b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        }
        s.crop.ratio?.let { r ->
            val w = b.width
            val h = b.height
            val cw: Int
            val ch: Int
            if (w.toFloat() / h > r) {
                ch = h
                cw = (h * r).toInt().coerceIn(1, w)
            } else {
                cw = w
                ch = (w / r).toInt().coerceIn(1, h)
            }
            b = Bitmap.createBitmap(b, (w - cw) / 2, (h - ch) / 2, cw, ch)
        }
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        if (needsColor(s)) {
            val cm = ColorMatrix(filterMatrix(s.filter))
            if (s.saturation != 0f) cm.postConcat(ColorMatrix().apply { setSaturation((1f + s.saturation).coerceAtLeast(0f)) })
            if (s.contrast != 0f) cm.postConcat(contrastMatrix(s.contrast))
            if (s.brightness != 0f) cm.postConcat(brightnessMatrix(s.brightness))
            paint.colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(b, 0f, 0f, paint)

        for (reg in s.regions) {
            val w = out.width
            val h = out.height
            val l = (minOf(reg.l, reg.r) * w).toInt().coerceIn(0, w - 1)
            val t = (minOf(reg.t, reg.b) * h).toInt().coerceIn(0, h - 1)
            val rw = ((maxOf(reg.l, reg.r) * w).toInt() - l).coerceIn(1, w - l)
            val rh = ((maxOf(reg.t, reg.b) * h).toInt() - t).coerceIn(1, h - t)
            when (reg.mode) {
                ObscureMode.BLACK -> canvas.drawRect(
                    l.toFloat(), t.toFloat(), (l + rw).toFloat(), (t + rh).toFloat(),
                    Paint().apply { color = android.graphics.Color.BLACK }
                )
                else -> {
                    val sub = Bitmap.createBitmap(out, l, t, rw, rh)
                    val side = minOf(w, h)
                    val blur = reg.mode == ObscureMode.BLUR
                    val step = if (blur) maxOf(12f, side * 0.04f) else maxOf(8f, side * 0.035f)
                    val sw = maxOf(1, (rw / step).toInt())
                    val sh = maxOf(1, (rh / step).toInt())
                    val small = Bitmap.createScaledBitmap(sub, sw, sh, blur)
                    val big = Bitmap.createScaledBitmap(small, rw, rh, blur)
                    canvas.drawBitmap(big, l.toFloat(), t.toFloat(), null)
                }
            }
        }

        if (withStrokes && s.strokes.isNotEmpty()) {
            val w = out.width.toFloat()
            val h = out.height.toFloat()
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            for (st in s.strokes) {
                val sw = st.width * minOf(w, h)
                if (st.points.size == 1) {
                    dot.color = st.color
                    canvas.drawCircle(st.points[0].x * w, st.points[0].y * h, sw / 2f, dot)
                } else if (st.points.size > 1) {
                    pen.color = st.color
                    pen.strokeWidth = sw
                    val p = Path()
                    p.moveTo(st.points[0].x * w, st.points[0].y * h)
                    for (i in 1 until st.points.size) p.lineTo(st.points[i].x * w, st.points[i].y * h)
                    canvas.drawPath(p, pen)
                }
            }
        }
        return out
    }
}
