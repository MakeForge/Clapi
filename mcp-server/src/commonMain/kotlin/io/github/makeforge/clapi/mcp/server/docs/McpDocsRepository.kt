// Modified by MakeForge (2026)
package io.github.makeforge.clapi.mcp.server.docs

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class McpDocEntry(
    val slug: String,
    val title: String,
    val description: String = "",
    val category: String = "",
    val headings: List<String> = emptyList(),
    val content: String = "",
)

@Serializable
data class McpDocSummaryDto(
    val slug: String,
    val title: String,
    val description: String,
    val category: String,
    val headings: List<String>,
    val charCount: Int,
)

@Serializable
data class McpDocsListResultDto(
    val total: Int,
    val categories: List<String>,
    val docs: List<McpDocSummaryDto>,
)

@Serializable
data class McpDocSearchHitDto(
    val slug: String,
    val title: String,
    val description: String,
    val category: String,
    val score: Int,
    val matchedHeadings: List<String>,
    val snippet: String,
)

@Serializable
data class McpDocsSearchResultDto(
    val query: String,
    val totalMatches: Int,
    val hits: List<McpDocSearchHitDto>,
)

@Serializable
data class McpDocReadResultDto(
    val slug: String,
    val title: String,
    val description: String,
    val category: String,
    val section: String? = null,
    val headings: List<String>,
    val content: String,
    val charCount: Int,
)

