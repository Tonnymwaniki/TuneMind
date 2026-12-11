package com.tunemind.app.domain.wrap

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Unified local-first Wrap image exporter.
 *
 * Renders high-resolution 1080x1920 (9:16), 1080x1080 (1:1), and 1080x1350 (4:5) PNG cards
 * using 100% original TuneMind generative mathematical artwork (zero third-party album art
 * licensing issues) and enforces user privacy redaction prior to rendering.
 */
object WrapShareExporter {

    fun renderCardBitmap(
        card: WrapCard,
        period: WrapPeriod,
        dna: MusicalDnaProfile?,
        config: WrapSharePrivacyConfig,
    ): Bitmap {
        val redacted = WrapPrivacyRedactor.redactCards(listOf(card), config).firstOrNull() ?: card
        val w = config.format.widthPx
        val h = config.format.heightPx
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgTop = parseColorSafe(config.theme.bgTopHex, Color.parseColor("#1A120A"))
        val bgBottom = parseColorSafe(config.theme.bgBottomHex, Color.parseColor("#090705"))
        val accent = parseColorSafe(redacted.accentHex, parseColorSafe(config.theme.accentHex, Color.parseColor("#F59E0B")))

        // 1. Deep layered studio gradient background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), bgTop, bgBottom, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // 2. Molten amber / accent ambient glows (safe radial depth)
        val glow1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.82f, h * 0.16f, w * 0.65f,
                Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent)),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(w * 0.82f, h * 0.16f, w * 0.65f, glow1)

        val glow2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.18f, h * 0.82f, w * 0.55f,
                Color.argb(55, Color.red(accent), Color.green(accent), Color.blue(accent)),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(w * 0.18f, h * 0.82f, w * 0.55f, glow2)

        // Subtle studio frame with social-media safe margins
        val marginX = w * 0.075f
        val safeTop = if (config.format == WrapShareFormat.STORY_9_16) h * 0.095f else h * 0.065f
        val safeBottom = if (config.format == WrapShareFormat.STORY_9_16) h * 0.095f else h * 0.065f
        val frameRect = RectF(marginX * 0.55f, safeTop * 0.65f, w - marginX * 0.55f, h - safeBottom * 0.65f)
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent))
        }
        canvas.drawRoundRect(frameRect, 48f, 48f, framePaint)

        // 3. Top header: Eyebrow + Period Date Range + optional user display name
        val contentWidth = (w - marginX * 2f).toInt()
        var cursorY = safeTop + 24f

        val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 28f
            letterSpacing = 0.14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 255, 255, 255)
            textSize = 24f
            textAlign = Paint.Align.RIGHT
        }
        val dateWidth = datePaint.measureText(period.dateRangeLabel)
        val maxEyebrowWidth = (contentWidth - dateWidth - 28f).coerceAtLeast(220f)
        val eyebrowFitted = ellipsizeSingleLine(redacted.eyebrow.uppercase(), eyebrowPaint, maxEyebrowWidth)
        canvas.drawText(eyebrowFitted, marginX, cursorY, eyebrowPaint)
        canvas.drawText(period.dateRangeLabel, w - marginX, cursorY, datePaint)
        cursorY += 46f

        if (config.showDisplayName && config.displayName.isNotBlank()) {
            val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(185, 255, 245, 230)
                textSize = 26f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
            }
            canvas.drawText("${config.displayName.trim()}'s ${period.label}", marginX, cursorY, namePaint)
            cursorY += 42f
        }

        // 4. Headline
        val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = if (config.format == WrapShareFormat.SQUARE_1_1) 54f else 66f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        cursorY = drawWrappedText(canvas, redacted.headline, headlinePaint, marginX, cursorY, contentWidth, maxLines = 2) + 28f

        // 5. Visual center section (DNA Radial / Bar Chart / Ranked List / Hero Stat)
        val footerReserve = safeBottom + 115f
        val availableCenterH = (h - footerReserve - cursorY).coerceAtLeast(240f)

        when {
            redacted.visualType == WrapVisualType.DNA_RADIAL && dna != null -> {
                val radius = min(contentWidth * 0.34f, availableCenterH * 0.34f)
                val cx = w / 2f
                val cy = cursorY + radius + 36f
                drawDnaFingerprint(canvas, cx, cy, radius, dna, accent)
                cursorY = cy + radius + 54f
            }
            redacted.visualType == WrapVisualType.BAR_CHART && redacted.items.isNotEmpty() -> {
                cursorY = drawHeroValueRow(canvas, redacted, marginX, cursorY, contentWidth.toFloat(), accent, compact = true) + 22f
                val chartH = min(availableCenterH - 170f, 360f).coerceAtLeast(160f)
                drawBarChart(canvas, redacted.items.take(12), marginX, cursorY, contentWidth.toFloat(), chartH, accent)
                cursorY += chartH + 40f
            }
            redacted.items.isNotEmpty() && redacted.visualType in setOf(
                WrapVisualType.RANKED_LIST,
                WrapVisualType.SOUNDTRACK_FIVE,
                WrapVisualType.SPLIT_COMPARISON,
                WrapVisualType.PLATFORM_RINGS,
                WrapVisualType.VAULT_RECOVERY,
                WrapVisualType.SUMMARY_POSTER,
            ) -> {
                cursorY = drawHeroValueRow(canvas, redacted, marginX, cursorY, contentWidth.toFloat(), accent, compact = true) + 22f
                cursorY = drawItemsList(canvas, redacted.items.take(5), marginX, cursorY, contentWidth.toFloat(), accent)
            }
            else -> {
                // Expressive Hero Stat with geometric rings
                val ringCy = cursorY + availableCenterH * 0.36f
                drawDecorativeStudioRings(canvas, w / 2f, ringCy, min(contentWidth * 0.36f, availableCenterH * 0.34f), accent)
                cursorY = drawHeroValueRow(canvas, redacted, marginX, ringCy - 64f, contentWidth.toFloat(), accent, compact = false) + 24f
            }
        }

        // 6. Narrative copy
        val narrativePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 245, 240, 232)
            textSize = if (config.format == WrapShareFormat.SQUARE_1_1) 30f else 36f
        }
        val narrativeY = min(cursorY + 12f, h - footerReserve - 110f)
        drawWrappedText(canvas, redacted.narrative, narrativePaint, marginX, narrativeY, contentWidth, maxLines = 4)

        // 7. Footer branding bar (consistent TuneMind identity)
        val footerY = h - safeBottom - 36f
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(50, 255, 255, 255)
            strokeWidth = 2f
        }
        canvas.drawLine(marginX, footerY - 46f, w - marginX, footerY - 46f, dividerPaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText("TUNEMIND", marginX, footerY, brandPaint)

        val taglinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 255, 255, 255)
            textSize = 23f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(config.brandPhrase, w - marginX, footerY, taglinePaint)

        return bmp
    }

    private fun ellipsizeSingleLine(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end.coerceAtLeast(1)).trimEnd() + "…"
    }

    private fun drawHeroValueRow(
        canvas: Canvas,
        card: WrapCard,
        x: Float,
        y: Float,
        maxWidth: Float,
        accent: Int,
        compact: Boolean,
    ): Float {
        val rawVal = card.heroValue.trim()
        val isCover = card.visualType == WrapVisualType.STORY_COVER || rawVal.length >= 14
        val startSize = when {
            isCover -> if (compact) 54f else 76f
            compact -> 80f
            else -> 132f
        }
        val valPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = startSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        // Auto-fit single-line short values, or cleanly wrap long values without overflowing canvas width
        if (valPaint.measureText(rawVal) > maxWidth) {
            var fitted = startSize
            while (fitted > 44f && valPaint.measureText(rawVal) > maxWidth) {
                fitted -= 4f
                valPaint.textSize = fitted
            }
        }
        var nextY = drawWrappedText(canvas, rawVal, valPaint, x, y, maxWidth.toInt(), maxLines = 2)
        if (card.heroUnit.isNotBlank()) {
            val unitPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(195, 255, 255, 255)
                textSize = if (compact) 30f else 36f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            nextY = drawWrappedText(canvas, card.heroUnit, unitPaint, x, nextY + 12f, maxWidth.toInt(), maxLines = 2)
        }
        return nextY
    }

    private fun drawDecorativeStudioRings(canvas: Canvas, cx: Float, cy: Float, radius: Float, accent: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        for (i in 1..4) {
            p.color = Color.argb(18 + i * 10, Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawCircle(cx, cy, radius * (0.45f + i * 0.22f), p)
        }
    }

    private fun drawDnaFingerprint(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        dna: MusicalDnaProfile,
        accent: Int,
    ) {
        val dims = dna.dimensionList()
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(45, 255, 255, 255)
        }
        for (r in listOf(0.33f, 0.66f, 1.0f)) {
            canvas.drawCircle(cx, cy, radius * r, ringPaint)
        }

        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(55, 255, 255, 255)
            strokeWidth = 2f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 255, 255, 255)
            textSize = 24f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val polyPath = Path()
        dims.forEachIndexed { idx, (name, score) ->
            val angle = -PI / 2.0 + (2.0 * PI * idx / dims.size)
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            canvas.drawLine(cx, cy, cx + radius * cosA, cy + radius * sinA, axisPaint)

            val norm = (score.coerceIn(12, 100) / 100f)
            val px = cx + radius * norm * cosA
            val py = cy + radius * norm * sinA
            if (idx == 0) polyPath.moveTo(px, py) else polyPath.lineTo(px, py)

            val lx = cx + (radius + 36f) * cosA
            val ly = cy + (radius + 36f) * sinA + 8f
            canvas.drawText("$name $score", lx, ly, labelPaint)
        }
        polyPath.close()

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(90, Color.red(accent), Color.green(accent), Color.blue(accent))
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
            color = accent
        }
        canvas.drawPath(polyPath, fillPaint)
        canvas.drawPath(polyPath, strokePaint)
    }

    private fun drawBarChart(
        canvas: Canvas,
        items: List<WrapCardItem>,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        accent: Int,
    ) {
        val maxVal = items.maxOfOrNull { it.numericValue }?.coerceAtLeast(1.0) ?: 1.0
        val count = items.size.coerceAtLeast(1)
        val gap = 14f
        val barW = ((width - gap * (count - 1)) / count).coerceAtLeast(14f)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 255, 255, 255)
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }
        items.forEachIndexed { idx, item ->
            val ratio = (item.numericValue / maxVal).toFloat().coerceIn(0.06f, 1f)
            val barH = (height - 40f) * ratio
            val left = x + idx * (barW + gap)
            val top = y + (height - 40f) - barH
            canvas.drawRoundRect(RectF(left, top, left + barW, y + height - 40f), 10f, 10f, barPaint)
            canvas.drawText(item.label.take(6), left + barW / 2f, y + height - 8f, lblPaint)
        }
    }

    private fun drawItemsList(
        canvas: Canvas,
        items: List<WrapCardItem>,
        x: Float,
        startY: Float,
        width: Float,
        accent: Int,
    ): Float {
        var y = startY
        val cardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(34, 255, 255, 255)
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 255, 255, 255)
            textSize = 23f
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 28f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        for (item in items) {
            val rowH = if (item.sublabel.isNotBlank()) 92f else 72f
            canvas.drawRoundRect(RectF(x, y, x + width, y + rowH), 22f, 22f, cardBg)
            canvas.drawText(item.label.take(34), x + 26f, y + 40f, titlePaint)
            if (item.sublabel.isNotBlank()) {
                canvas.drawText(item.sublabel.take(40), x + 26f, y + 72f, subPaint)
            }
            if (item.value.isNotBlank()) {
                canvas.drawText(item.value.take(20), x + width - 26f, y + (rowH / 2f) + 10f, valPaint)
            }
            y += rowH + 14f
        }
        return y
    }

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        x: Float,
        y: Float,
        width: Int,
        maxLines: Int,
    ): Float {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(100))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setLineSpacing(6f, 1.0f)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
        return y + layout.height
    }

    private fun parseColorSafe(hex: String, fallback: Int): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(fallback)

    suspend fun exportCardToCacheUri(
        context: Context,
        card: WrapCard,
        period: WrapPeriod,
        dna: MusicalDnaProfile?,
        config: WrapSharePrivacyConfig,
    ): Uri? = withContext(Dispatchers.IO) {
        val bitmap = renderCardBitmap(card, period, dna, config)
        try {
            val dir = File(context.cacheDir, "share_cards").apply { mkdirs() }
            // Prune temporary share images older than 15 minutes
            val cutoff = System.currentTimeMillis() - 15 * 60_000L
            dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { runCatching { it.delete() } }

            val file = File(dir, "tunemind_wrap_${card.templateId}_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun saveCardToGallery(
        context: Context,
        card: WrapCard,
        period: WrapPeriod,
        dna: MusicalDnaProfile?,
        config: WrapSharePrivacyConfig,
    ): Boolean = withContext(Dispatchers.IO) {
        val bitmap = renderCardBitmap(card, period, dna, config)
        try {
            val fileName = "TuneMind_Wrap_${period.periodKey.replace(':', '_')}_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/TuneMind")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext false
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 98, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                true
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "TuneMind").apply { mkdirs() }
                FileOutputStream(File(dir, fileName)).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 98, out)
                }
                true
            }
        } catch (_: Throwable) {
            false
        } finally {
            bitmap.recycle()
        }
    }

    fun shareToWhatsApp(context: Context, imageUri: Uri, caption: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setPackage("com.whatsapp")
        }
        val pm = context.packageManager
        if (intent.resolveActivity(pm) != null) {
            context.startActivity(intent)
        } else {
            shareViaSystemSheet(context, imageUri, caption)
        }
    }

    fun shareVideoToWhatsApp(context: Context, videoUri: Uri, caption: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, videoUri)
            putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setPackage("com.whatsapp")
        }
        val pm = context.packageManager
        if (intent.resolveActivity(pm) != null) {
            context.startActivity(intent)
        } else {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, videoUri)
                putExtra(Intent.EXTRA_TEXT, caption)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(fallback, "Share Wrap Video Status"))
        }
    }

    fun shareToInstagramStory(context: Context, imageUri: Uri, caption: String) {
        val storyIntent = Intent("com.instagram.share.ADD_TO_STORY").apply {
            setDataAndType(imageUri, "image/png")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra("source_application", context.packageName)
            putExtra("top_background_color", "#1A120A")
            putExtra("bottom_background_color", "#090705")
        }
        if (storyIntent.resolveActivity(context.packageManager) != null) {
            context.grantUriPermission("com.instagram.android", imageUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(storyIntent)
        } else {
            shareViaSystemSheet(context, imageUri, caption)
        }
    }

    fun shareViaSystemSheet(context: Context, imageUri: Uri, caption: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share your TuneMind Wrap"))
    }
}
