package de.maass.nasmixes.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MixPlanTest {
    private val h = MixAllocation.MIX_MS
    private val stats = listOf("Dance" to 40 * h, "Hip-Hop" to 10 * h, "Rock" to 5 * h, "Jazz" to 3 * h, "Pop" to 2 * h)

    @Test
    fun `genre without own mix gets none, others share the budget`() {
        val p = MixPlan.of(stats, setOf("Dance", "Hip-Hop", "Rock"), noOwnMix = setOf("Hip-Hop"), mixCount = 8, combinedMix = true)
        assertEquals(0, p.ownMixes["Hip-Hop"])
        assertEquals(8, p.ownMixes.values.sum())
        assertTrue(p.ownMixes.getValue("Dance") > p.ownMixes.getValue("Rock"))
        assertTrue("Hip-Hop" in p.genres) // still part of "Dein Mix"
        assertTrue(p.combined)
    }

    @Test
    fun `no own mixes at all still creates Dein Mix`() {
        val p = MixPlan.of(stats, setOf("Dance", "Rock"), noOwnMix = setOf("Dance", "Rock"), mixCount = 8, combinedMix = false)
        assertEquals(0, p.ownMixes.values.sum())
        assertTrue(p.combined)
    }

    @Test
    fun `without selection the four biggest genres are used, unknown excluded`() {
        val withUnknown = listOf(GenreNormalizer.UNKNOWN to 99 * h) + stats
        val p = MixPlan.of(withUnknown, emptySet(), emptySet(), mixCount = 4, combinedMix = true)
        assertEquals(listOf("Dance", "Hip-Hop", "Rock", "Jazz"), p.genres)
    }

    @Test
    fun `single genre with own mix makes no Dein Mix`() {
        val p = MixPlan.of(stats, setOf("Rock"), emptySet(), mixCount = 8, combinedMix = true)
        assertEquals(mapOf("Rock" to 5), p.ownMixes)
        assertFalse(p.combined)
    }
}
