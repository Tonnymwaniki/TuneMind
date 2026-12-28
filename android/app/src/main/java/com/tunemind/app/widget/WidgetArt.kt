package com.tunemind.app.widget

import android.content.Context
import android.graphics.*
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest

internal suspend fun loadWidgetArtwork(context: Context, url: String?): Bitmap? {
    if (url.isNullOrBlank()) return null
    return runCatching {
        val request = ImageRequest.Builder(context).data(url).size(180).allowHardware(false)
            .networkCachePolicy(CachePolicy.DISABLED).build()
        context.imageLoader.execute(request).drawable?.toBitmap(180, 180)
    }.getOrNull()
}

internal data class WidgetColors(val surface: Int, val accent: Int) {
    val ink = if (ColorUtils.calculateLuminance(surface) > 0.35) Color.BLACK else Color.WHITE
    val muted = ColorUtils.blendARGB(ink, surface, 0.23f)

    fun withArt(art: Bitmap?): WidgetColors {
        if (art == null) return this
        val tone = Bitmap.createScaledBitmap(art, 1, 1, true).getPixel(0, 0)
        return copy(accent = ColorUtils.blendARGB(accent, tone, .42f))
    }

    fun background(): Bitmap {
        val image = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(345f, 48f, 345f, ColorUtils.blendARGB(surface, accent, .34f), surface, Shader.TileMode.CLAMP)
        Canvas(image).drawRoundRect(0f, 0f, 400f, 200f, 32f, 32f, paint)
        return image
    }

    fun graphic(data: WidgetContent, art: Bitmap?): Bitmap {
        val result = Bitmap.createBitmap(180, 180, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.blendARGB(accent, ink, .20f)
            strokeCap = Paint.Cap.ROUND
        }
        when {
            art != null -> {
                paint.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                canvas.drawRoundRect(0f, 0f, 180f, 180f, 32f, 32f, paint)
            }
            data.fraction != null -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 14f
                paint.alpha = 60
                canvas.drawCircle(90f, 90f, 76f, paint)
                paint.alpha = 255
                canvas.drawArc(14f, 14f, 166f, 166f, -90f, 360f * data.fraction, false, paint)
                paint.style = Paint.Style.FILL
                paint.textSize = 36f
                paint.textAlign = Paint.Align.CENTER
                paint.typeface = Typeface.DEFAULT_BOLD
                canvas.drawText("${(data.fraction * 100).toInt()}%", 90f, 102f, paint)
            }
            data.bars.isNotEmpty() -> {
                val max = data.bars.maxOrNull()?.coerceAtLeast(1) ?: 1
                val step = 180f / data.bars.size
                paint.strokeWidth = step * .62f
                data.bars.forEachIndexed { i, value ->
                    val x = step * (i + .5f)
                    paint.alpha = if (value == 0) 60 else 125 + 130 * value / max
                    canvas.drawLine(x, 157f, x, 157f - 132f * value / max, paint)
                }
            }
            else -> {
                paint.style = Paint.Style.STROKE
                for (i in 1..7) {
                    paint.strokeWidth = if (i == 2) 15f else 3f
                    canvas.drawCircle(90f, 90f, i * 12f, paint)
                }
            }
        }
        return result
    }
}
