package ca.rspcunningham.ororo

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.security.MessageDigest

fun Throwable.explain(): String = when (this) {
    is ApiError -> message!!
    is IOException -> "Couldn’t reach Ororo. Check the TV’s internet connection and try again."
    else -> "Couldn’t load this data from Ororo. Please try again."
}

class TvModel(app: Application) : AndroidViewModel(app) {
    private val vault = Vault(app)
    private val cache = File(app.cacheDir, "catalog")
    private lateinit var prefs: SharedPreferences
    private val json = Gson()
    private var request: Job? = null
    private var session: Account? = null
    private var clientSession: OroroApi? = null
    val api: OroroApi get() = checkNotNull(clientSession)
    val email get() = session?.email
    var catalog by mutableStateOf<Catalog?>(null)
    var busy by mutableStateOf<String?>("Opening Ororo")
    var error by mutableStateOf<String?>(null)
    var selection by mutableStateOf<Selection?>(null)
    var playing by mutableStateOf<Playing?>(null)
    var saved by mutableStateOf(listOf<String>())
    var history by mutableStateOf(mapOf<String, Watch>())
    var primary by mutableStateOf("en")
    var secondary by mutableStateOf("")

    init {
        request = viewModelScope.launch {
            val account = withContext(Dispatchers.IO) { vault.load() }
            if (account == null) busy = null else connect(account, false)
        }
    }

    private fun task(label: String, block: suspend () -> Unit) {
        error = null
        busy = label
        request = viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (e is ApiError && e.code == 401) signOut()
                error = e.explain()
            } finally { busy = null }
        }
    }

    fun cancel() {
        request?.cancel()
        busy = null
    }

    fun connect(account: Account, fresh: Boolean = true) = task("Loading your library") {
        val client = OroroApi(account, cache)
        if (fresh) withContext(Dispatchers.IO) { client.verify() }
        val id = MessageDigest.getInstance("SHA-256").digest(account.email.lowercase().toByteArray())
            .joinToString("") { "%02x".format(it) }
        prefs = getApplication<Application>().getSharedPreferences("library-$id", Context.MODE_PRIVATE)
        val result = withContext(Dispatchers.IO) {
            val shows = async { client.titles("shows") }
            val movies = async { client.titles("movies") }
            Catalog(shows.await(), movies.await())
        }
        if (fresh) {
            val stored = withContext(Dispatchers.IO) { runCatching { vault.save(account) }.isSuccess }
            if (!stored) error = "This TV couldn’t save the sign-in securely. You can still watch this session."
        }
        clientSession = client
        session = account
        saved = prefs.getString("list", "").orEmpty().split(',').filter { it.isNotBlank() }
        history = runCatching {
            json.fromJson(prefs.getString("history", "[]"), Array<Watch>::class.java).associateBy { it.key }
        }.getOrDefault(emptyMap())
        primary = prefs.getString("first", "en") ?: "en"
        secondary = prefs.getString("second", "") ?: ""
        catalog = result
    }

    fun refresh() { session?.let { connect(it, false) } }

    fun signOut() {
        playing = null
        selection = null
        session = null
        clientSession = null
        catalog = null
        saved = emptyList()
        history = emptyMap()
        vault.clear()
        cache.deleteRecursively()
    }

    fun language(first: Boolean, value: String) {
        if (first) primary = value else secondary = value
        if (primary == secondary) { if (first) secondary = "" else primary = "" }
        prefs.edit().putString("first", primary).putString("second", secondary).apply()
    }

    fun toggle(t: Title) {
        saved = if (t.key in saved) saved - t.key else listOf(t.key) + saved
        prefs.edit().putString("list", saved.joinToString(",")).apply()
    }

    private var saveJob: Job? = null
    private fun persist(records: Map<String, Watch>) {
        history = if (records.size <= 2000) records else records - records.values.minBy { it.updated }.key
        val snapshot = history
        val dest = prefs
        saveJob?.cancel()
        saveJob = viewModelScope.launch(Dispatchers.IO) {
            val data = json.toJson(snapshot.values.toList())
            ensureActive()
            dest.edit().putString("history", data).apply()
        }
    }

    fun record(item: Playing, position: Long, duration: Long) {
        if (position <= 0 || session == null) return
        val watch = Watch(item.key, item.selection.title.key, position, duration.takeIf { it > 0 }
            ?: history[item.key]?.duration ?: 0)
        persist(history + (item.key to watch))
    }
    fun clear(group: String? = null) = persist(history.filterValues { group != null && it.group != group })
    fun latest(title: Title) = history.values.filter { it.group == title.key }.maxByOrNull { it.updated }
    fun open(title: Title, resume: Boolean) {
        fun ready(detail: Selection) {
            val next = detail.episodes.upNext(latest(title))
            if (resume && (!title.show || next != null)) play(detail, next)
            else selection = detail
        }
        if (!title.show) return ready(Selection(title))
        task("Opening ${title.name}") {
            val eps = withContext(Dispatchers.IO) { api.episodes(title.id) }
            ready(Selection(title, eps))
        }
    }

    fun play(detail: Selection, ep: Episode?, restart: Boolean = false) {
        if (detail.title.show && ep == null) return
        val start = if (restart) 0L else history[ep?.key ?: detail.title.key]?.resume ?: 0L
        playing = Playing(detail, ep, start)
    }
}
