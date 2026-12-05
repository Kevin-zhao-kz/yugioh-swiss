package com.yugioh.swiss

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class KnockoutCutTest {
    private fun players(names: List<String>) = names.map { Player(name = it) }

    private fun swissTournament(n: Int, rounds: Int): Tournament {
        var t = Tournament(name = "Test", date = "2026-12-05", totalRounds = rounds,
            players = players((1..n).map { "P$it" }))
        for (round in 1..rounds) {
            val pairings = Swiss.generatePairings(t, round, Random(round.toLong()))
            val done = pairings.map { if (it.bye) it else it.copy(p1Games = 2, p2Games = 0) }
            t = t.copy(rounds = t.rounds + Round(round, done))
        }
        assertTrue(t.swissComplete)
        return t
    }

    /** Play a whole knockout bracket (p1 of every match wins) and return the champion id. */
    private fun playBracket(t: Tournament, size: Int): String? {
        val standings = Swiss.computeStandings(t)
        val top = standings.take(size).map { it.player }
        val byId = t.players.associateBy { it.id }
        var round = Round(1, Knockout.seedMatches(top))
        var roundNumber = 1
        while (true) {
            val done = round.copy(matches = round.matches.map { it.copy(p1Games = 2, p2Games = 0) })
            if (done.matches.size == 1) return done.matches.first().winnerId()
            round = Round(roundNumber + 1, Knockout.nextRoundMatches(done, byId))
            roundNumber++
        }
    }

    @Test
    fun top16SeedingIs1v16_2v15() {
        val top16 = players((1..16).map { "P$it" })
        val matches = Knockout.seedMatches(top16)
        assertEquals(8, matches.size)
        assertEquals(top16[0].id to top16[15].id, matches[0].p1Id to matches[0].p2Id)
        assertEquals(top16[1].id to top16[14].id, matches[1].p1Id to matches[1].p2Id)
        assertEquals(top16[7].id to top16[8].id, matches[7].p1Id to matches[7].p2Id)
    }

    @Test
    fun top16BracketProgressesToChampion() {
        val t = swissTournament(16, 4)
        val champion = playBracket(t, 16)
        assertNotNull(champion)
        // p1 wins every match, so the champion is the top seed.
        assertEquals(Swiss.computeStandings(t).first().player.id, champion)
    }

    @Test
    fun top32BracketProgressesToChampion() {
        val t = swissTournament(32, 5)
        val champion = playBracket(t, 32)
        assertNotNull(champion)
        assertEquals(Swiss.computeStandings(t).first().player.id, champion)
    }

    @Test
    fun stageLabelsFor16And32() {
        assertEquals("round_of_16", Knockout.stageKey(16, 0))
        assertEquals("quarterfinal", Knockout.stageKey(16, 1))
        assertEquals("semifinal", Knockout.stageKey(16, 2))
        assertEquals("final", Knockout.stageKey(16, 3))
        assertEquals("round_of_32", Knockout.stageKey(32, 0))
        assertEquals("round_of_16", Knockout.stageKey(32, 1))
        assertEquals("quarterfinal", Knockout.stageKey(32, 2))
        assertEquals("semifinal", Knockout.stageKey(32, 3))
        assertEquals("final", Knockout.stageKey(32, 4))
        assertEquals(4, Knockout.totalRoundsFor(16))
        assertEquals(5, Knockout.totalRoundsFor(32))
    }

    @Test
    fun cutClamping() {
        assertEquals(listOf(2, 4, 8, 16, 32), validCutSizes(32))
        assertEquals(listOf(2, 4, 8), validCutSizes(8))
        assertEquals(listOf(2, 4), validCutSizes(5))
        assertEquals(8, clampCut(32, 8))   // creation cut too large -> largest that fits
        assertEquals(4, clampCut(8, 5))
        assertEquals(16, clampCut(16, 16))
        assertEquals(0, clampCut(0, 16))
        assertEquals(0, clampCut(8, 1))
    }

    @Test
    fun creationCutJsonRoundTripAndLegacyDefault() {
        val t = Tournament(name = "T", date = "2026-12-05", totalRounds = 3,
            players = players(listOf("A", "B", "C", "D")), knockoutCut = 8)
        val restored = tournamentFromJson(t.toJson())
        assertEquals(8, restored.knockoutCut)
        val none = tournamentFromJson(t.copy(knockoutCut = 0).toJson())
        assertEquals(0, none.knockoutCut)
        // Old file without the field loads as unset (-1): ask after Swiss as before.
        val legacy = JSONObject(t.toJson().toString())
        legacy.remove("knockoutCut")
        assertEquals(-1, tournamentFromJson(legacy).knockoutCut)
    }
}
