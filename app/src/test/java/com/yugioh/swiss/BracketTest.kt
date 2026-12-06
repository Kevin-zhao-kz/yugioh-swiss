package com.yugioh.swiss

import org.junit.Assert.*
import org.junit.Test

class BracketTest {
    private fun players(names: List<String>) = names.map { Player(name = it) }

    private fun round1Tournament(): Tournament {
        // 8 players, one Swiss round with 4 matches (tables 1-4), none played.
        val ps = players((1..8).map { "P$it" })
        val matches = (0 until 4).map { i ->
            Match(table = i + 1, p1Id = ps[i * 2].id, p2Id = ps[i * 2 + 1].id)
        }
        return Tournament(name = "T", date = "2026-12-05", totalRounds = 3,
            players = ps, rounds = listOf(Round(1, matches)))
    }

    // ---- v1.5 bug: scores must accumulate across taps ----

    @Test
    fun sequentialResultsOnFreshStateKeepBothScores() {
        // This is the fixed flow: each tap applies to the FRESH tournament
        // (the result of the previous tap), as Store now re-fetches it.
        val t = round1Tournament()
        val m1 = t.rounds[0].matches[0]
        val m2 = t.rounds[0].matches[1]
        val t1 = withResult(t, 1, m1.id, 2, 0)
        val t2 = withResult(t1, 1, m2.id, 2, 1)
        val done = t2.rounds[0].matches
        assertEquals(2 to 0, done[0].p1Games to done[0].p2Games)
        assertEquals(2 to 1, done[1].p1Games to done[1].p2Games)
        assertTrue(done[0].played)
        assertTrue(done[1].played)
    }

    @Test
    fun staleBaseApplicationLosesTheFirstScore() {
        // Documents the v1.4 bug: applying the second tap to the SAME stale
        // base `t` (as the v1.4 handlers did) drops the first score.
        val t = round1Tournament()
        val m1 = t.rounds[0].matches[0]
        val m2 = t.rounds[0].matches[1]
        withResult(t, 1, m1.id, 2, 0) // first tap's result, discarded by the bug
        val staleSecond = withResult(t, 1, m2.id, 2, 1)
        assertFalse("stale base must not keep the first score", staleSecond.rounds[0].matches[0].played)
        assertTrue(staleSecond.rounds[0].matches[1].played)
    }

    @Test
    fun allScoresEnteredUnblocksNextRound() {
        var t = round1Tournament()
        for (m in t.rounds[0].matches) {
            t = withResult(t, 1, m.id, 2, 0)
        }
        val last = t.rounds.last()
        assertTrue(last.matches.all { it.played })
        assertTrue(t.rounds.size < t.totalRounds)
    }

    // ---- v1.6: last Swiss result flips swissComplete; winner marking ----

    @Test
    fun lastSwissResultFlipsSwissComplete() {
        // 8 players, totalRounds = 1: after 3 of 4 matches Swiss is not
        // complete; after the 4th it is — that is the moment the knockout
        // prompt must appear (v1.6: the bottom bar is re-checked after
        // each score tap instead of waiting for an exit / re-enter).
        var t = round1Tournament().copy(totalRounds = 1)
        val matches = t.rounds[0].matches
        for (m in matches.subList(0, 3)) t = withResult(t, 1, m.id, 2, 0)
        assertFalse(t.swissComplete)
        t = withResult(t, 1, matches[3].id, 2, 1)
        assertTrue(t.swissComplete)
    }

    @Test
    fun winnerIdIsNullOnDrawAndSetOnWin() {
        // The ☆ + highlight (v1.6) keys off winnerId(): a 1-1 draw must
        // mark NEITHER player, a win marks exactly the winner.
        val ps = players(listOf("A", "B"))
        val draw = Match(table = 1, p1Id = ps[0].id, p2Id = ps[1].id, p1Games = 1, p2Games = 1)
        assertTrue(draw.played)
        assertNull(draw.winnerId())
        val win1 = Match(table = 1, p1Id = ps[0].id, p2Id = ps[1].id, p1Games = 2, p2Games = 1)
        assertEquals(ps[0].id, win1.winnerId())
        val win2 = Match(table = 1, p1Id = ps[0].id, p2Id = ps[1].id, p1Games = 0, p2Games = 2)
        assertEquals(ps[1].id, win2.winnerId())
        // Bye: the bye player is the winner (bye display unchanged in v1.6).
        val bye = Match(table = 1, p1Id = ps[0].id, p2Id = null, bye = true)
        assertTrue(bye.played)
        assertEquals(ps[0].id, bye.winnerId())
    }

