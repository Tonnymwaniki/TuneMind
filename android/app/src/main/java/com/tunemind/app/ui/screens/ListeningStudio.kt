package com.tunemind.app.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.data.auth.TuneMindAccountStorage
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.*
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.memory.*
import com.tunemind.app.ui.TuneMindViewModel
import com.tunemind.app.ui.components.StudioFeatureHeader
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.StudioFeatureWindow
import com.tunemind.app.ui.components.StudioSectionHeader
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.sync.WeeklyShareDropWorker
import com.tunemind.app.widget.ListeningWidget
import com.tunemind.app.widget.ListeningWidgetType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ListeningStudioTab(val label: String) {
    ACTIVITY("Activity"), RANKINGS("Rankings"), HISTORY("History"), WRAPS("Wraps"), MEMORIES("Rediscover")
}

private const val ARCHIVE_PAGE_SIZE = 20
private data class ArchiveCursor(val timeMs: Long, val playId: String)

@Composable
fun ListeningStudio(
    initialTab: ListeningStudioTab,
    onClose: () -> Unit,
    vm: TuneMindViewModel? = null,
    recording: String = "",
    recordingLabel: String? = null,
    onPlay: ((String, String, String?, String) -> Unit)? = null,
    useDialog: Boolean = true,
    initialDate: LocalDate? = null,
    rollingWeek: Boolean = false,
    startWithArtists: Boolean = false
) {
    val context = LocalContext.current
    val account by TuneMindAuthSessionManager.getInstance(context).activePartitionKeyFlow.collectAsState()
    val initialAccount = remember { account }
    if (account != initialAccount) {
        LaunchedEffect(account) { onClose() }
        return
    }
    val database = remember(account) { TuneMindDatabase.getInstance(context) }
    val dao = remember(database) { database.listeningHistoryDao() }

    if (useDialog) {
        StudioFeatureWindow(onClose) {
            ListeningStudioContent(dao, initialTab, onClose, vm, recording, recordingLabel, onPlay, initialDate, rollingWeek, startWithArtists)
        }
    } else {
        val theme = LocalAdaptiveTheme.current
        BackHandler(onBack = onClose)
        StudioAmbientBackground(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.primaryBackground)
        ) {
            ListeningStudioContent(dao, initialTab, onClose, vm, recording, recordingLabel, onPlay, initialDate, rollingWeek, startWithArtists)
        }
    }
}

