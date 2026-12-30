package de.maass.nasmixes.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class GenreNormalizerTest {
    private fun n(s: String?) = GenreNormalizer.normalize(s)

    @Test fun `blank becomes unknown`() {
        assertEquals(listOf(GenreNormalizer.UNKNOWN), n(null))
        assertEquals(listOf(GenreNormalizer.UNKNOWN), n("  "))
    }

    @Test fun `id3v1 codes`() {
        assertEquals(listOf("Rock"), n("(17)"))
        assertEquals(listOf("Rock"), n("17"))
        assertEquals(listOf("Rock", "Pop"), n("(17)(13)"))
        assertEquals(listOf("Rock", "Hard Rock"), n("(17)Hard Rock"))
    }

    @Test fun `case and aliases`() {
        assertEquals(listOf("Rock"), n("rock"))
        assertEquals(listOf("Hip-Hop"), n("hip hop"))
        assertEquals(listOf("Drum & Bass"), n("Drum and Bass"))
        assertEquals(listOf("Indie Pop"), n("indie pop"))
        assertEquals(listOf("EDM"), n("EDM"))
    }

    @Test fun `multi values`() {
        assertEquals(listOf("Rock", "Pop"), n("Rock; Pop"))
        assertEquals(listOf("Jazz", "Soul"), n("Jazz/Soul"))
        assertEquals(listOf("Electronic", "Ambient"), n("Electronic\u0000Ambient"))
        assertEquals(listOf("Rock"), n("Rock;rock"))
    }

    @Test fun `protected names are not split`() {
        assertEquals(listOf("Drum & Bass"), n("Drum & Bass"))
        assertEquals(listOf("R&B", "Soul"), n("R&B/Soul"))
        assertEquals(listOf("Pop/Funk"), n("pop/funk"))
    }
}
