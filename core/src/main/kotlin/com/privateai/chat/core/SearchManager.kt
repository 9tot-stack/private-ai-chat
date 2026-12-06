package com.privateai.chat.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

@Serializable
data class SearchResult(val title: String, val url: String, val snippet: String)

/** A one-time location fix. Used for a single search and then dropped; never stored. */
data class GeoPoint(val latitude: Double, val longitude: Double)

sealed interface SearchOutcome {
    data class Results(val results: List<SearchResult>) : SearchOutcome
    /** The app should open [url] in the phone's browser. */
    data class OpenInBrowser(val url: String) : SearchOutcome
    data class Failed(val reason: String) : SearchOutcome
}

/** Pluggable search back end. */
interface SearchProvider {
    suspend fun search(query: String, location: GeoPoint?): SearchOutcome
}

/** Opens the query in the phone's browser. Free, needs no API key, and the app sends nothing itself. */
class BrowserSearchProvider(
    private val baseUrl: String = "https://www.google.com/search?q=",
) : SearchProvider {
    override suspend fun search(query: String, location: GeoPoint?): SearchOutcome =
        // Location is not added: the browser's own location setting applies.
        SearchOutcome.OpenInBrowser(baseUrl + URLEncoder.encode(query, "UTF-8"))
}

/** Minimal HTTP seam so the Brave provider can be tested without the network. */
fun interface HttpGet {
    /** Returns (status code, body). */
    fun get(url: String, headers: Map<String, String>): Pair<Int, String>
}

object UrlConnectionHttpGet : HttpGet {
    override fun get(url: String, headers: Map<String, String>): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            return code to body
        } finally {
            c.disconnect()
        }
    }
}

/**
 * Brave Search API (https://brave.com/search/api/). Sends only the query, plus the approximate
 * location headers when the user allowed location for this one search. No cookies, no chat history.
 */
class BraveSearchProvider(
    private val apiKey: String,
    private val http: HttpGet = UrlConnectionHttpGet,
    private val count: Int = 5,
) : SearchProvider {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun search(query: String, location: GeoPoint?): SearchOutcome {
        val url = "https://api.search.brave.com/res/v1/web/search?q=" +
            URLEncoder.encode(query, "UTF-8") + "&count=$count&safesearch=moderate"
        val headers = buildMap {
            put("Accept", "application/json")
            put("X-Subscription-Token", apiKey)
            if (location != null) {
                put("X-Loc-Lat", "%.3f".format(java.util.Locale.US, location.latitude))
                put("X-Loc-Long", "%.3f".format(java.util.Locale.US, location.longitude))
            }
        }
        val (code, body) = try {
            http.get(url, headers)
        } catch (e: Exception) {
            return SearchOutcome.Failed(e.message ?: "network error")
        }
        if (code !in 200..299) return SearchOutcome.Failed("HTTP $code")
        return runCatching { SearchOutcome.Results(parse(body)) }.getOrElse { SearchOutcome.Failed("bad response") }
    }

    fun parse(body: String): List<SearchResult> {
        val root = json.parseToJsonElement(body).jsonObject
        val results = (root["web"] as? JsonObject)?.get("results")?.jsonArray ?: return emptyList()
        return results.mapNotNull { el ->
            val o = el.jsonObject
            val url = o["url"]?.jsonPrimitive?.content ?: return@mapNotNull null
            SearchResult(
                title = o["title"]?.jsonPrimitive?.content.orEmpty().stripTags(),
                url = url,
                snippet = o["description"]?.jsonPrimitive?.content.orEmpty().stripTags(),
            )
        }.take(count)
    }

    private fun String.stripTags() = replace(Regex("<[^>]+>"), "")
}

/**
 * Chooses the provider from settings and makes sure only a clean query leaves the phone.
 */
class SearchManager(private val settings: () -> AppSettings, private val http: HttpGet = UrlConnectionHttpGet) {

    fun provider(): SearchProvider {
        val s = settings()
        return if (s.searchSource == SearchSource.BRAVE_API && s.braveApiKey.isNotBlank()) {
            BraveSearchProvider(s.braveApiKey.trim(), http)
        } else {
            BrowserSearchProvider()
        }
    }

    suspend fun search(question: String, location: GeoPoint?): SearchOutcome {
        val query = cleanQuery(question)
        if (query.isBlank()) return SearchOutcome.Failed("empty query")
        return provider().search(query, location)
    }

    companion object {
        private val PREFIXES = Regex(
            """^(?:please\s+)?(?:can you\s+|could you\s+)?(?:search(?:\s+google|\s+the web)?\s+(?:for\s+)?|google\s+|look up\s+)""",
            RegexOption.IGNORE_CASE,
        )

        /** Only the question itself is sent: trimmed, single line, at most 200 characters. */
        fun cleanQuery(question: String): String =
            question.replace(Regex("\\s+"), " ").trim().replace(PREFIXES, "").trim().take(200)
    }
}
