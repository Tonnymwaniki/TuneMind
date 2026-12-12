package com.tunemind.app.ui.screens

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.tunemind.app.data.local.CrossAppPlayLogEntity
import com.tunemind.app.data.local.ListeningCorrection
import com.tunemind.app.data.local.ListeningFileFormat
import com.tunemind.app.data.local.ListeningImportBatch
import com.tunemind.app.domain.memory.ListeningBucket
import com.tunemind.app.domain.memory.ListeningReview
import com.tunemind.app.domain.memory.TasteCard
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun studioDuration(ms: Long): String {
    if (ms <= 0) return "—"
    val seconds = ms / 1000
    val parts = listOf(seconds / 86_400 to "d", seconds / 3600 % 24 to "h", seconds / 60 % 60 to "m", seconds % 60 to "s")
    return parts.filter { it.first > 0 }.take(2).joinToString(" ") { (value, unit) -> "$value$unit" }.ifBlank { "<1s" }
}

@Composable
internal fun StudioOverview(review: ListeningReview, comparison: ListeningReview?, heading: String, comparisonLabel: String) {
    val theme = LocalAdaptiveTheme.current
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(heading, color = theme.secondaryText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Text(studioDuration(review.playbackMs), color = theme.primaryAccent, style = MaterialTheme.typography.displaySmall)
        Text("Playback time from ${review.knownDuration} of ${review.plays} plays · ${review.measuredPlays} include corroborated intervals",
            color = theme.secondaryText, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StudioMetric("${review.plays}", "Plays", Modifier.weight(1f))
            StudioMetric("${review.songs}", "Songs", Modifier.weight(1f))
            StudioMetric("${review.artists}", "Artists", Modifier.weight(1f))
            StudioMetric("${review.albums}", "Albums", Modifier.weight(1f))
        }
        if (review.knownDuration > 0) Text("Playback time includes estimates where detailed intervals were unavailable.",
            color = theme.secondaryText, fontSize = 12.sp)
        val first = review.first
        val last = review.last
        if (first != null && last != null) Text("Recorded plays · ${first.format(studioDate)} to ${last.format(studioDate)}",
            color = theme.secondaryText, fontSize = 12.sp)
        if (review.plays == 0) Text("No saved plays in this period.", color = theme.primaryText, fontSize = 13.sp)
        if (comparison != null && comparison.plays > 0 && review.plays > 0) {
            val difference = review.plays - comparison.plays
            Text("${if (difference >= 0) "+" else "−"}${kotlin.math.abs(difference)} plays vs. $comparisonLabel (${comparison.plays})",
                color = theme.primaryText, fontSize = 13.sp)
        }
    }
}

@Composable
internal fun StudioCharts(review: ListeningReview, last: LocalDate, onDate: (LocalDate) -> Unit) {
    val theme = LocalAdaptiveTheme.current
    var activeChart by remember { mutableStateOf("Daily") }
    val days = remember(review, last) { (29 downTo 0).map { last.minusDays(it.toLong()) } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StudioSection("Listening map") {
            StudioChips {
                listOf("Daily", "Hours", "Week", "Year", "Month", "Mix").forEach { label ->
                    FilterChip(selected = activeChart == label, onClick = { activeChart = label }, label = { Text(label) })
                }
            }
            when (activeChart) {
                "Daily" -> {
                    Text("Last 30 days in this view", color = theme.secondaryText)
                    StudioBars(days.map { review.days[it]?.plays ?: 0 }, "Daily play counts", line = true)
                    Text("Tap a date to see its plays", color = theme.secondaryText, fontSize = 12.sp)
                    StudioChips {
                        days.takeLast(7).forEach { day ->
                            TextButton(onClick = { onDate(day) }) { Text(day.format(DateTimeFormatter.ofPattern("d MMM"))) }
                        }
                    }
                }
                "Hours" -> {
                    StudioBars(review.hours.map { it.plays }, "Plays by local hour")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("12 am", "6 am", "Noon", "6 pm", "11 pm").forEach { Text(it, color = theme.secondaryText, fontSize = 10.sp) }
                    }
                }
                "Week" -> StudioHeatmap(
                    review.weekdayHours.map { it.plays }, 24, 7, "Listening by weekday and hour", onCell = null
                )
                "Year" -> {
                    val first = last.minusDays(363)
                    val offset = first.dayOfWeek.value - 1
                    val start = first.minusDays(offset.toLong())
                    val values = (0 until 371).map { cell ->
                        val day = start.plusDays(cell.toLong())
                        if (day in first..last) review.days[day]?.plays ?: 0 else -1
                    }
                    StudioHeatmap(values, 53, 7, "Listening heatmap, up to 52 weeks",
                        onCell = { cell -> start.plusDays(cell.toLong()).takeIf { it in first..last }?.let(onDate) },
                        columnsAreWeeks = true)
                    Text("Dim cells have no saved plays. Choose Year or History for longer coverage.",
                        color = theme.secondaryText, fontSize = 12.sp)
                }
                "Month" -> StudioMonth(YearMonth.from(last), review.days, onDate)
                else -> {
                    StudioDistribution("Players", review.sources)
                    StudioDistribution("Genres", review.genres)
                }
            }
            Text("Charts count available plays by their recorded start time.", color = theme.secondaryText, fontSize = 12.sp)
        }
    }
}

