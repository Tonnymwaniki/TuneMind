package com.tunemind.app.ui.theme

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import androidx.palette.graphics.Palette
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Extracts a vivid dark-UI-readable accent hex (#RRGGBB) directly from album cover artwork
 * using Coil + AndroidX Palette. Runs 100% on-device with zero AI token cost.
 */
object AlbumArtPaletteExtractor {
    private val hexCache = ConcurrentHashMap<String, String>()

    suspend fun extractDominantAccentHex(
        context: Context,
        imageUrl: String?
    ): String? {
        val cleanUrl = imageUrl?.trim()?.takeIf { it.startsWith("http") } ?: return null
        hexCache[cleanUrl]?.let { return it }

        return withContext(Dispatchers.IO) {
            try {
                val loader = ImageLoader(context.applicationContext)
                val request = ImageRequest.Builder(context.applicationContext)
                    .data(cleanUrl)
                    .allowHardware(false)
                    .size(128)
                    .build()

                val result = loader.execute(request) as? SuccessResult ?: return@withContext null
                val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@withContext null
                val palette = Palette.from(bitmap).maximumColorCount(12).generate()

                val rawRgb = palette.mutedSwatch?.rgb
                    ?: palette.vibrantSwatch?.rgb
                    ?: palette.lightMutedSwatch?.rgb
                    ?: palette.dominantSwatch?.rgb
                    ?: palette.lightVibrantSwatch?.rgb
                    ?: return@withContext null

                val tunedRgb = ensureSereneDarkUiAccent(rawRgb)
                val hex = String.format("#%06X", 0xFFFFFF and tunedRgb)
                hexCache[cleanUrl] = hex
                hex
            } catch (_: Throwable) {
                null
            }
        }
    }

    /**
     * Serenity Clamp: preserves the album cover's authentic hue while stripping harsh
     * neon saturation so the whole TuneMind studio feels calm, refined, and atmospheric.
     */
    private fun ensureSereneDarkUiAccent(rgb: Int): Int {
        val hsv = FloatArray(3)
        AndroidColor.RGBToHSV(
            AndroidColor.red(rgb),
            AndroidColor.green(rgb),
            AndroidColor.blue(rgb),
            hsv
        )
        // If artwork is nearly monochrome, preserve a quiet silver-slate mineral tint
        hsv[1] = if (hsv[1] < 0.08f) {
            0.14f
        } else {
            hsv[1].coerceIn(0.28f, 0.48f)
        }
        hsv[2] = hsv[2].coerceIn(0.70f, 0.84f)
        return AndroidColor.HSVToColor(hsv)
    }
}
