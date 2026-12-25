package com.wisdito.gboardglass.hook

import android.animation.TimeInterpolator
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import com.wisdito.gboardglass.config.withPercent
import kotlin.math.cos
import kotlin.math.exp
import kotlin.random.Random

/** Damped spring: overshoots once and settles at 1. */
class SpringInterpolator(private val damping: Float = 6f, private val frequency: Float = 11f) : TimeInterpolator {
    override fun getInterpolation(input: Float): Float =
        if (input >= 1f) 1f else 1f - exp(-damping * input) * cos(frequency * input)
}

abstract class SimpleDrawable : Drawable() {
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Tint, specular gradient, grain and top light drawn over the system blur. */
class GlassDrawable(
    private val tint: Int,
    private val radius: Float,
    private val density: Float,
    private val topHighlight: Boolean,
    private val specularPercent: Int,
    private val specularColor: Int,
    private val grain: Boolean,
) : SimpleDrawable() {
    private var shiftX = 0f
    private var shiftY = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val grainPaint by lazy {
        val size = 96
        val random = Random(7)
        val pixels = IntArray(size * size) {
            val v = random.nextInt(256)
            Color.argb(14, v, v, v)
        }
        val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        Paint().apply { shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    }

    fun setShift(x: Float, y: Float) {
        shiftX = x
        shiftY = y
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return
        path.reset()
        path.addRoundRect(
            0f, 0f, w, h,
            floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f), Path.Direction.CW,
        )
        canvas.save()
        canvas.clipPath(path)
        canvas.drawColor(tint)
        if (specularPercent > 0) {
            val strong = specularColor.withPercent(specularPercent)
            paint.shader = LinearGradient(
                w * shiftX * 0.4f, h * shiftY * 0.4f, w * (1f + shiftX * 0.4f), h * (1f + shiftY * 0.4f),
                intArrayOf(strong, Color.TRANSPARENT, specularColor.withPercent(specularPercent / 3), Color.TRANSPARENT),
                floatArrayOf(0f, 0.42f, 0.68f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
        }
        if (grain) canvas.drawRect(0f, 0f, w, h, grainPaint)
        canvas.restore()
        if (topHighlight) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density
            paint.shader = LinearGradient(
                0f, 0f, w, 0f,
                intArrayOf(0x22FFFFFF, 0x99FFFFFF.toInt(), 0x22FFFFFF), null, Shader.TileMode.CLAMP,
            )
            val half = density / 2f
            val top = Path().apply {
                moveTo(half, radius)
                quadTo(half, half, radius, half)
                lineTo(w - radius, half)
                quadTo(w - half, half, w - half, radius)
            }
            canvas.drawPath(top, paint)
            paint.shader = null
            paint.style = Paint.Style.FILL
        }
    }
}

/** Small digit in the top-right corner of a key. */
class HintDrawable(
    private val text: String, color: Int, private val density: Float,
    private val insetX: Int, private val insetY: Int,
) : SimpleDrawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = 10f * density
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.DEFAULT_BOLD
    }

    override fun draw(canvas: Canvas) {
        canvas.drawText(
            text,
            bounds.right - insetX - 4f * density,
            bounds.top + insetY + 12f * density,
            paint,
        )
    }
}

/** Centred heart or custom text on the space bar. A null text draws the heart. */
class SpaceDrawable(private val text: String?, color: Int, private val density: Float) : SimpleDrawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = 15f * density
        textAlign = Paint.Align.CENTER
    }

    override fun draw(canvas: Canvas) {
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        if (text != null) {
            canvas.drawText(text, x, y - (paint.ascent() + paint.descent()) / 2f, paint)
            return
        }
        val s = 9f * density
        val heart = Path().apply {
            moveTo(x, y + s * 0.85f)
            cubicTo(x - s * 1.5f, y - s * 0.1f, x - s * 0.8f, y - s * 1.2f, x, y - s * 0.4f)
            cubicTo(x + s * 0.8f, y - s * 1.2f, x + s * 1.5f, y - s * 0.1f, x, y + s * 0.85f)
            close()
        }
        canvas.drawPath(heart, paint)
    }
}
