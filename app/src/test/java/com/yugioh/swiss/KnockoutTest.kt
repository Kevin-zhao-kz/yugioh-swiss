package com.yugioh.swiss

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class KnockoutTest {
    private fun players(names: List<String>) = names.map { Player(name = it) }

    private fun swissTournament8(): Tournament {
        // 8 players, 3 Swiss rounds, deterministic results: first player of each match wins 2-0.
        var t = Tournament(name = "Test", date = "2026-12-05", totalRounds = 3,
            players = players((1..8).map { "P$it" }))
        for (round in 1..3) {
            val pairings = Swiss.generatePairings(t, round, Random(round.toLong()))
            val done = pairings.map { if (it.bye) it else it.copy(p1Games = 2, p2Games = 0) }
            t = t.copy(rounds = t.rounds + Round(round, done))
        }
        assertTrue(t.swissComplete)
        return t
    }

    @Test
    fun top4SeedingIs1v4And2v3() {
        val t = swissTournament8()
        val standings = Swiss.computeStandings(t)
        assertEquals(8, standings.size)
        val top4 = standings.take(4).map { it.player }
        val matches = Knockout.seedMatches(top4)
        assertEquals(2, matches.size)
        // 1st vs 4th, 2nd vs 3rd
        assertEquals(top4[0].id, matches[0].p1Id); assertEquals(top4[3].id, matches[0].p2Id)
        assertEquals(top4[1].id, matches[1].p1Id); assertEquals(top4[2].id, matches[1].p2Id)
    }

    @Test
    fun top8SeedingIs1v8_2v7_3v6_4v5() {
        val top8 = players((1..8).map { "P$it" })
        val matches = Knockout.seedMatches(top8)
        assertEquals(4, matches.size)
        assertEquals(top8[0].id to top8[7].id, matches[0].p1Id to matches[0].p2Id)
        assertEquals(top8[1].id to top8[6].id, matches[1].p1Id to matches[1].p2Id)
        assertEquals(top8[2].id to top8[5].id, matches[2].p1Id to matches[2].p2Id)
        assertEquals(top8[3].id to top8[4].id, matches[3].p1Id to matches[3].p2Id)
    }

    @Test
    fun stageLabels() {
        assertEquals("quarterfinal", Knockout.stageKey(8, 0))
        assertEquals("semifinal", Knockout.stageKey(8, 1))
        assertEquals("final", Knockout.stageKey(8, 2))
        assertEquals("semifinal", Knockout.stageKey(4, 0))
        assertEquals("final", Knockout.stageKey(4, 1))
        assertEquals("final", Knockout.stageKey(2, 0))
    }

    @Test
    fun fullTop4KnockoutProducesChampion() {
        val t = swissTournament8()
        val standings = Swiss.computeStandings(t)
        val top4 = standings.take(4).map { it.player }
        val byId = t.players.associateBy { it.id }
        // Semifinals: p1 wins both.
        val sf = Round(1, Knockout.seedMatches(top4).map { it.copy(p1Games = 2, p2Games = 0) })
        val finalMatches = Knockout.nextRoundMatches(sf, byId)
        assertEquals(1, finalMatches.size)
        // Finalists are the two semifinal winners (p1 of each SF match).
        assertEquals(sf.matches[0].p1Id, finalMatches[0].p1Id)
        assertEquals(sf.matches[1].p1Id, finalMatches[0].p2Id)
        // Final: p2 wins 2-1 -> champion is the second semifinal winner.
        val fin = Round(2, finalMatches.map { it.copy(p1Games = 1, p2Games = 2) })
        val done = t.copy(knockoutSize = 4, knockoutRounds = listOf(sf, fin), knockoutFinished = true)
        assertEquals(sf.matches[1].p1Id, Knockout.championId(done))
        assertEquals(sf.matches[1].p1Id, done.knockoutChampionId)
    }

    @Test
    fun knockoutDrawHasNoWinner() {
        val ps = players(listOf("A", "B"))
        val m = Match(table = 1, p1Id = ps[0].id, p2Id = ps[1].id, p1Games = 1, p2Games = 1)
        assertNull(m.winnerId())
        val t = Tournament(name = "T", date = "2026-12-05", totalRounds = 3, players = ps,
            knockoutSize = 2, knockoutRounds = listOf(Round(1, listOf(m))))
        assertNull(Knockout.championId(t))
    }

    @Test
    fun rosterDedupeIsCaseInsensitive() {
        val roster = addToRoster(emptyList(), "Kevin", "Blue-Eyes")
        assertEquals(1, roster.size)
        // Same name, different case -> not added again.
        assertEquals(1, addToRoster(roster, "kevin", "").size)
        assertEquals(1, addToRoster(roster, "  Kevin  ", "").size)
        val two = addToRoster(roster, "Thomas", "")
        assertEquals(2, two.size)
        assertEquals("Thomas", two[1].name)
        // Blank name adds nothing.
        assertEquals(1, addToRoster(roster, "   ", "").size)
    }

    @Test
    fun tournamentJsonRoundTripKeepsKnockout() {
        val t = swissTournament8()
        val ko = t.copy(knockoutSize = 4, knockoutDeclined = false, knockoutFinished = false,
            knockoutRounds = listOf(Round(1, Knockout.seedMatches(
                Swiss.computeStandings(t).take(4).map { it.player }))))
        val restored = tournamentFromJson(ko.toJson())
        assertEquals(4, restored.knockoutSize)
        assertEquals(1, restored.knockoutRounds.size)
        assertEquals(2, restored.knockoutRounds[0].matches.size)
        assertFalse(restored.knockoutDeclined)
        assertFalse(restored.knockoutFinished)
        // v1.0 file without knockout keys still loads with defaults.
        val legacy = JSONObject(ko.toJson().toString())
        legacy.remove("knockoutSize"); legacy.remove("knockoutRounds")
        legacy.remove("knockoutDeclined"); legacy.remove("knockoutFinished")
        val old = tournamentFromJson(legacy)
        assertEquals(0, old.knockoutSize)
        assertTrue(old.knockoutRounds.isEmpty())
    }

    @Test
    fun roundsNewestFirstOrdering() {
        val t = swissTournament8()
        val newestFirst = t.rounds.sortedByDescending { it.number }
        assertEquals(listOf(3, 2, 1), newestFirst.map { it.number })
    }
}
