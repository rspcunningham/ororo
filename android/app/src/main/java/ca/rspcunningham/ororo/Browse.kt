package ca.rspcunningham.ororo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

private val tabs = listOf("Home", "Search", "TV Shows", "Movies", "My List", "Settings")

@Composable
fun Browse(model: TvModel, catalog: Catalog) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val nav = remember { FocusRequester() }
    var inNav by remember { mutableStateOf(false) }
    BackHandler(!inNav || tab != 0) {
        if (inNav) tab = 0
        nav.requestFocus()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Brand()
            Spacer(Modifier.width(32.dp))
            Row(Modifier.focusRequester(nav).onFocusChanged { inNav = it.hasFocus }.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tabs.forEachIndexed { i, name ->
                    Action(name, Modifier.initialFocus(i == tab), selected = i == tab) { tab = i }
                }
            }
        }
        key(tab) {
            when (tab) {
                0 -> Home(model, catalog)
                5 -> Settings(model)
                else -> Grid(model, catalog, tab)
            }
        }
    }
}

@Composable
private fun Home(model: TvModel, catalog: Catalog) {
    val watches = remember(model.history) {
        model.history.values.sortedByDescending { it.updated }.distinctBy { it.group }
            .filter { !it.done || it.group.startsWith("s") }.take(20).associateBy { it.group }
    }
    val shelves = remember(watches, model.saved, catalog) {
        (listOf("Continue watching" to watches.keys.mapNotNull(catalog.lookup::get),
            "My List" to model.saved.mapNotNull(catalog.lookup::get)) + catalog.shelves)
            .filter { it.second.isNotEmpty() }
    }
    var remove by remember { mutableStateOf<Title?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(shelves, key = { it.first }) { (name, titles) ->
            val resume = name == "Continue watching"
            Column {
                Text(name, Modifier.padding(start = 38.dp, bottom = 6.dp), fontSize = 21.sp, color = White,
                    fontWeight = FontWeight.SemiBold)
                LazyRow(contentPadding = PaddingValues(horizontal = 34.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(titles, key = { it.key }) { item ->
                        Poster(item, Modifier.width(134.dp), if (resume) watches[item.key] else null,
                            longPress = if (resume) ({ remove = item }) else null) { model.open(item, resume) }
                    }
                }
            }
        }
    }
    remove?.let { title ->
        Choices(title.name, listOf("View details", "Remove from Continue watching"), 0, { remove = null }) {
            remove = null
            if (it == 1) model.clear(title.key) else model.open(title, false)
        }
    }
}

@Composable
private fun Poster(item: Title, modifier: Modifier, progress: Watch? = null, longPress: (() -> Unit)? = null,
                   open: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier.focusProperties { canFocus = true }.onFocusChanged { focused = it.isFocused }
        .combinedClickable(onLongClick = longPress, onClick = open).padding(3.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(.70f).clip(Round).background(Panel)
            .then(if (focused) Modifier.border(3.dp, Mint, Round) else Modifier)) {
            Text(item.name, Modifier.align(Alignment.Center).padding(12.dp), color = Muted, maxLines = 4)
            AsyncImage(item.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (progress != null) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(7.dp).background(Ink)) {
                    Box(Modifier.fillMaxWidth(if (progress.done) 1f else progress.fraction)
                        .fillMaxHeight().background(Mint))
                }
            }
        }
        Text(item.name, Modifier.padding(top = 5.dp), color = if (focused) Mint else White,
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val meta = when {
            progress?.done == true -> "Next episode"
            progress != null && progress.duration > 0 -> "${(progress.duration - progress.position) / 60000} min left"
            else -> listOfNotNull(item.year, item.rating?.let { "★ $it" }).joinToString("   ")
        }
        Text(meta, color = Muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
    }
}

@Composable
private fun Grid(model: TvModel, catalog: Catalog, tab: Int) {
    var query by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    var order by rememberSaveable { mutableStateOf(if (tab == 3) Order.Recent else Order.Popular) }
    var chooseGenre by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val firstResult = remember { FocusRequester() }
    var enterResults by remember(query) { mutableStateOf(false) }
    fun submitSearch() {
        keyboard?.hide()
        enterResults = true
    }
    // A quick Search press must wait for this query, never the previous list.
    val results by key(query) {
        produceState<List<Title>?>(null, catalog, genre, order, model.saved) {
            if (tab == 1) delay(120)
            value = withContext(Dispatchers.Default) {
                when (tab) {
                    1 -> catalog.search(query)
                    4 -> model.saved.mapNotNull(catalog.lookup::get)
                    else -> catalog.browse(tab == 2, order, genre)
                }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 38.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (tab) {
                1 -> OutlinedTextField(query, { query = it }, Modifier.width(440.dp).initialFocus()
                    .onFocusChanged { if (!it.isFocused) enterResults = false }
                    .onPreviewKeyEvent {
                        if (it.key != Key.DirectionDown) return@onPreviewKeyEvent false
                        if (it.type == KeyEventType.KeyDown) submitSearch()
                        true
                    },
                    singleLine = true, placeholder = { Text("Find a show or movie") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submitSearch() }))
                4 -> Text("My List", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = White)
                else -> {
                    Order.entries.filter { tab != 3 || it != Order.Popular }.forEach { option ->
                        Action(option.label, selected = order == option) { order = option }
                    }
                    Action(genre ?: "All genres", selected = genre != null) { chooseGenre = true }
                }
            }
        }
        if (chooseGenre) {
            val options = listOf("All genres") + (if (tab == 2) catalog.shows else catalog.movies)
                .flatMap { it.genres.orEmpty() }.distinct().sorted()
            Choices("Genre", options, options.indexOf(genre ?: options.first()), { chooseGenre = false }) {
                genre = if (it == 0) null else options[it]
                chooseGenre = false
            }
        }
        results?.let { titles ->
            if (titles.isEmpty()) Text(when {
                tab == 4 -> "Open a show or movie and select Add to My List."
                tab == 1 && query.isBlank() -> "Search across TV shows and movies."
                else -> "No matches found."
            }, Modifier.padding(start = 38.dp, top = 10.dp), color = Muted)
            key(query, order, genre) {
                val grid = rememberLazyGridState()
                LaunchedEffect(enterResults, titles) {
                    if (enterResults && titles.isNotEmpty()) {
                        grid.scrollToItem(0)
                        snapshotFlow { grid.layoutInfo.visibleItemsInfo.any { it.index == 0 } }.first { it }
                        firstResult.requestFocus()
                        enterResults = false
                    }
                }
                LazyVerticalGrid(GridCells.Fixed(6), state = grid, contentPadding = PaddingValues(34.dp, 2.dp, 34.dp, 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(titles, key = { it.key }) { item ->
                        val target = if (tab == 1 && item === titles.first()) Modifier.focusRequester(firstResult) else Modifier
                        Poster(item, target.fillMaxWidth()) { model.open(item, false) }
                    }
                }
            }
        }
    }
}

@Composable
fun Detail(model: TvModel, detail: Selection) {
    val t = detail.title
    val last = model.latest(t)
    val next = detail.episodes.upNext(last)
    val first = next ?: detail.episodes.firstOrNull()
    val seasons = remember(detail) { detail.episodes.map { it.season }.distinct() }
    var season by rememberSaveable(t.key) { mutableIntStateOf(first?.season ?: 1) }
    var choose by remember { mutableStateOf(false) }
    val canPlay = !t.show || first != null
    val resume = last != null && !last.done && last.resume > 0
    Box(Modifier.fillMaxSize().background(Ink)) {
        AsyncImage(t.backdrop ?: t.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Ink, Ink.copy(.86f), Ink.copy(.38f))))
            .background(Brush.verticalGradient(listOf(Ink.copy(.12f), Ink.copy(.85f)))))
        Column(Modifier.fillMaxSize().padding(horizontal = 42.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(t.name, color = White, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.summary, color = Mint, fontSize = 14.sp, maxLines = 1)
            Text(t.desc.orEmpty(), Modifier.fillMaxWidth(.73f), color = White, fontSize = 15.sp,
                lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canPlay) {
                    val label = if (resume) "Resume" else if (last?.done == true && next == null) "Play again" else "Play"
                    Action(label + (first?.let { "   ${it.code}" } ?: ""), Modifier.initialFocus(), true) {
                        model.play(detail, first)
                    }
                    if (resume) Action("Start over") { model.play(detail, first, true) }
                }
                Action(if (t.key in model.saved) "Remove from My List" else "+  Add to My List",
                    Modifier.initialFocus(!canPlay)) { model.toggle(t) }
                if (last != null) Action("Remove from history") { model.clear(t.key) }
            }
            if (seasons.isNotEmpty()) {
                Action("Season $season   ▾") { choose = true }
                if (choose) Choices("Season", seasons.map { "Season $it" }, seasons.indexOf(season),
                    { choose = false }) { season = seasons[it]; choose = false }
                key(season) {
                    LazyColumn(Modifier.width(620.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(detail.episodes.filter { it.season == season }, key = { it.id }) { ep ->
                            val record = model.history[ep.key]
                            val suffix = when {
                                record?.done == true -> "     ✓"
                                record != null -> "     ·   Resume"
                                else -> ""
                            }
                            Action(ep.label + suffix, Modifier.fillMaxWidth(), ep == next) { model.play(detail, ep) }
                        }
                    }
                }
            } else if (t.show) Text("No episodes available.", color = Muted)
        }
    }
}