    @Test
    fun sequentialKnockoutResultsKeepBothScores() {
        val ps = players((1..4).map { "P$it" })
        val ko = Knockout.seedMatches(ps)
        var t = Tournament(name = "T", date = "2026-12-05", totalRounds = 3, players = ps,
            knockoutSize = 4, knockoutRounds = listOf(Round(1, ko)))
        for (m in ko) {
            t = withKnockoutResult(t, 1, m.id, 2, 0)
        }
        assertTrue(t.knockoutRounds[0].matches.all { it.played })
        assertEquals(ps[0].id, t.knockoutRounds[0].matches[0].winnerId())
        assertEquals(ps[1].id, t.knockoutRounds[0].matches[1].winnerId())
    }

    // ---- bracket geometry ----

    @Test
    fun columnHeightTop8() {
        // 4 matches * (92 + 12) - 12 = 404
        assertEquals(404, BracketLayout.columnHeight(8))
        assertEquals(196, BracketLayout.columnHeight(4))
        assertEquals(92, BracketLayout.columnHeight(2))
    }

    @Test
    fun matchesAreCentredOnTheirFeeders() {
        // Round 1 match 0 sits exactly between round 0 matches 0 and 1.
        val (y1, y2, yt) = BracketLayout.connectorYs(1, 0)
        assertEquals((y1 + y2) / 2, yt)
        // Final (round 2, match 0) sits between the two semifinal centres.
        val (s1, s2, ft) = BracketLayout.connectorYs(2, 0)
        assertEquals((s1 + s2) / 2, ft)
        assertEquals(46, y1)
        assertEquals(150, y2)
        assertEquals(98, yt)
    }

    @Test
    fun matchTopsTop8() {
        assertEquals(0, BracketLayout.matchTop(0, 0))
        assertEquals(104, BracketLayout.matchTop(0, 1))
        assertEquals(52, BracketLayout.matchTop(1, 0))
        assertEquals(260, BracketLayout.matchTop(1, 1))
        assertEquals(156, BracketLayout.matchTop(2, 0))
        // No card sticks out of the column: last card bottom == column height.
        assertEquals(
            BracketLayout.columnHeight(8),
            BracketLayout.matchTop(0, 3) + BracketLayout.CARD_H
        )
    }

    @Test
    fun matchesPerRoundAndTotalRounds() {
        assertEquals(8, BracketLayout.matchesInRound(16, 0))
        assertEquals(4, BracketLayout.matchesInRound(16, 1))
        assertEquals(16, BracketLayout.matchesInRound(32, 0))
        assertEquals(1, BracketLayout.matchesInRound(32, 4))
        assertEquals(4, Knockout.totalRoundsFor(16))
        assertEquals(5, Knockout.totalRoundsFor(32))
        assertEquals("round_of_16", Knockout.stageKey(16, 0))
        assertEquals("round_of_32", Knockout.stageKey(32, 0))
        assertEquals("quarterfinal", Knockout.stageKey(32, 2))
    }

    // ---- v1.9: dynamic (re-paired) bracket for knockout-only ----

    @Test
    fun dynamicRoundCounts() {
        // Cards per round: ceil(players / 2), then ceil of that, ... until 1.
        assertEquals(emptyList<Int>(), BracketLayout.dynamicRoundCounts(1))
        assertEquals(listOf(1), BracketLayout.dynamicRoundCounts(2))
        assertEquals(listOf(2, 1), BracketLayout.dynamicRoundCounts(3))
        assertEquals(listOf(2, 1), BracketLayout.dynamicRoundCounts(4))
        assertEquals(listOf(3, 2, 1), BracketLayout.dynamicRoundCounts(5))
        assertEquals(listOf(3, 2, 1), BracketLayout.dynamicRoundCounts(6))
        assertEquals(listOf(4, 2, 1), BracketLayout.dynamicRoundCounts(7))
        assertEquals(listOf(4, 2, 1), BracketLayout.dynamicRoundCounts(8))
        assertEquals(listOf(5, 3, 2, 1), BracketLayout.dynamicRoundCounts(9))
        assertEquals(listOf(8, 4, 2, 1), BracketLayout.dynamicRoundCounts(16))
        assertEquals(listOf(16, 8, 4, 2, 1), BracketLayout.dynamicRoundCounts(32))
        // The number of rounds is the same as the fixed bracket's: ceil(log2 n).
        for (n in 2..32) {
            assertEquals(Knockout.totalRoundsFor(n), BracketLayout.dynamicRoundCounts(n).size)
        }
    }

