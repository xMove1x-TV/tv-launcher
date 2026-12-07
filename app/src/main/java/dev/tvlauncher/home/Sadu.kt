package dev.tvlauncher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * A Sadu weave (the Bedouin wool weaving), drawn in code: bands of stripes, "teeth" triangles, a chain
 * of diamonds and a zigzag, in red, black, cream and ochre wool. Used for the wall art, its small
 * picture on the home screen, and (blurred and darkened) for the home screen's background.
 */
object Sadu {
    private const val RED = 0xFF9E1E1E.toInt()
    private const val DEEP_RED = 0xFF661212.toInt()
    private const val DARK = 0xFF1A1313.toInt()
    private const val CREAM = 0xFFEDE2CB.toInt()
    private const val OCHRE = 0xFFC48A3C.toInt()

    /** One repeat of the pattern, in weaving steps. */
    const val REPEAT_UNITS = 15f

    /** Fills [w] x [h] with the weave; [unit] is the size of one weaving step. */
    fun draw(canvas: Canvas, w: Float, h: Float, unit: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // The diamonds sit in the middle of the width.
        val offset = (w / 2f) % (6f * unit) - 3f * unit
        var y = 0f
        var band = 0
        while (y < h) {
            when (band % 6) {
                0, 4 -> {
                    stripes(canvas, paint, w, y, unit)
                    y += unit
                }
                1 -> {
                    teeth(canvas, paint, w, y, unit, up = true)
                    y += 2f * unit
                }
                2 -> {
                    diamonds(canvas, paint, w, y, unit, offset)
                    y += 6f * unit
                }
                3 -> {
                    teeth(canvas, paint, w, y, unit, up = false)
                    y += 2f * unit
                }
                else -> {
                    zigzag(canvas, paint, w, y, unit)
                    y += 3f * unit
                }
            }
            band++
        }
    }

    /** A small checker of cream and black. */
    private fun stripes(canvas: Canvas, paint: Paint, w: Float, y: Float, unit: Float) {
        var x = 0f
        var i = 0
        while (x < w) {
            paint.color = if (i % 2 == 0) CREAM else DARK
            canvas.drawRect(x, y, x + unit, y + unit, paint)
            x += unit
            i++
        }
    }

    /** A red band with a row of cream triangles. */
    private fun teeth(canvas: Canvas, paint: Paint, w: Float, y: Float, unit: Float, up: Boolean) {
        paint.color = RED
        canvas.drawRect(0f, y, w, y + 2f * unit, paint)
        paint.color = CREAM
        val path = Path()
        var x = 0f
        while (x < w) {
            path.reset()
            if (up) {
                path.moveTo(x, y + 2f * unit)
                path.lineTo(x + unit, y + 0.6f * unit)
                path.lineTo(x + 2f * unit, y + 2f * unit)
            } else {
                path.moveTo(x, y)
                path.lineTo(x + unit, y + 1.4f * unit)
                path.lineTo(x + 2f * unit, y)
            }
            path.close()
            canvas.drawPath(path, paint)
            x += 2f * unit
        }
    }

    /** A black band with a chain of red diamonds, each holding a cream one with a black eye. */
    private fun diamonds(canvas: Canvas, paint: Paint, w: Float, y: Float, unit: Float, offset: Float) {
        paint.color = DARK
        canvas.drawRect(0f, y, w, y + 6f * unit, paint)
        val cy = y + 3f * unit
        var cx = offset - 6f * unit
        while (cx < w + 6f * unit) {
            diamond(canvas, paint, cx, cy, 3f * unit, 3f * unit, RED)
            diamond(canvas, paint, cx, cy, 2f * unit, 2f * unit, DEEP_RED)
            diamond(canvas, paint, cx, cy, 1.5f * unit, 1.5f * unit, CREAM)
            diamond(canvas, paint, cx, cy, 0.6f * unit, 0.6f * unit, DARK)
            // Small ochre diamonds where two big ones meet.
            val between = cx + 3f * unit
            diamond(canvas, paint, between, y + 0.9f * unit, 0.7f * unit, 0.7f * unit, OCHRE)
            diamond(canvas, paint, between, y + 5.1f * unit, 0.7f * unit, 0.7f * unit, OCHRE)
            cx += 6f * unit
        }
    }

    /** An ochre band with a black zigzag. */
    private fun zigzag(canvas: Canvas, paint: Paint, w: Float, y: Float, unit: Float) {
        paint.color = OCHRE
        canvas.drawRect(0f, y, w, y + 3f * unit, paint)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = DARK
            style = Paint.Style.STROKE
            strokeWidth = 0.7f * unit
            strokeJoin = Paint.Join.MITER
        }
        val path = Path()
        var x = 0f
        var i = 0
        path.moveTo(0f, y + 0.6f * unit)
        while (x <= w + 2f * unit) {
            x += 2f * unit
            i++
            path.lineTo(x, if (i % 2 == 0) y + 0.6f * unit else y + 2.4f * unit)
        }
        canvas.drawPath(path, line)
    }

    private fun diamond(canvas: Canvas, paint: Paint, cx: Float, cy: Float, rx: Float, ry: Float, color: Int) {
        paint.color = color
        val path = Path()
        path.moveTo(cx, cy - ry)
        path.lineTo(cx + rx, cy)
        path.lineTo(cx, cy + ry)
        path.lineTo(cx - rx, cy)
        path.close()
        canvas.drawPath(path, paint)
    }

    /**
     * The home screen's background: the weave seen up close, strongly blurred and darkened (more at the
     * bottom), so the cards and text on top stay easy to read. A small picture that the screen stretches.
     */
    fun background(width: Int, height: Int): ImageBitmap {
        val w = 160
        val h = 90
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // Starts at the diamonds, the reddest band, as in the design.
        val unit = h / 8f
        val canvas = Canvas(bitmap)
        canvas.translate(0f, -3f * unit)
        draw(canvas, w.toFloat(), h + 3f * unit, unit)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        repeat(3) { Backgrounds.boxBlur(pixels, w, h, 4) }
        for (row in 0 until h) {
            val factor = 0.52f - 0.36f * row / (h - 1)
            for (col in 0 until w) {
                val i = row * w + col
                pixels[i] = Backgrounds.darken(pixels[i], factor)
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        // The size asked for only matters for the picker's preview, which shows the same picture.
        if (width < w) return Bitmap.createScaledBitmap(bitmap, width, height, true).asImageBitmap()
        return bitmap.asImageBitmap()
    }
}
