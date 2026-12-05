package io.github.makeforge.clapi.core.network

import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.random.Random

/**
 * Pure-Kotlin, zero-dependency Faker dynamic variables usable across both
 * regular Clapi requests and HTTP Mock Server templates.
 */
object FakerDynamicVariables {

    private val firstNames = listOf(
        "Ada", "Alan", "Grace", "Linus", "Margaret", "Ken", "Barbara", "Donald",
        "Hedy", "Nikola", "Katherine", "Tim", "Radia", "Dennis", "Brian", "Frances",
        "Elena", "Marcus", "Sofia", "Liam", "Maya", "Noah", "Chloe", "Oliver",
    )

    private val lastNames = listOf(
        "Lovelace", "Turing", "Hopper", "Torvalds", "Hamilton", "Thompson", "Liskov", "Knuth",
        "Lamarr", "Tesla", "Johnson", "Berners", "Perlman", "Ritchie", "Kernighan", "Allen",
        "Vance", "Sterling", "Patel", "Nakamura", "Silva", "Kowalski", "Lindqvist", "Moreau",
    )

    private val emailDomains = listOf(
        "example.com", "example.org", "example.net", "mail.example.com", "test.example.org",
    )

    private val cities = listOf(
        "Zurich", "Berlin", "Tokyo", "Austin", "London", "Toronto", "Stockholm",
        "Amsterdam", "Sydney", "Singapore", "Seattle", "Munich", "Lisbon", "Dublin",
    )

    private val countries = listOf(
        "Switzerland", "Germany", "Japan", "United States", "United Kingdom", "Canada",
        "Sweden", "Netherlands", "Australia", "Singapore", "Portugal", "Ireland", "France", "Norway",
    )

    private val companyPrefixes = listOf(
        "Acme", "Northstar", "Cobalt", "Apex", "Nimbus", "Vertex", "Helios", "Atlas",
        "Quantum", "Solstice", "Meridian", "Forge", "Vanguard", "Horizon",
    )

    private val companySuffixes = listOf(
        "Labs", "Systems", "Technologies", "Solutions", "Cloud", "Dynamics", "Corp", "Software",
    )

    private val jobTitles = listOf(
        "Staff Software Engineer", "Product Manager", "Site Reliability Engineer",
        "Platform Architect", "Security Analyst", "QA Automation Lead",
        "Data Engineer", "Frontend Developer", "Backend Developer", "Engineering Manager",
    )

    private val colors = listOf(
        "red", "blue", "green", "amber", "teal", "indigo", "crimson", "emerald",
        "violet", "coral", "slate", "cyan", "gold", "magenta",
    )

    private val loremWords = listOf(
        "lorem", "ipsum", "dolor", "sit", "amet", "consectetur", "adipiscing", "elit",
        "tempor", "incididunt", "labore", "dolore", "magna", "aliqua", "enim", "minim",
        "veniam", "nostrud", "exercitation", "ullamco", "laboris", "aliquip", "commodo", "consequat",
    )

    private fun simpleToken(
        tokenName: String,
        desc: String,
        sample: String,
        generator: () -> String,
    ): DynamicVariable = object : DynamicVariable {
        override val name: String = "\$$tokenName"
        override val description: String = desc
        override val example: String = sample
        override fun matches(token: String): Boolean =
            token.removePrefix("$").equals(tokenName, ignoreCase = true)
        override fun resolve(token: String): String = generator()
    }

    val all: List<DynamicVariable> = listOf(
        simpleToken("randomBoolean", "Random boolean (true or false)", "true") {
            Random.nextBoolean().toString()
        },
        simpleToken("randomFirstName", "Random first name", "Ada") {
            firstNames.random()
        },
        simpleToken("randomLastName", "Random last name", "Lovelace") {
            lastNames.random()
        },
        simpleToken("randomFullName", "Random full name", "Ada Lovelace") {
            "${firstNames.random()} ${lastNames.random()}"
        },
        simpleToken("randomEmail", "Random example email address", "ada.lovelace42@example.com") {
            val f = firstNames.random().lowercase()
            val l = lastNames.random().lowercase()
            val num = Random.nextInt(10, 999)
            "$f.$l$num@${emailDomains.random()}"
        },
        simpleToken("randomUserName", "Random username", "ada_lovelace42") {
            val f = firstNames.random().lowercase()
            val l = lastNames.random().lowercase()
            "${f}_${l}${Random.nextInt(10, 999)}"
        },
        simpleToken("randomPrice", "Random decimal price (1.00..999.99)", "49.99") {
            val cents = Random.nextInt(100, 99_999)
            val whole = cents / 100
            val frac = (cents % 100).toString().padStart(2, '0')
            "$whole.$frac"
        },
        simpleToken("randomRecentDate", "Random ISO-8601 timestamp within the past 7 days", "2026-12-03T10:15:00Z") {
            val offsetMs = Random.nextLong(1_000L, 7L * 24L * 3600L * 1000L)
            Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds() - offsetMs).toString()
        },
        simpleToken("randomDatePast", "Random ISO-8601 timestamp within the past year", "2026-04-12T08:00:00Z") {
            val offsetMs = Random.nextLong(24L * 3600L * 1000L, 365L * 24L * 3600L * 1000L)
            Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds() - offsetMs).toString()
        },
        simpleToken("randomDateFuture", "Random ISO-8601 timestamp within the next year", "2027-06-15T14:30:00Z") {
            val offsetMs = Random.nextLong(24L * 3600L * 1000L, 365L * 24L * 3600L * 1000L)
            Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds() + offsetMs).toString()
        },
        simpleToken("randomCity", "Random city name", "Zurich") {
            cities.random()
        },
        simpleToken("randomCountry", "Random country name", "Switzerland") {
            countries.random()
        },
        simpleToken("randomCompanyName", "Random company name", "Acme Labs") {
            "${companyPrefixes.random()} ${companySuffixes.random()}"
        },
        simpleToken("randomJobTitle", "Random job title", "Staff Software Engineer") {
            jobTitles.random()
        },
        simpleToken("randomPhoneNumber", "Random phone number", "+1-555-234-5678") {
            val mid = Random.nextInt(100, 999)
            val end = Random.nextInt(1000, 9999)
            "+1-555-$mid-$end"
        },
        simpleToken("randomColor", "Random CSS color name", "teal") {
            colors.random()
        },
        simpleToken("randomHexColor", "Random hex color code", "#3A7BD5") {
            val rgb = Random.nextInt(0, 0x1000000)
            "#" + rgb.toString(16).uppercase().padStart(6, '0')
        },
        simpleToken("randomUrl", "Random example HTTPS URL", "https://api.example.com/resource/42") {
            "https://${companyPrefixes.random().lowercase()}.${emailDomains.random()}/${loremWords.random()}/${Random.nextInt(1, 999)}"
        },
        simpleToken("randomIP", "Random IPv4 address (RFC 5737 / private range)", "192.0.2.42") {
            "192.0.2.${Random.nextInt(1, 255)}"
        },
        simpleToken("randomLoremWord", "Random lorem ipsum word", "ipsum") {
            loremWords.random()
        },
        simpleToken("randomLoremSentence", "Random lorem ipsum sentence", "Lorem ipsum dolor sit amet.") {
            val count = Random.nextInt(6, 12)
            val words = List(count) { loremWords.random() }
            words.first().replaceFirstChar { it.uppercase() } + " " + words.drop(1).joinToString(" ") + "."
        },
    )
}
