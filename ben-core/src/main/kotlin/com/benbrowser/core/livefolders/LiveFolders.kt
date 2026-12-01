/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.livefolders

import com.benbrowser.core.json.Json
import com.benbrowser.core.json.asObject
import com.benbrowser.core.json.bool
import com.benbrowser.core.json.list
import com.benbrowser.core.json.str
import com.benbrowser.core.model.Folder
import com.benbrowser.core.model.LiveSource
import com.benbrowser.core.state.LiveItem
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

data class HttpResponse(val status: Int, val body: ByteArray)

/** Network access, supplied by the Android layer (it runs on a background thread). */
fun interface HttpGet {
    fun get(url: String, headers: Map<String, String>): HttpResponse
}

sealed class FetchResult {
    data class Ok(val items: List<LiveItem>) : FetchResult()
    data class Failed(val reason: String) : FetchResult()
}

/**
 * Zen's live folders (`src/zen/live-folders`): an RSS/Atom feed or the user's
 * GitHub pull requests and issues, refreshed every 30 minutes by default.
 */
object LiveFolders {

    fun isDue(folder: Folder, now: Long): Boolean {
        if (folder.live == null) return false
        val last = folder.liveLastFetch ?: return true
        return now - last >= folder.liveRefreshMinutes * 60_000L
    }

    fun fetch(source: LiveSource, http: HttpGet, githubToken: String? = null, now: Long = System.currentTimeMillis()): FetchResult = try {
        when (source) {
            is LiveSource.Rss -> {
                val r = http.get(source.feedUrl, mapOf("Accept" to "application/rss+xml, application/atom+xml, application/xml;q=0.9, */*;q=0.5"))
                if (r.status !in 200..299) FetchResult.Failed("HTTP ${r.status}")
                else FetchResult.Ok(FeedParser.parse(r.body, source.maxAgeHours, now).take(source.itemLimit))
            }
            is LiveSource.GitHub -> fetchGitHub(source, http, githubToken)
        }
    } catch (e: Exception) {
        FetchResult.Failed(e.message ?: e.javaClass.simpleName)
    }

    /** The GitHub search queries for a source, matching Zen's options. */
    fun gitHubQueries(source: LiveSource.GitHub): List<String> {
        val user = source.username.trim()
        val type = if (source.issues) "is:issue" else "is:pr"
        val draft = if (!source.issues && !source.includeDrafts) " draft:false" else ""
        return buildList {
            if (source.createdByMe) add("$type is:open author:$user$draft")
            if (source.assignedToMe) add("$type is:open assignee:$user$draft")
            if (source.reviewRequests && !source.issues) add("is:pr is:open review-requested:$user$draft")
        }
    }

    private fun fetchGitHub(source: LiveSource.GitHub, http: HttpGet, token: String?): FetchResult {
        if (source.username.isBlank()) return FetchResult.Failed("Filter is not set")
        val queries = gitHubQueries(source)
        if (queries.isEmpty()) return FetchResult.Failed("Filter is not set")
        val headers = buildMap {
            put("Accept", "application/vnd.github+json")
            put("X-GitHub-Api-Version", "2022-11-28")
            if (token != null) put("Authorization", "Bearer $token")
        }
        val items = LinkedHashMap<String, LiveItem>()
        for (q in queries) {
            val url = "https://api.github.com/search/issues?per_page=50&sort=updated&q=" + URLEncoder.encode(q, "UTF-8")
            val r = http.get(url, headers)
            if (r.status == 401) return FetchResult.Failed("Not signed in to GitHub")
            if (r.status !in 200..299) return FetchResult.Failed("HTTP ${r.status}")
            val root = Json.parse(String(r.body, Charsets.UTF_8)).asObject() ?: continue
            for (it in root.list("items").mapNotNull { x -> x.asObject() }) {
                val htmlUrl = it.str("html_url") ?: continue
                val repo = it.str("repository_url")?.substringAfter("/repos/") ?: ""
                if (!source.includeDrafts && it.bool("draft")) continue
                val title = (it.str("title") ?: htmlUrl) + if (repo.isNotEmpty()) " · $repo" else ""
                items.putIfAbsent(htmlUrl, LiveItem(id = htmlUrl, title = title, url = htmlUrl))
            }
        }
        return FetchResult.Ok(items.values.toList())
    }
}

object FeedParser {

    fun parse(bytes: ByteArray, maxAgeHours: Int? = null, now: Long = System.currentTimeMillis()): List<LiveItem> {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        // No DTDs or external entities: feeds come from the network.
        listOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
        ).forEach { (f, v) -> runCatching { factory.setFeature(f, v) } }
        runCatching { factory.isExpandEntityReferences = false }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        val root = doc.documentElement
        val entries = when (root.localName ?: root.tagName) {
            "feed" -> children(root, "entry").map { atomItem(it) } // Atom
            "rss" -> children(root, "channel").flatMap { children(it, "item") }.map { rssItem(it) }
            "RDF" -> children(root, "item").map { rssItem(it) } // RSS 1.0
            else -> emptyList()
        }
        val cutoff = maxAgeHours?.let { now - it * 3_600_000L }
        return entries.filter { e -> e.url.isNotBlank() && (cutoff == null || e.publishedAt == null || e.publishedAt >= cutoff) }
            .map { LiveItem(id = it.id ?: it.url, title = it.title.ifBlank { it.url }, url = it.url) }
            .distinctBy { it.url }
    }

    private data class Entry(val id: String?, val title: String, val url: String, val publishedAt: Long?)

    private fun atomItem(e: Element): Entry {
        val links = children(e, "link")
        val href = (links.firstOrNull { it.getAttribute("rel").let { r -> r.isEmpty() || r == "alternate" } } ?: links.firstOrNull())
            ?.getAttribute("href").orEmpty()
        return Entry(text(e, "id"), text(e, "title").orEmpty(), href.trim(), parseDate(text(e, "published") ?: text(e, "updated")))
    }

    private fun rssItem(e: Element): Entry {
        val link = text(e, "link")?.trim().orEmpty().ifEmpty { text(e, "guid")?.takeIf { it.startsWith("http") }.orEmpty() }
        return Entry(text(e, "guid"), text(e, "title").orEmpty(), link, parseDate(text(e, "pubDate") ?: text(e, "date")))
    }

    private fun children(e: Element, name: String): List<Element> {
        val out = ArrayList<Element>()
        val nodes = e.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n is Element && (n.localName ?: n.tagName) == name) out.add(n)
        }
        return out
    }

    private fun text(e: Element, name: String): String? = children(e, name).firstOrNull()?.textContent?.trim()

    private val dateFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "dd MMM yyyy HH:mm:ss Z",
        "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd",
    )

    fun parseDate(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        for (f in dateFormats) {
            val fmt = SimpleDateFormat(f, Locale.US).apply { isLenient = false }
            if (f.endsWith("'Z'")) fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
            runCatching { return fmt.parse(s.trim())!!.time }
        }
        return null
    }
}