/**
 * In-memory, lazily loaded repository of bundled Clapi documentation pages
 * compiled at build time from `docs/**/*.md` into `/clapi-docs-index.json`.
 */
class McpDocsRepository(
    entriesLoader: () -> List<McpDocEntry> = ::loadBundledEntries,
) {
    private val entries: List<McpDocEntry> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        entriesLoader().sortedBy { it.slug }
    }

    private val bySlug: Map<String, McpDocEntry> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        entries.associateBy { it.slug.lowercase() }
    }

    fun listDocs(category: String? = null): McpDocsListResultDto {
        val catFilter = category?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val filtered = if (catFilter == null) {
            entries
        } else {
            entries.filter {
                it.category.lowercase() == catFilter ||
                    it.category.lowercase().startsWith("$catFilter/") ||
                    it.slug.lowercase().startsWith("$catFilter/")
            }
        }
        return McpDocsListResultDto(
            total = filtered.size,
            categories = entries.map { it.category }.distinct().sorted(),
            docs = filtered.map { it.toSummary() },
        )
    }

    fun searchDocs(
        query: String,
        category: String? = null,
        limit: Int = 8,
    ): McpDocsSearchResultDto {
        val trimmedQuery = query.trim()
        require(trimmedQuery.isNotEmpty()) { "Missing required search 'query'." }
        val clampedLimit = limit.coerceIn(1, 20)
        val catFilter = category?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val candidates = if (catFilter == null) {
            entries
        } else {
            entries.filter {
                it.category.lowercase() == catFilter ||
                    it.category.lowercase().startsWith("$catFilter/") ||
                    it.slug.lowercase().startsWith("$catFilter/")
            }
        }

        val normalizedQuery = trimmedQuery.lowercase()
        val tokens = tokenize(normalizedQuery)
        if (tokens.isEmpty()) {
            return McpDocsSearchResultDto(query = trimmedQuery, totalMatches = 0, hits = emptyList())
        }

        val scored = candidates.mapNotNull { doc ->
            val titleLower = doc.title.lowercase()
            val slugLower = doc.slug.lowercase()
            val descLower = doc.description.lowercase()
            val contentLower = doc.content.lowercase()
            val headingsLower = doc.headings.map { it.lowercase() }

            var score = 0
            if (normalizedQuery.length >= 2) {
                if (titleLower.contains(normalizedQuery)) score += 20
                if (slugLower.contains(normalizedQuery)) score += 16
                if (headingsLower.any { it.contains(normalizedQuery) }) score += 12
                if (descLower.contains(normalizedQuery)) score += 10
                if (contentLower.contains(normalizedQuery)) score += 6
            }

            var matchedTokenCount = 0
            for (token in tokens) {
                var tokenMatched = false
                if (titleLower.contains(token)) {
                    score += 8
                    tokenMatched = true
                }
                if (slugLower.contains(token)) {
                    score += 6
                    tokenMatched = true
                }
                if (headingsLower.any { it.contains(token) }) {
                    score += 5
                    tokenMatched = true
                }
                if (descLower.contains(token)) {
                    score += 4
                    tokenMatched = true
                }
                val bodyOccurrences = countOccurrences(contentLower, token, maxCount = 5)
                if (bodyOccurrences > 0) {
                    score += 1 + bodyOccurrences
                    tokenMatched = true
                }
                if (tokenMatched) matchedTokenCount++
            }

            if (score <= 0) return@mapNotNull null

            // Bonus when every query token matches somewhere in the page
            if (tokens.size > 1 && matchedTokenCount == tokens.size) {
                score += 10
            }

            // Slight preference for high-signal reference pages on tie-breaks
            if (doc.category in REFERENCE_CATEGORIES) {
                score += 2
            }

            val matchedHeadings = doc.headings.filter { heading ->
                val hLower = heading.lowercase()
                hLower.contains(normalizedQuery) || tokens.any { hLower.contains(it) }
            }.take(5)

            val snippet = buildSnippet(doc.content, normalizedQuery, tokens)

            McpDocSearchHitDto(
                slug = doc.slug,
                title = doc.title,
                description = doc.description,
                category = doc.category,
                score = score,
                matchedHeadings = matchedHeadings,
                snippet = snippet,
            )
        }.sortedWith(compareByDescending<McpDocSearchHitDto> { it.score }.thenBy { it.slug })

        return McpDocsSearchResultDto(
            query = trimmedQuery,
            totalMatches = scored.size,
            hits = scored.take(clampedLimit),
        )
    }

    fun readDoc(slug: String, section: String? = null): McpDocReadResultDto {
        val normalizedSlug = normalizeSlug(slug)
        val doc = bySlug[normalizedSlug]
            ?: throw IllegalArgumentException(
                "Documentation page '$slug' not found. Call clapi_docs(action=\"list\") or read clapi://docs to see available slugs."
            )

        val trimmedSection = section?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmedSection == null) {
            return McpDocReadResultDto(
                slug = doc.slug,
                title = doc.title,
                description = doc.description,
                category = doc.category,
                section = null,
                headings = doc.headings,
                content = doc.content,
                charCount = doc.content.length,
            )
        }

        val extracted = extractSection(doc.content, trimmedSection)
            ?: throw IllegalArgumentException(
                "Section '$trimmedSection' not found in '${doc.slug}'. Available headings: ${doc.headings.joinToString(", ") { "\"$it\"" }}"
            )

        return McpDocReadResultDto(
            slug = doc.slug,
            title = doc.title,
            description = doc.description,
            category = doc.category,
            section = extracted.first,
            headings = doc.headings,
            content = extracted.second,
            charCount = extracted.second.length,
        )
    }

    fun readDocMarkdown(slug: String): String = readDoc(slug, section = null).content

    private fun McpDocEntry.toSummary(): McpDocSummaryDto = McpDocSummaryDto(
        slug = slug,
        title = title,
        description = description,
        category = category,
        headings = headings,
        charCount = content.length,
    )

    companion object {
        const val RESOURCE_PATH = "/clapi-docs-index.json"

        val default: McpDocsRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            McpDocsRepository()
        }

        private val REFERENCE_CATEGORIES = setOf(
            "automation/scripting",
            "automation/mock-servers",
            "organization/environments",
        )

        private val json = Json {
            ignoreUnknownKeys = true
        }

        private val TOKEN_SPLIT_REGEX = Regex("""[\s,;:/\\()\[\]{}"'?!]+""")

        fun loadBundledEntries(): List<McpDocEntry> {
            val stream = McpDocsRepository::class.java.getResourceAsStream(RESOURCE_PATH)
                ?: return emptyList()
            val rawJson = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return json.decodeFromString(ListSerializer(McpDocEntry.serializer()), rawJson)
        }

        internal fun normalizeSlug(raw: String): String = raw
            .trim()
            .removePrefix("clapi://docs/")
            .trimStart('/')
            .trimEnd('/')
            .removeSuffix(".md")
            .removeSuffix("/index")
            .lowercase()

        private fun tokenize(normalizedQuery: String): List<String> = normalizedQuery
            .split(TOKEN_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()

        private fun countOccurrences(haystack: String, needle: String, maxCount: Int): Int {
            var count = 0
            var index = 0
            while (count < maxCount) {
                val found = haystack.indexOf(needle, startIndex = index)
                if (found < 0) break
                count++
                index = found + needle.length
            }
            return count
        }

        private fun buildSnippet(content: String, normalizedQuery: String, tokens: List<String>): String {
            val lower = content.lowercase()
            val matchPos = lower.indexOf(normalizedQuery).takeIf { it >= 0 }
                ?: tokens.firstNotNullOfOrNull { t -> lower.indexOf(t).takeIf { it >= 0 } }
                ?: 0

            val windowRadius = 110
            val start = (matchPos - windowRadius).coerceAtLeast(0)
            val end = (matchPos + normalizedQuery.length + windowRadius).coerceAtMost(content.length)
            val slice = content.substring(start, end)
                .replace(Regex("""\s+"""), " ")
                .trim()

            return buildString {
                if (start > 0) append("...")
                append(slice)
                if (end < content.length) append("...")
            }
        }

        /**
         * Extracts a markdown section starting at the best matching `##`/`###`/`####` heading
         * and ending right before the next heading of equal or higher level (outside fenced code blocks).
         */
        internal fun extractSection(markdown: String, querySection: String): Pair<String, String>? {
            val lines = markdown.lines()
            val normalizedTarget = normalizeHeadingForMatch(querySection)
            if (normalizedTarget.isEmpty()) return null

            data class HeadingMatch(val lineIndex: Int, val level: Int, val text: String)

            val allHeadings = mutableListOf<HeadingMatch>()
            var inFence = false
            lines.forEachIndexed { idx, line ->
                val trimmed = line.trimStart()
                if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                    inFence = !inFence
                    return@forEachIndexed
                }
                if (!inFence && trimmed.startsWith("##")) {
                    val level = trimmed.takeWhile { it == '#' }.length
                    if (level in 2..6 && trimmed.length > level && trimmed[level] == ' ') {
                        allHeadings.add(
                            HeadingMatch(
                                lineIndex = idx,
                                level = level,
                                text = trimmed.substring(level).trim(),
                            )
                        )
                    }
                }
            }

            val matched = allHeadings.firstOrNull { normalizeHeadingForMatch(it.text) == normalizedTarget }
                ?: allHeadings.firstOrNull { normalizeHeadingForMatch(it.text).contains(normalizedTarget) }
                ?: return null

            val endLineExclusive = allHeadings
                .firstOrNull { it.lineIndex > matched.lineIndex && it.level <= matched.level }
                ?.lineIndex
                ?: lines.size

            val body = lines.subList(matched.lineIndex, endLineExclusive)
                .joinToString("\n")
                .trim()

            return matched.text to body
        }

        private fun normalizeHeadingForMatch(heading: String): String = heading
            .replace("`", "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase()
    }
}