@Composable
private fun StudioBars(values: List<Int>, description: String, line: Boolean = false) {
    val color = LocalAdaptiveTheme.current.primaryAccent
    val maximum = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    Canvas(Modifier.fillMaxWidth().height(95.dp).semantics {
        contentDescription = "$description. Peak $maximum plays. ${values.sum()} plays shown."
    }) {
        val step = size.width / values.size.coerceAtLeast(1)
        val chartHeight = (size.height - 4.dp.toPx()).coerceAtLeast(1f)
        var previous: Offset? = null
        values.forEachIndexed { i, value ->
            val high = value.toFloat() / maximum * chartHeight
            val left = i * step
            val width = (step * 0.64f).coerceAtLeast(1f)
            drawRoundRect(color.copy(alpha = if (line) 0.28f else 0.76f), Offset(left, size.height - maxOf(high, 2f)),
                Size(width, maxOf(high, 2f)), CornerRadius(3.dp.toPx()))
            if (line) {
                val current = Offset(left + width / 2, size.height - high)
                previous?.let { drawLine(color, it, current, strokeWidth = 2.dp.toPx()) }
                previous = current
            }
        }
    }
}

@Composable
private fun StudioHeatmap(
    values: List<Int>, columns: Int, rows: Int, description: String, onCell: ((Int) -> Unit)?,
    columnsAreWeeks: Boolean = false
) {
    val color = LocalAdaptiveTheme.current.primaryAccent
    val max = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    val click = if (onCell == null) Modifier else Modifier.pointerInput(columns, rows, onCell, columnsAreWeeks) {
        detectTapGestures {
            val x = (it.x / (size.width.toFloat() / columns)).toInt().coerceIn(0, columns - 1)
            val y = (it.y / (size.height.toFloat() / rows)).toInt().coerceIn(0, rows - 1)
            onCell(if (columnsAreWeeks) x * rows + y else y * columns + x)
        }
    }
    Canvas(Modifier.fillMaxWidth().height(if (columnsAreWeeks) 67.dp else 94.dp).then(click).semantics {
        contentDescription = "$description. ${values.count { it > 0 }} active cells, peak ${values.maxOrNull()?.coerceAtLeast(0) ?: 0}."
    }) {
        val w = size.width / columns
        val h = size.height / rows
        values.forEachIndexed { index, value ->
            if (value < 0) return@forEachIndexed
            val x = if (columnsAreWeeks) index / rows else index % columns
            val y = if (columnsAreWeeks) index % rows else index / columns
            val opacity = if (value == 0) 0.12f else 0.28f + 0.72f * value / max
            drawRoundRect(color.copy(alpha = opacity), Offset(w * x, h * y),
                Size((w - 2f).coerceAtLeast(1f), (h - 2f).coerceAtLeast(1f)), CornerRadius(2f))
        }
    }
}

