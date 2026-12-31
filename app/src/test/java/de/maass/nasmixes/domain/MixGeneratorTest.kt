package de.maass.nasmixes.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MixGeneratorTest {

    private fun pool(size: Int, artists: Int, seed: Int = 1): List<MixCandidate> {
        val r = Random(seed)
        return (0 until size).map {
            MixCandidate(
                id = "t$it",
                artist = "Artist ${it % artists}",
                durationMs = (120_000L..420_000L).random(r),
            )
        }
    }

    @Test fun `duration lands in the one hour window`() {
        repeat(200) { seed ->
            val g = MixGenerator(Random(seed))
            val mix = g.generate(pool(300, 60, seed))
            val total = mix.sumOf { it.durationMs }
            assertTrue("seed $seed total $total", total in 57 * 60_000L..63 * 60_000L)
        }
    }

    @Test fun `max two tracks per artist and no repeats back to back`() {
        repeat(100) { seed ->
            val mix = MixGenerator(Random(seed)).generate(pool(300, 40, seed))
            mix.groupingBy { it.artist }.eachCount().values.forEach { assertTrue(it <= 2) }
            mix.zipWithNext().forEach { (a, b) -> assertTrue(a.artist != b.artist) }
            assertEquals(mix.size, mix.map { it.id }.toSet().size)
        }
    }

    @Test fun `small pool returns everything`() {
        val small = pool(5, 5)
        val mix = MixGenerator(Random(3)).generate(small)
        assertEquals(small.map { it.id }.toSet(), mix.map { it.id }.toSet())
    }

    @Test fun `few artists still fills the hour`() {
        val mix = MixGenerator(Random(7)).generate(pool(200, 3))
        val total = mix.sumOf { it.durationMs }
        assertTrue(total in 57 * 60_000L..63 * 60_000L)
    }

    @Test fun `recently used tracks are picked less often`() {
        val base = pool(200, 100)
        val tired = base.take(100).map { it.copy(recentUses = 3) }.map { it.id }.toSet()
        val candidates = base.map { if (it.id in tired) it.copy(recentUses = 3) else it }
        var tiredPicks = 0; var freshPicks = 0
        repeat(100) { seed ->
            MixGenerator(Random(seed)).generate(candidates).forEach {
                if (it.id in tired) tiredPicks++ else freshPicks++
            }
        }
        assertTrue("tired=$tiredPicks fresh=$freshPicks", freshPicks > tiredPicks * 2)
    }

    @Test fun `ignores too short and too long tracks`() {
        val c = listOf(
            MixCandidate("a", "x", 10_000),
            MixCandidate("b", "y", 20 * 60_000L),
            MixCandidate("c", "z", 200_000),
        )
        assertEquals(listOf("c"), MixGenerator(Random(1)).generate(c).map { it.id })
    }

    @Test fun `balanced groups share the mix instead of the biggest dominating`() {
        repeat(50) { seed ->
            val r = Random(seed)
            // 400 Dance tracks, 25 Rock tracks, 25 Jazz tracks
            fun tracks(prefix: String, n: Int, artists: Int) = (0 until n).map {
                MixCandidate("$prefix$it", "$prefix Artist ${it % artists}", (180_000L..300_000L).random(r))
            }
            val dance = tracks("dance", 400, 80); val rock = tracks("rock", 25, 10); val jazz = tracks("jazz", 25, 10)
            val pool = dance + rock + jazz
            val groups = listOf(dance, rock, jazz).map { g -> g.map { it.id }.toSet() }
            val mix = MixGenerator(Random(seed)).generateBalanced(pool, groups)
            val time = mix.groupBy { it.id.takeWhile(Char::isLetter) }.mapValues { (_, v) -> v.sumOf { it.durationMs } }
            val total = mix.sumOf { it.durationMs }
            assertTrue("seed $seed total $total", total in 57 * 60_000L..63 * 60_000L)
            listOf("dance", "rock", "jazz").forEach { g ->
                val share = (time[g] ?: 0L).toDouble() / total
                assertTrue("seed $seed $g share $share", share in 0.2..0.47)
            }
        }
    }
}
