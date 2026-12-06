import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
}

@CacheableTask
abstract class GenerateMcpDocsIndexTask : DefaultTask() {

    @get:InputFiles
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val markdownFiles: ConfigurableFileCollection

    @get:Internal
    abstract val docsRootPath: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val docsRoot = File(docsRootPath.get())
        val excludedSlugs = setOf(
            "index",
            "quickstart/installation",
            "settings/shortcuts",
            "settings/import-export/import",
            "protocols/http/response-viewer",
            "protocols/websocket/message-log",
            "protocols/mcp/activity-log",
            "organization/collaboration/git-operations",
        )
        val excludedPrefixes = listOf(
            "settings/about/",
        )

        val frontmatterRegex = Regex("""\A---\r?\n([\s\S]*?)\r?\n---\r?\n*""")
        val badgesRegex = Regex("""<p\s+class="badges"[^>]*>[\s\S]*?</p>\s*""")
        val vueSelfClosingRegex = Regex("""<(?:ThemedScreenshot|InstallCommand)\b[\s\S]*?/>\s*""")
        val codeVPreRegex = Regex("""<code\s+v-pre>([^<]*?)</code>""")
        val multiBlankLinesRegex = Regex("""\n{3,}""")

        data class DocRecord(
            val slug: String,
            val title: String,
            val description: String,
            val category: String,
            val headings: List<String>,
            val content: String,
        )

        val records = markdownFiles.files
            .filter { it.isFile && it.extension.equals("md", ignoreCase = true) }
            .mapNotNull { file ->
                val relPath = file.relativeTo(docsRoot).invariantSeparatorsPath
                val slug = relPath
                    .removeSuffix(".md")
                    .removeSuffix("/index")

                if (slug in excludedSlugs || excludedPrefixes.any { slug.startsWith(it) }) {
                    return@mapNotNull null
                }

                val raw = file.readText(Charsets.UTF_8).replace("\r\n", "\n")
                val fmMatch = frontmatterRegex.find(raw)
                val frontmatter = fmMatch?.groupValues?.get(1).orEmpty()
                val fmTitle = extractYamlScalar(frontmatter, "title")
                val fmDescription = extractYamlScalar(frontmatter, "description")

                val withoutFrontmatter = if (fmMatch != null) raw.substring(fmMatch.range.last + 1) else raw
                var cleaned = withoutFrontmatter
                    .replace(badgesRegex, "")
                    .replace(vueSelfClosingRegex, "")
                while (codeVPreRegex.containsMatchIn(cleaned)) {
                    cleaned = cleaned.replace(codeVPreRegex) { match ->
                        val inner = match.groupValues[1].trim('`')
                        "`$inner`"
                    }
                }
                cleaned = cleaned
                    .replace(multiBlankLinesRegex, "\n\n")
                    .trim()

                if (cleaned.isEmpty()) {
                    return@mapNotNull null
                }

                val extractedTitle = extractH1Title(cleaned)
                val title = extractedTitle ?: fmTitle ?: slug
                val description = fmDescription ?: extractFirstParagraph(cleaned)
                val headings = extractSubHeadings(cleaned)
                val category = deriveCategory(slug)

                DocRecord(
                    slug = slug,
                    title = title,
                    description = description,
                    category = category,
                    headings = headings,
                    content = cleaned,
                )
            }
            .sortedBy { it.slug }