@Composable
private fun StudioMonth(month: YearMonth, days: Map<LocalDate, ListeningBucket>, onDate: (LocalDate) -> Unit) {
    val theme = LocalAdaptiveTheme.current
    Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), color = theme.primaryText)
    Row(Modifier.fillMaxWidth()) {
        java.time.DayOfWeek.entries.forEach { day ->
            Text(day.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f), color = theme.secondaryText)
        }
    }
    val start = month.atDay(1).minusDays((month.atDay(1).dayOfWeek.value - 1).toLong())
    for (week in 0..5) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (day in 0..6) {
                val date = start.plusDays((week * 7 + day).toLong())
                val inMonth = YearMonth.from(date) == month
                val count = days[date]?.plays ?: 0
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(6.dp))
                        .background(theme.primaryAccent.copy(alpha = when { !inMonth -> 0f; count > 0 -> 0.28f; else -> 0.08f }))
                        .clickable(enabled = inMonth) { onDate(date) }.padding(3.dp)
                        .semantics { contentDescription = "${date.format(studioDate)}. $count saved plays." }
                ) {
                    Text(if (inMonth) date.dayOfMonth.toString() else " ", color = theme.primaryText, fontSize = 11.sp)
                    Text(if (inMonth && count > 0) count.toString() else " ", color = theme.secondaryText, fontSize = 9.sp)
                }
            }
        }
    }
}

@Composable
private fun StudioDistribution(title: String, buckets: Map<String, ListeningBucket>) {
    val theme = LocalAdaptiveTheme.current
    val total = buckets.values.sumOf { it.plays }.coerceAtLeast(1)
    Text(title, color = theme.primaryText, fontWeight = FontWeight.Medium)
    if (buckets.isEmpty()) Text("No category data in this period.", color = theme.secondaryText, fontSize = 12.sp)
    buckets.toList().sortedByDescending { it.second.plays }.take(6).forEach { (key, bucket) ->
        Row(Modifier.fillMaxWidth()) {
            Text(key, Modifier.weight(1f), color = theme.secondaryText)
            Text("${bucket.plays * 100 / total}%", color = theme.primaryText)
        }
        LinearProgressIndicator(progress = { bucket.plays.toFloat() / total }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
internal fun StudioPatterns(stats: ListeningReview, today: LocalDate, singleSong: Boolean, includeDiscoveries: Boolean = !singleSong) {
    val theme = LocalAdaptiveTheme.current
    StudioSection(if (singleSong) "This song in your history" else "Listening patterns") {
        val best = stats.peakHour
        StudioDetail("Busiest hour", best?.let { "%02d:00".format(it) } ?: "—")
        StudioDetail("Average time on recorded days", studioDuration(stats.activeDayAverageMs ?: 0))
        StudioDetail("Average playback per known play", studioDuration(stats.averagePlayMs ?: 0))
        StudioDetail("Recorded replays within 30 minutes", stats.replays.toString())
        StudioDetail("Recorded skips", stats.skipped.toString())
        StudioDetail("Days since latest recorded play", stats.last?.let { java.time.temporal.ChronoUnit.DAYS.between(it, today).toString() } ?: "—")
        StudioDetail("Longest gap between saved play dates", stats.longestGapDays?.let { "$it days" } ?: "—")
        if (includeDiscoveries) {
            StudioDetail("Tracks first seen in this history", stats.currentFirstPlays.toString())
            StudioDetail("Artists first seen in this history", stats.currentFirstArtists.toString())
            StudioDetail("Artist diversity", studioPercent(stats.artistDiversity))
            StudioDetail("Song diversity", studioPercent(stats.songDiversity))
            StudioDetail("Known genre diversity", studioPercent(stats.genreDiversity))
            StudioDetail("Song concentration", studioPercent(stats.concentration))
        }
        Text("Recorded gaps can include times when tracking was unavailable.", color = theme.secondaryText, fontSize = 12.sp)
    }
}

@Composable
internal fun StudioRecords(stats: ListeningReview) {
    StudioSection("Listening records") {
        StudioDetail("Most active day", stats.bestDay?.let { "${it.key.format(studioDate)} · ${studioDuration(it.value.playbackMs)}" } ?: "—")
        StudioDetail("Most active week", studioDuration(stats.bestWeek?.playbackMs ?: 0))
        StudioDetail("Most active month", studioDuration(stats.bestMonth?.playbackMs ?: 0))
        StudioDetail("Longest recorded streak", "${stats.longestStreak} days")
        val milestone = com.tunemind.app.sync.WeeklyShareDropWorker.latestMilestone(stats.plays.toLong())
        if (milestone > 0) StudioDetail("Period milestone", "$milestone recorded plays")
    }
}

@Composable
private fun StudioDetail(label: String, value: String) {
    val theme = LocalAdaptiveTheme.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), color = theme.secondaryText, fontSize = 13.sp)
        Text(value, color = theme.primaryText, fontSize = 13.sp)
    }
}