@Composable
private fun ListeningStudioContent(
    dao: ListeningHistoryDao,
    initialTab: ListeningStudioTab,
    onClose: () -> Unit,
    vm: TuneMindViewModel?,
    recording: String,
    recordingLabel: String?,
    onPlay: ((String, String, String?, String) -> Unit)?,
    initialDate: LocalDate?,
    rollingWeek: Boolean,
    startWithArtists: Boolean
) {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val owner = remember(dao) { TuneMindAccountStorage.resolveActivePartitionKey(context) }
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now(zone)
    val repo = remember(dao, zone) { ListeningReviewRepository(dao, zone) }
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var period by rememberSaveable(initialDate?.toString()) {
        mutableStateOf(when {
            rollingWeek -> ListeningPeriod.CUSTOM
            initialDate != null -> ListeningPeriod.DAY
            recording.isEmpty() && initialTab != ListeningStudioTab.HISTORY -> ListeningPeriod.WEEK
            else -> ListeningPeriod.HISTORY
        })
    }
    var date by rememberSaveable(initialDate?.toString()) { mutableStateOf((initialDate ?: today).toString()) }
    val rangeEnd = if (rollingWeek) initialDate ?: today else today
    var from by rememberSaveable { mutableStateOf(rangeEnd.minusDays(6).toString()) }
    var to by rememberSaveable { mutableStateOf(rangeEnd.toString()) }
    var pickRange by remember { mutableStateOf(false) }
    var source by rememberSaveable { mutableStateOf("") }
    var sources by remember { mutableStateOf(emptyList<String>()) }
    var sourceMenu by remember { mutableStateOf(false) }
    var dimension by rememberSaveable { mutableStateOf(if (startWithArtists) "artists" else "songs") }
    var byTime by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var groupKind by rememberSaveable { mutableStateOf("") }
    var groupKey by rememberSaveable { mutableStateOf("") }
    var groupName by rememberSaveable { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var review by remember { mutableStateOf<ListeningReview?>(null) }
    var comparison by remember { mutableStateOf<ListeningReview?>(null) }
    var previousRanks by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var ranks by remember { mutableStateOf(emptyList<ListeningRank>()) }
    var timeline by remember { mutableStateOf(emptyList<CrossAppPlayLogEntity>()) }
    var rankLimitReached by remember { mutableStateOf(false) }
    var timelineHasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var changingPage by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var focus by remember { mutableStateOf<ListeningRank?>(null) }
    var focusReview by remember { mutableStateOf<ListeningReview?>(null) }
    var editing by remember { mutableStateOf<CrossAppPlayLogEntity?>(null) }
    var dataOpen by remember { mutableStateOf(false) }
    var widgetOpen by remember { mutableStateOf(false) }
    var previewPulse by remember { mutableStateOf(false) }
    var milestonesEnabled by remember { mutableStateOf(WeeklyShareDropWorker.milestonesEnabled(context)) }
    var tasteOpen by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<ListeningImportPreview?>(null) }
    var importUndo by remember { mutableStateOf<ListeningImportBatch?>(null) }
    var corrections by remember { mutableStateOf(emptyList<ListeningCorrection>()) }
    var imports by remember { mutableStateOf(emptyList<ListeningImportBatch>()) }
    var randomPick by remember { mutableStateOf<CrossAppPlayLogEntity?>(null) }
    var forgotten by remember { mutableStateOf<List<ListeningRank>>(emptyList()) }
    var wrapRanks by remember { mutableStateOf<Map<String, List<ListeningRank>>>(emptyMap()) }
    val fresh = vm?.recentlyGraduatedVaultTracks?.collectAsState()?.value.orEmpty()
    val anchor = LocalDate.parse(date)
    val dates = period.dates(anchor, LocalDate.parse(from), LocalDate.parse(to))
    val activeRange = remember(dates, revision) { ListeningRange.of(dates.first, dates.second, zone, Instant.now()) }
    val caption = dates.first?.let { first ->
        if (first == dates.second) first.format(studioDate) else "${first.format(studioDate)} – ${dates.second.format(studioDate)}"
    } ?: "Available history"
    val dataScope = remember(activeRange, source, query, recording, groupKind, groupKey, dimension, byTime, revision, tab) { Any() }
    val currentDataScope by rememberUpdatedState(dataScope)
    val launchBusy = remember(dataScope) { mutableStateOf(false) }
    var archiveCursors by remember(dates, source, query, recording, groupKind, groupKey, tab) {
        mutableStateOf(emptyList<ArchiveCursor>())
    }
    val listState = rememberLazyListState()

    suspend fun readArchivePage(cursor: ArchiveCursor?): List<CrossAppPlayLogEntity> = withContext(Dispatchers.IO) {
        dao.page(activeRange.startMs, activeRange.endMs, source, query.trim().lowercase(Locale.ROOT), recording,
            cursor?.timeMs ?: activeRange.endMs, cursor?.playId.orEmpty(), ARCHIVE_PAGE_SIZE + 1, groupKind, groupKey)
    }

    fun launchWork(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status = error.message?.takeIf { it.length in 1..160 } ?: "Couldn’t complete that action."
            } finally {
                launchBusy.value = false
            }
        }
    }

    fun loadNextPage() {
        if (changingPage || loading) return
        changingPage = true
        val captured = dataScope
        launchWork {
            try {
                if (tab == ListeningStudioTab.RANKINGS && ranks.size < 10_000) {
                    val added = withContext(Dispatchers.IO) {
                        repo.ranks(activeRange, source, dimension, byTime, ranks.lastOrNull(), minOf(50, 10_000 - ranks.size))
                    }
                    if (currentDataScope === captured) {
                        ranks = ranks + added
                        rankLimitReached = added.size < 50 || ranks.size >= 10_000
                    }
                }
            } finally {
                changingPage = false
            }
        }
    }

    fun moveArchivePage(forward: Boolean) {
        if (changingPage || loading) return
        val nextCursors = if (forward) {
            val last = timeline.lastOrNull() ?: return
            archiveCursors + ArchiveCursor(last.playedAtMs, last.playLogId)
        } else archiveCursors.dropLast(1)
        val captured = dataScope
        changingPage = true
        launchWork {
            try {
                val rows = readArchivePage(nextCursors.lastOrNull())
                if (currentDataScope === captured) {
                    if (!forward || rows.isNotEmpty()) {
                        archiveCursors = nextCursors
                        timeline = rows.take(ARCHIVE_PAGE_SIZE)
                        listState.scrollToItem(0)
                    }
                    timelineHasMore = rows.size > ARCHIVE_PAGE_SIZE
                }
            } finally {
                changingPage = false
            }
        }
    }

    val writeExport: (ListeningFileFormat, Uri?) -> Unit = { format, uri ->
        if (uri != null) launchWork {
            withContext(Dispatchers.IO) {
                val stream = context.contentResolver.openOutputStream(uri) ?: error("Couldn’t open the destination.")
                ListeningFiles.export(dao, stream, format, ListeningRange.of(null, today, zone, Instant.now()))
            }
            status = "Listening history exported."
        }
    }
    val jsonExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        writeExport(ListeningFileFormat.JSON, it)
    }
    val csvExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {
        writeExport(ListeningFileFormat.CSV, it)
    }
    val lineExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) {
        writeExport(ListeningFileFormat.JSONL, it)
    }
    val fileImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) launchWork {
            preview = withContext(Dispatchers.IO) {
                val stream = context.contentResolver.openInputStream(uri) ?: error("Couldn’t open the selected file.")
                ListeningFiles.preview(stream)
            }
        }
    }

    LaunchedEffect(dao) {
        dao.observeChanges().collect { revision++ }
    }
    LaunchedEffect(dataScope) {
        loading = true
        review = null
        comparison = null
        previousRanks = emptyMap()
        ranks = emptyList()
        wrapRanks = emptyMap()
        timeline = emptyList()
        rankLimitReached = false
        timelineHasMore = false
        try {
            if (query.isNotBlank()) kotlinx.coroutines.delay(200)
            sources = withContext(Dispatchers.IO) { dao.sources() }
            val previousRange = dates.first?.let { first ->
                val last = minOf(dates.second, today)
                val numberOfDays = java.time.temporal.ChronoUnit.DAYS.between(first, last) + 1
                if (numberOfDays <= 0) null else {
                    val previousFirst = if (period == ListeningPeriod.YEAR) first.minusYears(1) else first.minusDays(numberOfDays)
                    val previousLast = if (period == ListeningPeriod.YEAR) last.minusYears(1) else first.minusDays(1)
                    ListeningRange.of(previousFirst, previousLast, zone, Instant.now())
                }
            }
            when (tab) {
                ListeningStudioTab.RANKINGS -> {
                    ranks = withContext(Dispatchers.IO) { repo.ranks(activeRange, source, dimension, byTime) }
                    rankLimitReached = ranks.size < 50
                    if (previousRange != null) previousRanks = withContext(Dispatchers.IO) {
                        repo.ranks(previousRange, source, dimension, byTime).mapIndexed { index, row ->
                            row.itemKey to index + 1
                        }.toMap()
                    }
                }
                ListeningStudioTab.HISTORY -> {
                    val rows = readArchivePage(archiveCursors.lastOrNull())
                    timeline = rows.take(ARCHIVE_PAGE_SIZE)
                    timelineHasMore = rows.size > ARCHIVE_PAGE_SIZE
                }
                ListeningStudioTab.MEMORIES -> {
                    review = withContext(Dispatchers.IO) { repo.review(activeRange, source, recording) }
                    ranks = withContext(Dispatchers.IO) { repo.ranks(activeRange, source, "songs", false, limit = 20) }
                    forgotten = withContext(Dispatchers.IO) {
                        val available = ListeningRange.of(null, today, zone, Instant.now())
                        repo.forgotten(available, source, today.minusDays(30).atStartOfDay(zone).toInstant().toEpochMilli())
                    }
                    randomPick = null
                }
                ListeningStudioTab.ACTIVITY, ListeningStudioTab.WRAPS -> {
                    review = withContext(Dispatchers.IO) { repo.review(activeRange, source, recording) }
                    if (tab == ListeningStudioTab.WRAPS) {
                        wrapRanks = withContext(Dispatchers.IO) {
                            listOf("songs", "artists", "albums", "genres").associateWith { dim ->
                                repo.ranks(activeRange, source, dim, false, limit = 5)
                            }
                        }
                    }
                    if (previousRange != null) comparison = withContext(Dispatchers.IO) {
                        repo.review(previousRange, source, recording)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = "Couldn’t load this view. Try another date or reopen Listening Studio."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(focus, dimension, activeRange, source) {
        focusReview = null
        val item = focus ?: return@LaunchedEffect
        try {
            focusReview = withContext(Dispatchers.IO) {
                repo.review(activeRange, source, groupKind = dimension, groupKey = item.itemKey)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            focus = null
            status = "Couldn’t load the listening details."
        }
    }

    val visibleTabs = if (recording.isBlank()) ListeningStudioTab.entries else listOf(ListeningStudioTab.ACTIVITY, ListeningStudioTab.HISTORY)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        StudioFeatureHeader(recordingLabel ?: "Listening Studio", onClose, actions = {
                if (recording.isBlank()) TextButton(onClick = {
                    dataOpen = true
                    launchWork {
                        corrections = withContext(Dispatchers.IO) { dao.corrections() }
                        imports = withContext(Dispatchers.IO) { dao.imports() }
                    }
                }) { Text("Data") }
        }, modifier = Modifier.fillMaxWidth())
        Row(
            Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            visibleTabs.forEach { choice ->
                val selected = choice == tab
                Column(Modifier.selectable(selected, role = Role.Tab, onClick = {
                    tab = choice
                    if (choice == ListeningStudioTab.HISTORY && recording.isBlank()) period = ListeningPeriod.HISTORY
                    if (choice == ListeningStudioTab.WRAPS && period == ListeningPeriod.HISTORY) period = ListeningPeriod.MONTH
                }).width(IntrinsicSize.Min), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(choice.label, Modifier.padding(horizontal = 10.dp, vertical = 13.dp),
                        color = if (selected) theme.primaryAccent else theme.secondaryText,
                        style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    Box(Modifier.fillMaxWidth().height(2.dp)
                        .background(if (selected) theme.primaryAccent else androidx.compose.ui.graphics.Color.Transparent))
                }
            }
        }
        HorizontalDivider(color = theme.border)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = listState,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item("range") {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    StudioChips {
                        ListeningPeriod.entries.forEach { choice -> FilterChip(
                            selected = period == choice,
                            onClick = { if (choice == ListeningPeriod.CUSTOM) pickRange = true else period = choice },
                            label = { Text(choice.label) }
                        ) }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(caption, Modifier.weight(1f), color = theme.secondaryText, fontSize = 13.sp)
                        Box {
                            TextButton(onClick = { sourceMenu = true }) { Text(source.ifBlank { "All players" }, maxLines = 1) }
                            DropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                                (listOf("") + sources).forEach { item -> DropdownMenuItem(
                                    text = { Text(item.ifBlank { "All players" }) },
                                    onClick = { source = item; sourceMenu = false }
                                ) }
                            }
                        }
                    }
                    if (period !in listOf(ListeningPeriod.CUSTOM, ListeningPeriod.HISTORY)) {
                        StudioChips {
                            TextButton(onClick = { date = moveListeningPeriod(anchor, period, -1).toString() }) {
                                Text("Previous ${period.label.lowercase()}")
                            }
                            TextButton(enabled = dates.second < today, onClick = {
                                date = minOf(today, moveListeningPeriod(anchor, period, 1)).toString()
                            }) { Text("Next ${period.label.lowercase()}") }
                            if (anchor != today) TextButton(onClick = { date = today.toString() }) { Text("Current") }
                        }
                    }
                }
            }
            status?.let { message ->
                item("status") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, Modifier.weight(1f), color = theme.primaryText)
                        TextButton(onClick = { status = null }) { Text("Dismiss") }
                    }
                }
            }
            when (tab) {
                ListeningStudioTab.RANKINGS -> {
                    item("rank-filters") {
                        Column {
                            StudioChips {
                                listOf("songs", "artists", "albums", "genres", "players").forEach { kind ->
                                    FilterChip(selected = dimension == kind, onClick = { dimension = kind },
                                        label = { Text(kind.replaceFirstChar { it.uppercase() }) })
                                }
                            }
                            StudioChips {
                                FilterChip(selected = !byTime, onClick = { byTime = false }, label = { Text("By plays") })
                                FilterChip(selected = byTime, onClick = { byTime = true }, label = { Text("By playback time") })
                            }
                            Text("Rankings use available play records. Unknown album and genre entries are omitted.",
                                color = theme.secondaryText, fontSize = 12.sp)
                            if (previousRanks.isNotEmpty()) Text(
                                "Arrows show movement for entries in the previous period’s top 50.",
                                color = theme.secondaryText, fontSize = 12.sp
                            )
                        }
                    }
                    items(ranks.size, key = { ranks[it].itemKey }) { i ->
                        val rank = ranks[i]
                        StudioRankRow(i + 1, rank, byTime, previousRanks[rank.itemKey], onOpen = { focus = rank })
                    }
                    if (!rankLimitReached && ranks.isNotEmpty()) item("rank-more") {
                        TextButton(enabled = !changingPage, onClick = ::loadNextPage) { Text("Load more · ${ranks.size} shown") }
                    }
                    if (ranks.isEmpty() && !loading) item("empty-rank") { StudioEmpty("No ranked entries in this period.") }
                }
                ListeningStudioTab.HISTORY -> {
                    item("search") {
                        OutlinedTextField(value = query, onValueChange = { query = it.take(160) },
                            label = { Text("Search songs, artists, or albums") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (groupName.isNotBlank()) TextButton(onClick = {
                            groupKind = ""; groupKey = ""; groupName = ""
                        }) { Text("Clear $groupName filter") }
                    }
                    items(timeline, key = { it.playLogId }) { row ->
                        StudioHistoryRow(row, zone, onEdit = { editing = row }, onPlay = onPlay)
                    }
                    if (timeline.isEmpty() && !loading) item("empty-history") { StudioEmpty("No saved plays match these filters.") }
                }
                ListeningStudioTab.ACTIVITY, ListeningStudioTab.WRAPS -> {
                    if (tab == ListeningStudioTab.WRAPS) item("archive") {
                        StudioChips {
                            (0L..5L).forEach { offset ->
                                val month = YearMonth.from(today).minusMonths(offset)
                                FilterChip(selected = period == ListeningPeriod.MONTH && YearMonth.from(anchor) == month,
                                    onClick = { period = ListeningPeriod.MONTH; date = month.atDay(1).toString() },
                                    label = { Text(month.format(DateTimeFormatter.ofPattern("MMM yy"))) })
                            }
                        }
                    }
                    review?.let { stats ->
                        item("summary") {
                            StudioOverview(
                                stats, comparison, if (tab == ListeningStudioTab.WRAPS) "Listening recap" else "Listening activity",
                                if (period == ListeningPeriod.YEAR) "the same dates last year" else "the preceding period"
                            )
                        }
                        if (tab == ListeningStudioTab.ACTIVITY) {
                            item("charts") { StudioCharts(stats, minOf(dates.second, today), onDate = { chosen ->
                                date = chosen.toString()
                                period = ListeningPeriod.DAY
                                tab = ListeningStudioTab.HISTORY
                            }) }
                            item("patterns") { StudioPatterns(stats, today, recording.isNotBlank()) }
                        } else {
                            item("wrap-highlights") {
                                StudioSection("Period highlights") {
                                    wrapRanks.forEach { (kind, rows) ->
                                        if (rows.isNotEmpty()) {
                                            Text("Top $kind", color = theme.primaryAccent, fontWeight = FontWeight.Medium)
                                            rows.forEachIndexed { index, row ->
                                                Text("${index + 1}. ${row.title} · ${row.plays} plays", color = theme.primaryText)
                                            }
                                        }
                                    }
                                    TextButton(
                                        enabled = stats.plays > 0 && !launchBusy.value,
                                        onClick = {
                                            launchBusy.value = true
                                            launchWork { shareListeningWrap(context, caption, stats) }
                                        }
                                    ) { Text("Share recap image") }
                                }
                            }
                        }
                    }
                }
                ListeningStudioTab.MEMORIES -> {
                    review?.let { stats ->
                        item("milestones") { StudioRecords(stats) }
                        item("memory-actions") {
                            StudioSection("Listen back") {
                                StudioChips {
                                    listOf("One month ago" to today.minusMonths(1), "One year ago" to today.minusYears(1)).forEach { (label, day) ->
                                        OutlinedButton(onClick = { date = day.toString(); period = ListeningPeriod.DAY; tab = ListeningStudioTab.HISTORY }) {
                                            Text(label)
                                        }
                                    }
                                    (2L..4L).forEach { years ->
                                        OutlinedButton(onClick = { date = today.minusYears(years).toString(); period = ListeningPeriod.DAY; tab = ListeningStudioTab.HISTORY }) {
                                            Text("On this day · ${today.year - years}")
                                        }
                                    }
                                }
                                StudioChips {
                                    listOf("songs" to "Song", "artists" to "Artist", "albums" to "Album").forEach { (kind, label) ->
                                        OutlinedButton(onClick = {
                                            launchWork {
                                                val chosen = withContext(Dispatchers.IO) { repo.random(activeRange, source, kind) }
                                                if (chosen == null) status = "No ${label.lowercase()} to pick."
                                                else {
                                                    randomPick = withContext(Dispatchers.IO) {
                                                        if (kind == "songs") dao.page(activeRange.startMs, activeRange.endMs, source, "", chosen.itemKey, activeRange.endMs, "", 1).firstOrNull()
                                                        else null
                                                    }
                                                    if (randomPick == null) status = chosen.title
                                                }
                                            }
                                        }) { Text("Random $label") }
                                    }
                                }
                                randomPick?.let { StudioHistoryRow(it, zone, onEdit = { editing = it }, onPlay = onPlay) }
                                if (forgotten.isNotEmpty()) {
                                    Text("Forgotten favourites", color = theme.primaryAccent)
                                    forgotten.forEach { item ->
                                        TextButton(onClick = {
                                            groupKind = "songs"; groupKey = item.itemKey; groupName = item.title
                                            period = ListeningPeriod.HISTORY
                                            query = ""
                                            tab = ListeningStudioTab.HISTORY
                                        }) { Text("${item.title} · ${item.plays} recorded plays") }
                                    }
                                }
                                if (fresh.isNotEmpty()) Text("${fresh.size} recently recovered in Fresh", color = theme.secondaryText)
                                TextButton(onClick = { widgetOpen = true }) { Text("Set up a home-screen widget") }
                                TextButton(onClick = { tasteOpen = true }) { Text("Compare tastes privately") }
                                TextButton(onClick = {
                                    launchWork {
                                        val next = !milestonesEnabled
                                        val plays = withContext(Dispatchers.IO) { dao.countedPlays() }
                                        if (owner != TuneMindAccountStorage.resolveActivePartitionKey(context)) return@launchWork
                                        WeeklyShareDropWorker.setMilestonesEnabled(context, next, plays)
                                        milestonesEnabled = next
                                        if (next && !WeeklyShareDropWorker.hasNotificationPermission(context)) {
                                            status = "Milestone reminders will appear when TuneMind has notification permission."
                                        }
                                    }
                                }) { Text(if (milestonesEnabled) "Turn off milestone reminders" else "Notify me at play milestones") }
                                if (vm != null && ranks.isNotEmpty()) TextButton(onClick = {
                                    vm.createOrAddToTuneMindPlaylistAsync(
                                        name = "Listening recap · $caption",
                                        description = "Top plays from your TuneMind listening history",
                                        tracks = ranks.map { PlaylistTrackInput(it.title, it.artist) },
                                        appendIfExists = true
                                    )
                                    status = "Saving to TuneMind Playlists…"
                                }) { Text("Save top songs as a playlist") }
                            }
                        }
                    }
                }
            }
            if (loading) item("loading") {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    com.tunemind.app.ui.components.TuneMindInlineLoadingPill(
                        label = "Updating listening stats…"
                    )
                }
            }
        }
        if (tab == ListeningStudioTab.HISTORY && (timelineHasMore || archiveCursors.isNotEmpty())) {
            HorizontalDivider(color = theme.border)
            HistoryPageNavigation(
                label = "Page ${archiveCursors.size + 1}",
                canGoBack = archiveCursors.isNotEmpty() && !changingPage && !loading,
                canGoForward = timelineHasMore && !changingPage && !loading,
                onBack = { moveArchivePage(false) }, onForward = { moveArchivePage(true) }
            )
        }
    }

    if (pickRange) StudioDateDialog(from, to, today, onClose = { pickRange = false }) { start, end ->
        from = start.toString()
        to = end.toString()
        period = ListeningPeriod.CUSTOM
        pickRange = false
    }
    if (previewPulse) com.tunemind.app.widget.PulsePreview { previewPulse = false }
    if (widgetOpen && !previewPulse) {
        StudioFeaturePage("Home-screen widget", onBack = { widgetOpen = false }) {
            Text("Choose the listening detail visible on your home screen.", color = theme.secondaryText)
            TextButton(onClick = { previewPulse = true }) { Text("TuneMind Pulse · Every morning") }
            ListeningWidgetType.entries.forEach { type ->
                ListItem(
                    headlineContent = { Text(type.label) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.clickable {
                        val pinned = ListeningWidget.requestPin(context, type)
                        widgetOpen = false
                        if (!pinned) status = "Add the TuneMind Listening widget from your home screen’s widget picker."
                    }
                )
                HorizontalDivider(color = theme.border)
            }
        }
    }
    if (tasteOpen) StudioTasteDialog(context, onClose = { tasteOpen = false })
    editing?.let { row ->
        StudioCorrectionDialog(row, onClose = { editing = null }, onSave = { title, artist, album, hidden ->
            launchWork {
                withContext(Dispatchers.IO) {
                    dao.correct(ListeningCorrection(row.playLogId, title, artist, album, hidden))
                }
                status = if (hidden) "Play removed from this device’s stats. Restore it under Data." else "Play updated."
            }
            editing = null
        })
    }
    focus?.let { rank ->
        StudioFeaturePage(rank.title, onBack = { focus = null }) {
                Text(listOf(rank.artist, rank.album, "${rank.plays} plays", studioDuration(rank.estimatedMs))
                    .filter { it.isNotBlank() }.joinToString(" · "), color = theme.secondaryText)
                focusReview?.let { detail ->
                    StudioOverview(detail, null, "Listening activity", "")
                    StudioPatterns(detail, today, dimension == "songs", includeDiscoveries = false)
                }
            Button(onClick = {
                groupKind = dimension; groupKey = rank.itemKey; groupName = rank.title; query = ""
                tab = ListeningStudioTab.HISTORY
                focus = null
            }) { Text("See plays") }
        }
    }
    if (dataOpen) {
        StudioDataDialog(
            corrections, imports, onClose = { dataOpen = false },
            onImport = { dataOpen = false; fileImport.launch(arrayOf("application/json", "text/*", "application/x-ndjson", "application/octet-stream")) },
            onExport = {
                dataOpen = false
                val filename = "tunemind-listening.${it.extension}"
                when (it) {
                    ListeningFileFormat.JSON -> jsonExport.launch(filename)
                    ListeningFileFormat.CSV -> csvExport.launch(filename)
                    ListeningFileFormat.JSONL -> lineExport.launch(filename)
                }
            },
            onRestore = { id ->
                launchWork {
                    corrections = withContext(Dispatchers.IO) { dao.restore(id); dao.corrections() }
                    status = "Original play restored."
                }
            },
            onUndoImport = { batch -> dataOpen = false; importUndo = batch }
        )
    }
    preview?.let { file ->
        StudioFeaturePage("Import listening history", onBack = { preview = null }) {
            Text("${file.rows.size} eligible plays · ${file.rejected} skipped", style = MaterialTheme.typography.titleMedium, color = theme.primaryText)
            Text("Existing plays are kept. Imported plays stay on this device.", color = theme.secondaryText)
            Button(enabled = file.rows.isNotEmpty(), onClick = {
                preview = null
                launchWork {
                    val count = withContext(Dispatchers.IO) { dao.insertImports(file.rows).count { it != -1L } }
                    status = "Imported $count plays. ${file.rows.size - count} already existed."
                }
            }) { Text("Import") }
        }
    }
    importUndo?.let { batch ->
        com.tunemind.app.ui.components.StudioActionPage(onDismissRequest = { importUndo = null }, title = { Text("Undo this import?") },
            text = { Text("Remove the ${batch.rows} plays added by this import.") },
            confirmButton = { TextButton(onClick = {
                importUndo = null
                launchWork {
                    withContext(Dispatchers.IO) { dao.undoImport(batch.batchId) }
                    status = "Import undone."
                }
            }) { Text("Undo import") } },
            dismissButton = { TextButton(onClick = { importUndo = null }) { Text("Cancel") } })
    }
}

internal val studioDate: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")

private fun moveListeningPeriod(date: LocalDate, period: ListeningPeriod, step: Long): LocalDate = when (period) {
    ListeningPeriod.DAY -> date.plusDays(step)
    ListeningPeriod.WEEK -> date.plusWeeks(step)
    ListeningPeriod.MONTH -> date.plusMonths(step)
    ListeningPeriod.QUARTER -> date.plusMonths(3 * step)
    ListeningPeriod.YEAR -> date.plusYears(step)
    else -> date
}

@Composable
internal fun StudioChips(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
internal fun StudioSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val theme = LocalAdaptiveTheme.current
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(color = theme.border)
        StudioSectionHeader(title)
        content()
    }
}

