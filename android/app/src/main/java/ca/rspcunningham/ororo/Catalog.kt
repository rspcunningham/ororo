package ca.rspcunningham.ororo

import com.google.gson.annotations.SerializedName
import java.text.Normalizer
import java.util.Locale

private val marks = Regex("\\p{M}+")
private val spaces = Regex("[^\\p{L}\\p{N}]+")
fun normalize(raw: String) = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(marks, "").replace("&", " and ").replace("'", "").replace("’", "")
    .replace(spaces, " ").trim()

data class Title(
    val id: Int = 0, val name: String = "", val year: String? = null,
    val desc: String? = null, val length: Int? = null,
    @SerializedName("imdb_rating") val rating: Double? = null,
    @SerializedName("array_genres") val genres: List<String>? = null,
    @SerializedName("poster_thumb") val poster: String? = null,
    @SerializedName("backdrop_url") val backdrop: String? = null,
    @SerializedName("newest_video") val newest: Long = 0,
    @SerializedName("user_popularity") val popularity: Int = 0
) {
    @Transient var show = false
    @Transient var normalized = ""
    val key get() = (if (show) "s" else "m") + id
    val summary get() = listOfNotNull(if (show) "Series" else "Film", year,
        length?.let { "$it min" }, rating?.let { "IMDb $it" },
        genres?.take(3)?.joinToString("  ·  ")).joinToString("    /    ")
}

data class Episode(val id: Int, val season: Int, val number: String, val name: String?,
                   val plot: String? = null) {
    val key get() = "e$id"
    val code get() = "S$season E$number"
    val label get() = "$code    ${name?.ifBlank { null } ?: "Episode $number"}"
}
fun List<Episode>.ordered() = sortedWith(compareBy({ it.season }, { it.number.toIntOrNull() ?: 0 }, { it.id }))

data class Watch(val key: String, val group: String, val position: Long, val duration: Long,
                 val updated: Long = System.currentTimeMillis()) {
    val done get() = duration > 0 && (position >= duration * 0.92 || duration - position < 60_000)
    val resume get() = if (!done && position >= 15_000) position - 5_000 else 0L
    val fraction get() = if (duration <= 0) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)
}

fun List<Episode>.upNext(last: Watch?): Episode? {
    val i = indexOfFirst { it.key == last?.key }
    return if (i < 0) firstOrNull() else getOrNull(if (last?.done == true) i + 1 else i)
}

data class Selection(val title: Title, val episodes: List<Episode> = emptyList())
data class Playing(val selection: Selection, val episode: Episode?, val startMs: Long) {
    val key get() = episode?.key ?: selection.title.key
    val next get() = episode?.let { ep ->
        val i = selection.episodes.indexOf(ep)
        if (i >= 0) selection.episodes.getOrNull(i + 1) else null
    }
}

enum class Order(val label: String) { Popular("Popular"), Recent("Recent"), Rating("Top rated"), Name("A–Z") }
class Catalog(val shows: List<Title>, val movies: List<Title>) {
    private val all = shows + movies
    val lookup: Map<String, Title>
    init {
        shows.forEach { it.show = true }
        all.forEach { it.normalized = normalize(it.name) }
        lookup = all.associateBy { it.key }
    }
    val shelves = buildList {
        add("New episodes" to shows.sortedByDescending { it.newest }.take(30))
        add("Popular shows" to shows.sortedByDescending { it.popularity }.take(30))
        val recent = movies.sortedByDescending { it.id }
        add("Recently added movies" to recent.take(30))
        add("Top rated movies" to movies.filter { it.year.orEmpty() >= "2000" }
            .sortedByDescending { it.rating }.take(30))
        for (name in listOf("Comedy", "Crime", "Sci-Fi", "Documentary", "Animation"))
            add(name to recent.filter { name in it.genres.orEmpty() }.take(30))
    }

    fun browse(showsOnly: Boolean, order: Order, genre: String?): List<Title> {
        val input = if (showsOnly) shows else movies
        val items = if (genre == null) input else input.filter { genre in it.genres.orEmpty() }
        return when (order) {
            Order.Popular -> if (showsOnly) items.sortedByDescending { it.popularity } else items.sortedByDescending { it.rating }
            Order.Recent -> items.sortedByDescending { if (showsOnly) it.newest else it.id.toLong() }
            Order.Rating -> items.sortedByDescending { it.rating }
            Order.Name -> items.sortedBy { it.normalized }
        }
    }

    fun search(raw: String): List<Title> {
        val q = normalize(raw)
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ')
        return all.mapNotNull { item ->
            val name = item.normalized
            val score = when {
                name == q -> 400
                name.startsWith(q) -> 300
                words.all { name.startsWith(it) || name.contains(" $it") } ->
                    if (name.startsWith(words.first())) 250 else 200
                q.length >= 3 && name.contains(q) -> 100
                else -> return@mapNotNull null
            }
            item to score
        }.sortedWith(compareByDescending<Pair<Title, Int>> { it.second }
            .thenByDescending { it.first.rating ?: 0.0 }.thenByDescending { it.first.year })
            .take(60).map { it.first }
    }
}
