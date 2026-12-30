package de.maass.nasmixes.domain

/**
 * Turns raw ID3 genre strings into clean, canonical genre names.
 *
 * Handles ID3v1 numeric codes ("(17)", "17", "(17)Rock"), ID3v2.4 multi-values
 * (NUL separated) and common separators (";", "/", ",", "|").
 */
object GenreNormalizer {

    const val UNKNOWN = "Unbekannt"

    private val ID3V1 = listOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop", "Jazz",
        "Metal", "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno",
        "Industrial", "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack", "Euro-Techno",
        "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance", "Classical", "Instrumental",
        "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise", "Alternative Rock", "Bass", "Soul",
        "Punk", "Space", "Meditative", "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic",
        "Darkwave", "Techno-Industrial", "Electronic", "Pop-Folk", "Eurodance", "Dream",
        "Southern Rock", "Comedy", "Cult", "Gangsta", "Top 40", "Christian Rap", "Pop/Funk", "Jungle",
        "Native American", "Cabaret", "New Wave", "Psychedelic", "Rave", "Showtunes", "Trailer",
        "Lo-Fi", "Tribal", "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll",
        "Hard Rock", "Folk", "Folk-Rock", "National Folk", "Swing", "Fast Fusion", "Bebop", "Latin",
        "Revival", "Celtic", "Bluegrass", "Avantgarde", "Gothic Rock", "Progressive Rock",
        "Psychedelic Rock", "Symphonic Rock", "Slow Rock", "Big Band", "Chorus", "Easy Listening",
        "Acoustic", "Humour", "Speech", "Chanson", "Opera", "Chamber Music", "Sonata", "Symphony",
        "Booty Bass", "Primus", "Porn Groove", "Satire", "Slow Jam", "Club", "Tango", "Samba",
        "Folklore", "Ballad", "Power Ballad", "Rhythmic Soul", "Freestyle", "Duet", "Punk Rock",
        "Drum Solo", "A Cappella", "Euro-House", "Dance Hall", "Goa", "Drum & Bass", "Club-House",
        "Hardcore", "Terror", "Indie", "BritPop", "Negerpunk", "Polsk Punk", "Beat",
        "Christian Gangsta Rap", "Heavy Metal", "Black Metal", "Crossover", "Contemporary Christian",
        "Christian Rock", "Merengue", "Salsa", "Thrash Metal", "Anime", "JPop", "Synthpop",
    )

    /** Genres containing a separator character that must not be split. */
    private val PROTECTED = listOf("Pop/Funk", "Rock & Roll", "Drum & Bass", "Jazz+Funk", "R&B")

    private val canonicalByKey: Map<String, String> =
        ID3V1.associateBy { key(it) } + mapOf(
            key("Hip Hop") to "Hip-Hop",
            key("HipHop") to "Hip-Hop",
            key("RnB") to "R&B",
            key("Rhythm and Blues") to "R&B",
            key("Drum and Bass") to "Drum & Bass",
            key("DnB") to "Drum & Bass",
            key("Electronica") to "Electronic",
            key("Electro") to "Electronic",
            key("Rock and Roll") to "Rock & Roll",
            key("Rock n Roll") to "Rock & Roll",
            key("Soundtracks") to "Soundtrack",
            key("Klassik") to "Classical",
        )

    private val codeOnly = Regex("""^\(?(\d{1,3})\)?$""")
    private val leadingCodes = Regex("""^((?:\(\d{1,3}\))+)(.*)$""")
    private val separators = Regex("""\s*[;,|/\u0000]\s*""")

    private fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() || it == '&' || it == '+' }

    fun normalize(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return listOf(UNKNOWN)
        var text = raw.trim()

        val parts = mutableListOf<String>()

        // "(17)(13)Rock" -> codes + optional refinement text
        leadingCodes.matchEntire(text)?.let { m ->
            Regex("""\d{1,3}""").findAll(m.groupValues[1]).forEach { code ->
                ID3V1.getOrNull(code.value.toInt())?.let(parts::add)
            }
            text = m.groupValues[2].trim()
        }

        if (text.isNotEmpty()) {
            splitProtected(text).forEach { piece ->
                val p = piece.trim()
                if (p.isEmpty()) return@forEach
                val code = codeOnly.matchEntire(p)
                if (code != null) {
                    ID3V1.getOrNull(code.groupValues[1].toInt())?.let(parts::add)
                } else {
                    parts += canonicalByKey[key(p)] ?: titleCase(p)
                }
            }
        }

        val result = parts.filter { it.isNotBlank() }.distinctBy { key(it) }
        return result.ifEmpty { listOf(UNKNOWN) }
    }

    private fun splitProtected(text: String): List<String> {
        var masked = text
        val restore = mutableMapOf<String, String>()
        PROTECTED.forEachIndexed { i, g ->
            val idx = masked.indexOf(g, ignoreCase = true)
            if (idx >= 0) {
                val token = "\uE000$i\uE000"
                masked = masked.replaceRange(idx, idx + g.length, token)
                restore[token] = g
            }
        }
        return masked.split(separators).map { part ->
            restore.entries.fold(part) { acc, (token, g) -> acc.replace(token, g) }
        }
    }

    private fun titleCase(s: String): String {
        // Keep mixed/upper case words (e.g. "EDM", "UK Garage") as they are.
        if (s.any { it.isUpperCase() } && s.any { it.isLowerCase() }) return s
        if (s.length <= 3 && s.all { it.isUpperCase() || !it.isLetter() }) return s
        return s.lowercase().split(' ').joinToString(" ") { w ->
            w.replaceFirstChar { it.titlecase() }
        }
    }
}