@Composable
private fun StudioEmpty(message: String) {
    Text(message, modifier = Modifier.padding(12.dp), color = LocalAdaptiveTheme.current.secondaryText)
}

@Composable
private fun StudioRankRow(position: Int, rank: ListeningRank, byTime: Boolean, previous: Int?, onOpen: () -> Unit) {
    val theme = LocalAdaptiveTheme.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(position.toString(), color = theme.primaryAccent, modifier = Modifier.widthIn(min = 24.dp))
        Column(Modifier.weight(1f)) {
            Text(rank.title, color = theme.primaryText, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (rank.artist.isNotBlank()) Text(rank.artist, color = theme.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(if (byTime) studioDuration(rank.estimatedMs) else "${rank.plays} plays", color = theme.secondaryText)
            val change = previous?.minus(position) ?: 0
            if (change != 0) {
                Text("${if (change > 0) "↑" else "↓"} ${kotlin.math.abs(change)} places", color = theme.primaryAccent, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun StudioHistoryRow(
    row: CrossAppPlayLogEntity,
    zone: ZoneId,
    onEdit: () -> Unit,
    onPlay: ((String, String, String?, String) -> Unit)?
) {
    val theme = LocalAdaptiveTheme.current
    val stamp = remember(row.playedAtMs, zone) {
        Instant.ofEpochMilli(row.playedAtMs).atZone(zone).format(DateTimeFormatter.ofPattern("d MMM · HH:mm"))
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.title, color = theme.primaryText, fontWeight = FontWeight.SemiBold)
                Text(listOf(row.artist, row.album).filter { it.isNotBlank() }.joinToString(" · "),
                    color = theme.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$stamp · ${row.sourceAppName}", color = theme.secondaryText, fontSize = 12.sp)
            }
            if (onPlay != null && row.importBatchId == null) IconButton(onClick = { onPlay(row.title, row.artist, null, row.sourcePackage) }) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Play ${row.title}", tint = theme.primaryText)
            }
            IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, contentDescription = "Edit play", tint = theme.secondaryText) }
        }
        HorizontalDivider(color = theme.border)
    }
}