@Composable
private fun StudioMetric(value: String, label: String, modifier: Modifier) {
    val theme = LocalAdaptiveTheme.current
    Column(modifier) {
        Text(value, color = theme.primaryText, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = theme.secondaryText, fontSize = 12.sp)
    }
}

private fun studioPercent(value: Double?) = value?.let { "${(it * 100).toInt()}%" } ?: "—"

@Composable
internal fun StudioDateDialog(from: String, to: String, today: LocalDate, onClose: () -> Unit, onApply: (LocalDate, LocalDate) -> Unit) {
    var start by remember(from) { mutableStateOf(from) }
    var end by remember(to) { mutableStateOf(to) }
    val first = runCatching { LocalDate.parse(start) }.getOrNull()
    val last = runCatching { LocalDate.parse(end) }.getOrNull()
    val valid = first != null && last != null && first <= last && last <= today && first.year >= 1900
    StudioFeaturePage("Custom date range", onClose) {
        OutlinedTextField(start, { start = it.take(10) }, label = { Text("From · YYYY-MM-DD") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(end, { end = it.take(10) }, label = { Text("To · YYYY-MM-DD") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(enabled = valid, onClick = { if (first != null && last != null) onApply(first, last) }) { Text("Apply dates") }
    }
}

@Composable
internal fun StudioCorrectionDialog(
    row: CrossAppPlayLogEntity, onClose: () -> Unit, onSave: (String?, String?, String?, Boolean) -> Unit
) {
    var title by remember(row.playLogId) { mutableStateOf(row.title) }
    var artist by remember(row.playLogId) { mutableStateOf(row.artist) }
    var album by remember(row.playLogId) { mutableStateOf(row.album) }
    var removing by remember(row.playLogId) { mutableStateOf(false) }
    val theme = LocalAdaptiveTheme.current
    StudioFeaturePage("Edit play", onClose) {
        OutlinedTextField(title, { title = it.take(500) }, label = { Text("Song") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(artist, { artist = it.take(500) }, label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(album, { album = it.take(500) }, label = { Text("Album") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(enabled = title.isNotBlank(), onClick = { onSave(title.trim(), artist.trim(), album.trim(), false) }) { Text("Save changes") }
        HorizontalDivider(color = theme.border)
        TextButton(onClick = { removing = true }) { Text("Remove play", color = theme.error) }
        if (removing) com.tunemind.app.ui.components.StudioActionPage(
            onDismissRequest = { removing = false },
            title = { Text("Remove this play?") },
            text = { Text("This play will be hidden on this device. You can restore it from Data.") },
            confirmButton = { TextButton(onClick = { onSave(row.title, row.artist, row.album, true) }) { Text("Remove", color = theme.error) } },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } }
        )
    }
}

@Composable
internal fun StudioDataDialog(
    corrections: List<ListeningCorrection>,
    imports: List<ListeningImportBatch>,
    onClose: () -> Unit,
    onImport: () -> Unit,
    onExport: (ListeningFileFormat) -> Unit,
    onRestore: (String) -> Unit,
    onUndoImport: (ListeningImportBatch) -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    StudioFeaturePage("Listening data", onClose) {
                Text("Imports and corrections apply on this device.", color = theme.secondaryText)
                Button(onClick = onImport) { Text("Import a TuneMind file") }
                StudioSection("Export history") {
                StudioChips {
                    ListeningFileFormat.entries.forEach { file ->
                        TextButton(onClick = { onExport(file) }) { Text("Export ${file.label}") }
                    }
                }
                }
                if (corrections.isNotEmpty()) StudioSection("Recent corrections") {
                corrections.forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(row.title.orEmpty().ifBlank { "Saved play" }, Modifier.weight(1f), color = theme.primaryText)
                        TextButton(onClick = { onRestore(row.playLogId) }) { Text("Restore") }
                    }
                }
                }
                if (imports.isNotEmpty()) StudioSection("Imports on this device") {
                imports.forEach { batch ->
                    val day = InstantFormatter.localDate(batch.firstMs)
                    Row(Modifier.fillMaxWidth()) {
                        Text("${batch.rows} plays from $day", Modifier.weight(1f), color = theme.primaryText)
                        TextButton(onClick = { onUndoImport(batch) }) { Text("Undo") }
                    }
                }
                }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioTasteDialog(context: Context, onClose: () -> Unit) {
    val theme = LocalAdaptiveTheme.current
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var received by remember { mutableStateOf("") }
    val peer = remember(received) { TasteCard.decode(received) }
    val match = peer?.let { TasteCard.compare(selected, it) }
    StudioFeaturePage("Compare tastes", onClose) {
        StudioSection("Your genres") {
                Text("Your card shares only the genres you select.", color = theme.secondaryText)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TasteCard.choices.forEach { genre ->
                            FilterChip(selected = genre in selected, onClick = {
                                selected = if (genre in selected) selected - genre else selected + genre
                            }, label = { Text(genre) })
                    }
                }
                Button(enabled = selected.isNotEmpty(), onClick = {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, TasteCard.encode(selected))
                    }
                    context.startActivity(Intent.createChooser(share, "Share selected genres"))
                }) { Text("Share my taste card") }
        }
        StudioSection("Compare with a friend") {
                OutlinedTextField(received, { received = it.take(512) }, label = { Text("Paste a friend's taste card") },
                    modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4)
                if (received.isNotBlank() && peer == null) Text("Paste the complete TuneMind taste card.", color = theme.secondaryText)
                if (match != null && peer != null) {
                    Text("$match% genre overlap", style = MaterialTheme.typography.headlineSmall, color = theme.primaryAccent)
                    Text((peer intersect selected).sorted().joinToString().ifBlank { "No selected genres in common" }, color = theme.secondaryText)
                }
        }
    }
}

private object InstantFormatter {
    fun localDate(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(studioDate)
}

internal suspend fun shareListeningWrap(context: Context, caption: String, stats: ListeningReview) {
    val uri = withContext(Dispatchers.IO) {
        val parent = File(context.cacheDir, "share_cards").apply { mkdirs() }
        val file = File(parent, "listening-wrap.png")
        val bitmap = Bitmap.createBitmap(960, 1080, Bitmap.Config.ARGB_8888)
        try {
            val canvas = android.graphics.Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            canvas.drawColor(0xFF101325.toInt())
            fun write(text: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false) {
                paint.color = color
                paint.textSize = size
                paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                canvas.drawText(text, x, y, paint)
            }
            val mint = 0xFF99F6D2.toInt()
            val white = 0xFFF5F3FF.toInt()
            val muted = 0xFFBAC1DB.toInt()
            write("TuneMind", 76f, 118f, 42f, mint, true)
            write("My listening recap", 76f, 250f, 70f, white, true)
            write(caption, 76f, 322f, 35f, muted)
            write(studioDuration(stats.playbackMs), 76f, 485f, 112f, mint, true)
            write("Playback time · includes estimates", 76f, 548f, 32f, muted)
            write("${stats.plays} plays · ${stats.songs} songs · ${stats.artists} artists", 76f, 686f, 42f, white, true)
            val recent = stats.days.values.toList().takeLast(14)
            val max = recent.maxOfOrNull { it.plays }?.coerceAtLeast(1) ?: 1
            recent.forEachIndexed { i, bucket ->
                val x = 76f + i * 56f
                val h = 120f * bucket.plays / max
                paint.color = mint
                canvas.drawRoundRect(x, 941f - h, x + 38f, 947f, 8f, 8f, paint)
            }
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, "TuneMind listening recap", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Share listening recap"))
}
