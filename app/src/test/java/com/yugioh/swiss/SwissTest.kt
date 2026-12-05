package com.yugioh.swiss

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class SwissTest {
    private fun tournamentWith(names: List<String>): Tournament {
        return Tournament(name = "Test", date = "2026-12-04", totalRounds = 3,
            players = names.map { Player(name = it) })
    }

    @Test
    fun eightPlayersThreeRoundsNoRematchInRound2() {
        var t = tournamentWith((1..8).map { "Player$it" })
        val r1 = Swiss.generatePairings(t, 1, Random(42))
        assertEquals(4, r1.size)
        assertTrue(r1.none { it.bye })
        t = t.copy(rounds = listOf(Round(1, r1)))
        // Give every match a 2-0 result for player 1 of each match.
        val r1Done = r1.map { it.copy(p1Games = 2, p2Games = 0) }
        t = t.copy(rounds = listOf(Round(1, r1Done)))
        val r2 = Swiss.generatePairings(t, 2, Random(7))
        assertEquals(4, r2.size)
        // No rematch: every round-2 pair must not have met in round 1.
        for (m in r2) {
            assertFalse("Rematch in round 2: ${m.p1Id} vs ${m.p2Id}", Swiss.hasPlayed(t, m.p1Id, m.p2Id!!))
        }
        // Winners (4 players with 3 pts) should be paired among themselves first where possible.
        val standings = Swiss.computeStandings(t)
        assertEquals(3, standings.first().points)
        assertEquals(4, standings.count { it.points == 3 })
    }

    @Test
    fun oddPlayersGetOneBye() {
        var t = tournamentWith((1..7).map { "P$it" })
        val r1 = Swiss.generatePairings(t, 1, Random(1))
        assertEquals(4, r1.size) // 3 matches + 1 bye
        assertEquals(1, r1.count { it.bye })
        val byePlayer = r1.first { it.bye }.p1Id
        t = t.copy(rounds = listOf(Round(1, r1.map { if (it.bye) it else it.copy(p1Games = 2, p2Games = 1) })))
        val standings = Swiss.computeStandings(t)
        assertEquals(3, standings.first { it.player.id == byePlayer }.points)
        val r2 = Swiss.generatePairings(t, 2, Random(2))
        // A different player gets the bye in round 2.
        val bye2 = r2.first { it.bye }.p1Id
        assertNotEquals(byePlayer, bye2)
    }

    @Test
    fun standingsPointsAndDraw() {
        var t = tournamentWith(listOf("A", "B", "C", "D"))
        val r1 = listOf(
            Match(table = 1, p1Id = t.players[0].id, p2Id = t.players[1].id, p1Games = 2, p2Games = 0),
            Match(table = 2, p1Id = t.players[2].id, p2Id = t.players[3].id, p1Games = 1, p2Games = 1)
        )
        t = t.copy(rounds = listOf(Round(1, r1)))
        val s = Swiss.computeStandings(t)
        assertEquals(3, s.first { it.player.name == "A" }.points)
        assertEquals(0, s.first { it.player.name == "B" }.points)
        assertEquals(1, s.first { it.player.name == "C" }.points)
        assertEquals(1, s.first { it.player.name == "D" }.points)
    }

    @Test
    fun defaultRounds() {
        assertEquals(3, defaultRounds(8))
        assertEquals(4, defaultRounds(9))
        assertEquals(4, defaultRounds(16))
    }
}
