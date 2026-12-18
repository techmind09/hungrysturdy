import com.lagradost.cloudstream3.TvType

// MovieFox plugin metadata (Cloudstream 3 DSL)
// Maintains compatibility with existing providers while keeping catalog filters standard.
version = 30

// Tracked upstream/source notes for maintainers (keep out of UI description)
val sourceNotes = listOf(
    "NetNaija-box & Eclipsia legacy CS3 resource packs",
    "Multi-audio Hindi/English catalog & fallback extractors"
)

cloudstream {
    // Keep UI copy concise; detailed source notes live in comments/sourceNotes above
    description = "MovieFox - Curated Indian Hindi & English movies, web series, and multi-audio streams"
    authors = listOf("hungrysturdy")

    // Set false for standalone builds; keep provider resource mappings in sync if re-enabling legacy packs.
    requiresResources = false

    // 0 = Down, 1 = Ok, 2 = Slow, 3 = BetaOnly
    status = 1

    // Enum-backed TvType names prevent typos during Gradle/Kotlin compilation
    tvTypes = listOf(
        TvType.Movie.name,
        TvType.TvSeries.name,
        TvType.AsianDrama.name,
        TvType.Anime.name
    )

    // Primary catalog language code (ISO 639-1)
    language = "hi"

    // Optional build-time toggles (uncomment if your plugin DSL supports them)
    // isEnable = true
    // crossplatform = false

    iconUrl = "https://raw.githubusercontent.com/techmind09/hungrysturdy/refs/heads/main/246481509.png"
}