        val outFile = outputDir.get().file("clapi-docs-index.json").asFile
        outFile.parentFile.mkdirs()
        val jsonOutput = buildString {
            append("[\n")
            records.forEachIndexed { idx, rec ->
                if (idx > 0) append(",\n")
                append("  {")
                append("\"slug\":").append(jsonString(rec.slug)).append(',')
                append("\"title\":").append(jsonString(rec.title)).append(',')
                append("\"description\":").append(jsonString(rec.description)).append(',')
                append("\"category\":").append(jsonString(rec.category)).append(',')
                append("\"headings\":[")
                rec.headings.forEachIndexed { hIdx, h ->
                    if (hIdx > 0) append(',')
                    append(jsonString(h))
                }
                append("],")
                append("\"content\":").append(jsonString(rec.content))
                append('}')
            }
            append("\n]\n")
        }
        outFile.writeText(jsonOutput, Charsets.UTF_8)
    }

    private fun extractYamlScalar(frontmatter: String, key: String): String? {
        val line = frontmatter.lineSequence()
            .firstOrNull { it.trimStart().startsWith("$key:") }
            ?: return null
        val rawValue = line.substringAfter(':').trim()
        if (rawValue.isEmpty()) return null
        return rawValue
            .removeSurrounding("\"")
            .removeSurrounding("'")
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private fun extractH1Title(markdown: String): String? {
        var inFence = false
        for (line in markdown.lineSequence()) {
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inFence = !inFence
                continue
            }
            if (!inFence && trimmed.startsWith("# ") && !trimmed.startsWith("##")) {
                return trimmed.removePrefix("# ").trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private fun extractSubHeadings(markdown: String): List<String> {
        val result = mutableListOf<String>()
        var inFence = false
        for (line in markdown.lineSequence()) {
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inFence = !inFence
                continue
            }
            if (!inFence && (trimmed.startsWith("## ") || trimmed.startsWith("### "))) {
                val heading = trimmed.trimStart('#').trim()
                if (heading.isNotEmpty()) {
                    result.add(heading)
                }
            }
        }
        return result
    }

    private fun extractFirstParagraph(markdown: String): String {
        var inFence = false
        for (line in markdown.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inFence = !inFence
                continue
            }
            if (inFence || trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(">") || trimmed.startsWith("|")) {
                continue
            }
            return trimmed.take(200)
        }
        return ""
    }

    private fun deriveCategory(slug: String): String {
        val parts = slug.split('/')
        return when {
            parts.size >= 3 -> "${parts[0]}/${parts[1]}"
            parts.size == 2 && parts[0] == "automation" && parts[1] in setOf("api-reference", "engine-architecture", "pre-request", "post-response-tests") ->
                "automation/scripting"
            parts.size == 2 && parts[0] in setOf("quickstart", "settings") -> parts[0]
            parts.size == 2 -> "${parts[0]}/${parts[1]}"
            else -> parts.firstOrNull().orEmpty()
        }
    }

    private fun jsonString(value: String): String = buildString(value.length + 2) {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch < ' ') {
                    append("\\u%04x".format(ch.code))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }
}

val generateMcpDocsIndex = tasks.register<GenerateMcpDocsIndexTask>("generateMcpDocsIndex") {
    val docsDir = rootProject.layout.projectDirectory.dir("docs")
    docsRootPath.set(docsDir.asFile.absolutePath)
    markdownFiles.from(
        rootProject.fileTree(docsDir) {
            include("**/*.md")
            exclude("node_modules/**", ".vitepress/**")
        }
    )
    outputDir.set(layout.buildDirectory.dir("generated/mcp-docs"))
}

kotlin {
    jvm("desktop")

    sourceSets {
        commonMain {
            resources.srcDir(generateMcpDocsIndex.flatMap { it.outputDir })
            dependencies {
                api(project(":core-model"))
                implementation(project(":core-network"))
                implementation(project(":core-storage"))
                implementation(project(":core-scripting"))
                implementation(project(":mock-server"))
                implementation(libs.coroutines.core)
                implementation(libs.kotlin.logging)
                implementation(libs.serialization.json)
                implementation(libs.kotlinx.datetime)
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.server.core)
                implementation(libs.ktor.server.netty)
                implementation(libs.ktor.server.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
            }
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.coroutines.test)
            implementation(libs.ktor.server.test.host)
            implementation(libs.ktor.client.mock)
        }
    }
}
