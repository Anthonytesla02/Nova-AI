package com.nova.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

data class WebFinding(
    val title: String,
    val snippet: String,
    val url: String
)

data class WebResearchResult(
    val query: String,
    val findings: List<WebFinding>,
    val combinedContext: String,
    val errorMessage: String? = null
)

class WebResearchTool {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun searchOnline(query: String): WebResearchResult = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return@withContext WebResearchResult(
                query = query,
                findings = emptyList(),
                combinedContext = "",
                errorMessage = "Empty research query."
            )
        }

        val findings = mutableListOf<WebFinding>()

        // 1. DuckDuckGo Instant Answer JSON
        fetchDuckDuckGoInstant(cleanQuery)?.let { findings.addAll(it) }

        // 2. Wikipedia OpenSearch + Summary API (great for factual / topic summaries)
        fetchWikipediaSummaries(cleanQuery)?.let { findings.addAll(it) }

        // 3. DuckDuckGo HTML Lite fallback for fresh general web snippets
        if (findings.size < 4) {
            fetchDuckDuckGoHtmlSnippets(cleanQuery)?.let { htmlResults ->
                val seenUrls = findings.map { it.url }.toSet()
                htmlResults.filterTo(findings) { it.url !in seenUrls }
            }
        }

        val distinctFindings = findings
            .filter { it.snippet.isNotBlank() }
            .distinctBy { it.title.lowercase().take(40) }
            .take(6)

        if (distinctFindings.isEmpty()) {
            return@withContext WebResearchResult(
                query = cleanQuery,
                findings = emptyList(),
                combinedContext = "No direct web snippets returned for \"$cleanQuery\".",
                errorMessage = "Online search returned no readable snippets for \"$cleanQuery\"."
            )
        }

        val formatted = distinctFindings.mapIndexed { idx, item ->
            "${idx + 1}. ${item.title}\n${item.snippet}\nSource: ${item.url}"
        }.joinToString("\n\n")

        WebResearchResult(
            query = cleanQuery,
            findings = distinctFindings,
            combinedContext = formatted,
            errorMessage = null
        )
    }

    private fun fetchDuckDuckGoInstant(query: String): List<WebFinding>? {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val url = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty()
                val parsed = json.decodeFromString<DdgInstantResponse>(body)
                val out = mutableListOf<WebFinding>()
                if (parsed.abstractText.isNotBlank()) {
                    out += WebFinding(
                        title = parsed.heading.ifBlank { query },
                        snippet = parsed.abstractText,
                        url = parsed.abstractUrl.ifBlank { "https://duckduckgo.com/?q=$encoded" }
                    )
                }
                if (parsed.answer.isNotBlank()) {
                    out += WebFinding(
                        title = "Instant Answer",
                        snippet = parsed.answer,
                        url = parsed.abstractUrl.ifBlank { "https://duckduckgo.com/?q=$encoded" }
                    )
                }
                parsed.relatedTopics.take(4).forEach { topic ->
                    if (topic.text.isNotBlank()) {
                        out += WebFinding(
                            title = topic.text.substringBefore(" - ").take(80),
                            snippet = topic.text,
                            url = topic.firstUrl.ifBlank { "https://duckduckgo.com/?q=$encoded" }
                        )
                    }
                }
                out
            }
        }.getOrNull()
    }

    private fun fetchWikipediaSummaries(query: String): List<WebFinding>? {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val searchUrl = "https://en.wikipedia.org/w/api.php?action=opensearch&search=$encoded&limit=3&namespace=0&format=json"
        val req = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonArray
                if (root.size < 4) return@runCatching null
                val titles = root[1] as? JsonArray ?: return@runCatching null
                val urls = root[3] as? JsonArray ?: return@runCatching null

                val results = mutableListOf<WebFinding>()
                val count = minOf(titles.size, urls.size, 2)
                for (i in 0 until count) {
                    val title = titles[i].jsonPrimitive.content
                    val pageUrl = urls[i].jsonPrimitive.content
                    val summarySlug = URLEncoder.encode(title.replace(' ', '_'), StandardCharsets.UTF_8.name())
                        .replace("+", "%20")
                    val sumReq = Request.Builder()
                        .url("https://en.wikipedia.org/api/rest_v1/page/summary/$summarySlug")
                        .header("User-Agent", USER_AGENT)
                        .get()
                        .build()

                    runCatching {
                        client.newCall(sumReq).execute().use { sumResp ->
                            if (sumResp.isSuccessful) {
                                val sumBody = sumResp.body?.string().orEmpty()
                                val item = json.decodeFromString<WikiSummaryResponse>(sumBody)
                                if (item.extract.isNotBlank()) {
                                    results += WebFinding(
                                        title = item.title.ifBlank { title },
                                        snippet = item.extract.take(650),
                                        url = pageUrl
                                    )
                                }
                            }
                        }
                    }
                }
                results
            }
        }.getOrNull()
    }

    private fun fetchDuckDuckGoHtmlSnippets(query: String): List<WebFinding>? {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val req = Request.Builder()
            .url("https://html.duckduckgo.com/html/?q=$encoded")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val html = resp.body?.string().orEmpty()
                extractDuckDuckGoHtmlResults(html)
            }
        }.getOrNull()
    }

    @Serializable
    private data class DdgInstantResponse(
        @SerialName("Heading") val heading: String = "",
        @SerialName("AbstractText") val abstractText: String = "",
        @SerialName("AbstractURL") val abstractUrl: String = "",
        @SerialName("Answer") val answer: String = "",
        @SerialName("RelatedTopics") val relatedTopics: List<DdgTopic> = emptyList()
    )

    @Serializable
    private data class DdgTopic(
        @SerialName("Text") val text: String = "",
        @SerialName("FirstURL") val firstUrl: String = ""
    )

    @Serializable
    private data class WikiSummaryResponse(
        val title: String = "",
        val extract: String = ""
    )

    companion object {
        private const val USER_AGENT = "NovaAssistantAndroid/1.0"

        private val anchorRegex = Regex(
            pattern = "<a[^>]*class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>",
            options = setOf(RegexOption.IGNORE_CASE)
        )
        private val snippetRegex = Regex(
            pattern = "<(?:a|div|span)[^>]*class=\"result__snippet\"[^>]*>([\\s\\S]*?)</(?:a|div|span)>",
            options = setOf(RegexOption.IGNORE_CASE)
        )

        fun extractDuckDuckGoHtmlResults(html: String): List<WebFinding> {
            val titlesAndUrls = anchorRegex.findAll(html).toList()
            val snippets = snippetRegex.findAll(html).toList()
            val count = minOf(titlesAndUrls.size, snippets.size, 5)
            val findings = mutableListOf<WebFinding>()
            for (i in 0 until count) {
                val url = stripHtmlTags(titlesAndUrls[i].groupValues[1]).ifBlank { "https://duckduckgo.com" }
                val title = stripHtmlTags(titlesAndUrls[i].groupValues[2])
                val snippet = stripHtmlTags(snippets[i].groupValues[1])
                if (title.isNotBlank() && snippet.isNotBlank()) {
                    findings += WebFinding(title = title, snippet = snippet, url = url)
                }
            }
            return findings
        }

        fun stripHtmlTags(raw: String): String {
            return raw
                .replace(Regex("<[^>]+>"), " ")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }
    }
}
