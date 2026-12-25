package ca.rspcunningham.ororo

import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

data class Account(val email: String, val password: String)
data class Track(val lang: String, val url: String)
data class Stream(val url: String?, val subtitles: List<Track>?)
private data class ShowDetail(val episodes: List<Episode>?)
class ApiError(val code: Int) : Exception(when (code) {
    401 -> "Check your Ororo email and password."
    402 -> "Your account has reached Ororo’s daily viewing limit."
    404 -> "Ororo could not find this title."
    429 -> "Ororo is busy. Try again in a minute."
    else -> "Ororo could not complete this request ($code)."
})

class OroroApi(
    account: Account, private val cache: File,
    private val hosts: List<HttpUrl> = listOf("front.ororo.tv", "front.ororo-mirror.tv")
        .map { "https://$it/api/v2/".toHttpUrl() }
) {
    private val authorization = Credentials.basic(account.email, account.password, Charsets.UTF_8)
    private val json = Gson()
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).followRedirects(false).build()
    @Volatile private var preferred = hosts.first()

    fun verify() {
        try { get("shows/0") { Unit } }
        catch (e: ApiError) { if (e.code != 404) throw e }
    }

    fun titles(kind: String): List<Title> {
        require(kind == "shows" || kind == "movies")
        // Stream one title at a time so both large lists fit on older TVs.
        return get(kind, true) { input ->
            JsonReader(input.reader()).use { reader ->
                val titles = mutableListOf<Title>()
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() != kind) { reader.skipValue(); continue }
                    reader.beginArray()
                    while (reader.hasNext()) titles.add(json.fromJson<Title>(reader, Title::class.java))
                    reader.endArray()
                }
                reader.endObject()
                check(titles.isNotEmpty())
                titles
            }
        }
    }

    fun episodes(id: Int) = get("shows/$id") {
        json.fromJson(it.reader(), ShowDetail::class.java).episodes.orEmpty().ordered()
    }

    fun playback(item: Playing): Stream {
        val path = item.episode?.let { "episodes/${it.id}" } ?: "movies/${item.selection.title.id}"
        val stream = get(path) { json.fromJson(it.reader(), Stream::class.java) }
        if (stream.url?.toHttpUrlOrNull()?.isHttps != true) throw ApiError(404)
        return stream
    }

    // No account header is ever sent to artwork, media or subtitle URLs.
    fun subtitles(track: Track): Captions {
        val url = track.url.toHttpUrl()
        require(url.isHttps)
        return http.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw ApiError(it.code)
            Captions(it.body!!.string())
        }
    }

    private fun <T> get(path: String, catalog: Boolean = false, parse: (InputStream) -> T): T {
        val file = if (catalog) File(cache, "$path.json") else null
        val tag = if (file?.isFile == true) runCatching { file.bufferedReader().use { it.readLine() } }.getOrNull() else null
        var error: Exception = IOException()
        for (host in (listOf(preferred) + hosts).distinct()) {
            val req = Request.Builder().url(host.resolve(path)!!)
                .header("Authorization", authorization).header("Accept", "application/json")
            if (!tag.isNullOrBlank()) req.header("If-None-Match", tag)
            try {
                http.newCall(req.build()).execute().use { res ->
                    if (res.code == 304 && file != null) {
                        try {
                            return file.inputStream().buffered().use { input ->
                                while (true) { val b = input.read(); if (b < 0 || b == 10) break }
                                parse(input)
                            }
                        } catch (e: Exception) {
                            if (file.delete()) return get(path, catalog, parse)
                            throw e
                        }
                    }
                    if (res.code in 500..599) { error = ApiError(res.code); continue }
                    if (!res.isSuccessful) throw ApiError(res.code)
                    preferred = host
                    val body = res.body!!
                    if (file == null) return parse(body.byteStream())
                    val data = body.bytes()
                    val result = parse(data.inputStream())
                    val etag = res.header("ETag")
                    if (etag != null) runCatching {
                        cache.mkdirs()
                        val tmp = File.createTempFile("catalog", ".tmp", cache)
                        tmp.outputStream().use { out ->
                            out.write("$etag\n".toByteArray())
                            out.write(data)
                        }
                        if (!tmp.renameTo(file)) tmp.delete()
                    }
                    return result
                }
            } catch (e: IOException) { error = e }
        }
        throw error
    }
}