    @Test
    fun dynamicRoundHasByeOnlyWhenOdd() {
        val five = BracketLayout.dynamicRoundCounts(5) // [3, 2, 1]
        assertTrue(BracketLayout.dynamicRoundHasBye(5, 0, five)) // 5 odd -> bye
        assertTrue(BracketLayout.dynamicRoundHasBye(5, 1, five)) // 3 odd -> bye
        assertFalse(BracketLayout.dynamicRoundHasBye(5, 2, five)) // final: 2, no bye
        val six = BracketLayout.dynamicRoundCounts(6) // [3, 2, 1]
        assertFalse(BracketLayout.dynamicRoundHasBye(6, 0, six)) // 6 even -> no bye
        assertTrue(BracketLayout.dynamicRoundHasBye(6, 1, six)) // 3 odd -> bye
        val eight = BracketLayout.dynamicRoundCounts(8) // [4, 2, 1]
        assertFalse(BracketLayout.dynamicRoundHasBye(8, 0, eight))
        assertFalse(BracketLayout.dynamicRoundHasBye(8, 1, eight))
    }

    @Test
    fun dynamicMatchesAreCentredOnTheirFeeders() {
        // 5 players: round 1 card 0 sits exactly between round 0 cards 0
        // and 1; the round 1 bye card sits at the same height as the round
        // 0 bye card; the final sits between the two round 1 cards.
        val counts = BracketLayout.dynamicRoundCounts(5)
        val c = { r: Int, i: Int -> BracketLayout.dynamicMatchCenter(counts, 5, r, i) }
        assertEquals((c(0, 0) + c(0, 1)) / 2, c(1, 0))
        assertEquals(c(0, 2), c(1, 1))
        assertEquals((c(1, 0) + c(1, 1)) / 2, c(2, 0))
        // Same for 9 players: round 2 card 0 between round 1 cards 0,1.
        val nine = BracketLayout.dynamicRoundCounts(9)
        val d = { r: Int, i: Int -> BracketLayout.dynamicMatchCenter(nine, 9, r, i) }
        assertEquals((d(1, 0) + d(1, 1)) / 2, d(2, 0))
        assertEquals(d(1, 2), d(2, 1))
        assertEquals((d(2, 0) + d(2, 1)) / 2, d(3, 0))
        // Connectors agree with the centres.
        val (y1, y2, yt) = BracketLayout.dynamicConnectorYs(counts, 5, 1, 0)
        assertEquals(c(0, 0), y1)
        assertEquals(c(0, 1), y2)
        assertEquals(c(1, 0), yt)
        val (b1, b2, bt) = BracketLayout.dynamicConnectorYs(counts, 5, 1, 1)
        assertEquals(b1, b2)
        assertEquals(b1, bt)
        assertEquals(c(0, 2), b1)
    }

    @Test
    fun dynamicColumnHeightCoversAllCards() {
        // No card sticks out of the column: every card's bottom edge is
        // within the column height, for every player count 2..32.
        for (n in 2..32) {
            val counts = BracketLayout.dynamicRoundCounts(n)
            val h = BracketLayout.dynamicColumnHeight(counts, n)
            for (r in counts.indices) for (i in 0 until counts[r]) {
                val bottom = BracketLayout.dynamicMatchTop(counts, n, r, i) + BracketLayout.CARD_H
                assertTrue("n=$n r=$r i=$i bottom=$bottom > height=$h", bottom <= h)
                assertTrue("n=$n r=$r i=$i top<0", BracketLayout.dynamicMatchTop(counts, n, r, i) >= 0)
            }
        }
        // Exact heights: 5 players -> 3 cards in round 0 -> 3 * 104 - 12.
        assertEquals(300, BracketLayout.dynamicColumnHeight(BracketLayout.dynamicRoundCounts(5), 5))
        assertEquals(404, BracketLayout.dynamicColumnHeight(BracketLayout.dynamicRoundCounts(8), 8))
    }
}
