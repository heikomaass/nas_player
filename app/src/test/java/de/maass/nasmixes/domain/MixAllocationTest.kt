package de.maass.nasmixes.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class MixAllocationTest {
    private val h = MixAllocation.MIX_MS

    @Test
    fun `big genre gets more mixes than small one`() {
        val r = MixAllocation.allocate(mapOf("Dance" to 40 * h, "Rock" to 5 * h), budget = 8)
        assertEquals(mapOf("Dance" to 7, "Rock" to 1), r)
    }

    @Test
    fun `proportional for similar sizes`() {
        val r = MixAllocation.allocate(mapOf("Dance" to 30 * h, "Rock" to 15 * h, "Jazz" to 15 * h), budget = 8)
        assertEquals(4, r["Dance"])
        assertEquals(2, r["Rock"])
        assertEquals(2, r["Jazz"])
    }

    @Test
    fun `every genre gets one mix even over budget`() {
        val r = MixAllocation.allocate(mapOf("A" to h, "B" to h, "C" to h), budget = 2)
        assertEquals(mapOf("A" to 1, "B" to 1, "C" to 1), r)
    }

    @Test
    fun `no more mixes than hours of music`() {
        val r = MixAllocation.allocate(mapOf("Dance" to 3 * h + 10, "Rock" to 30 * 60_000L), budget = 12)
        assertEquals(mapOf("Dance" to 3, "Rock" to 1), r)
    }

    @Test
    fun `genres without music are skipped`() {
        val r = MixAllocation.allocate(mapOf("Dance" to 5 * h, "Leer" to 0L), budget = 4)
        assertEquals(mapOf("Dance" to 4), r)
    }

    @Test
    fun `total respects budget`() {
        val r = MixAllocation.allocate(mapOf("A" to 50 * h, "B" to 20 * h, "C" to 9 * h, "D" to 2 * h), budget = 8)
        assertEquals(8, r.values.sum())
        assertEquals(true, r.getValue("A") > r.getValue("B"))
        assertEquals(true, r.getValue("B") >= r.getValue("C"))
    }
}
