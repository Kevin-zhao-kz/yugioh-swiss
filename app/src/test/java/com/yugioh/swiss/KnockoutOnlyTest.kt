package com.yugioh.swiss

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class KnockoutOnlyTest {
    private fun players(names: List<String>) = names.map { Player(name = it) }

    private fun playerIds(matches: List<Match>): List<String> =
        matches.flatMap { listOfNotNull(it.p1Id, it.p2Id) }

    // ---- v1.7: random draw ----

    @Test
    fun drawRoundUsesEveryPlayerExactlyOnce() {
        val ps = players((1..8).map { "P$it" })
        val matches = Knockout.drawRound(ps, Random(7))
        assertEquals(4, matches.size)
        val ids = playerIds(matches)
        assertEquals(8, ids.size)
        assertEquals(ps.map { it.id }.toSet(), ids.toSet())
        assertTrue(matches.none { it.bye })
    }

    @Test
    fun drawRoundPairsAsManyAsPossible() {
        // v1.9: no padding to a power of two any more — every round pairs
        // as many players as possible, with at most ONE bye (odd count).
        // 5 players: 2 real matches (4 playing) + 1 bye — NOT 3 byes.
        val ps5 = players((1..5).map { "P$it" })
        val five = Knockout.drawRound(ps5, Random(3))
        assertEquals(3, five.size)
        assertEquals(1, five.count { it.bye })
        assertEquals(2, five.count { !it.bye })
        assertEquals(5, playerIds(five).toSet().size)
        assertEquals(ps5.map { it.id }.toSet(), playerIds(five).toSet())
        assertTrue("the bye is the last match of the round", five.last().bye)

        // 6 players: 3 real matches, nobody sits out.
        val six = Knockout.drawRound(players((1..6).map { "P$it" }), Random(3))
        assertEquals(3, six.size)
        assertEquals(0, six.count { it.bye })
        assertEquals(6, playerIds(six).toSet().size)

        // 7 players: 3 real matches + 1 bye.
        val seven = Knockout.drawRound(players((1..7).map { "P$it" }), Random(3))
        assertEquals(4, seven.size)
        assertEquals(1, seven.count { it.bye })
        assertEquals(7, playerIds(seven).toSet().size)

        // 3 players: 1 real match + 1 bye.
        val three = Knockout.drawRound(players(listOf("A", "B", "C")), Random(3))
        assertEquals(2, three.size)
        assertEquals(1, three.count { it.bye })
        assertEquals(3, playerIds(three).toSet().size)

        val two = Knockout.drawRound(players(listOf("A", "B")), Random(3))
        assertEquals(1, two.size)
        assertEquals(0, two.count { it.bye })
    }

    @Test
    fun byeMatchAdvancesItsPlayerWithoutAScore() {
        // 5 players, round 1 = 2 real matches + 1 bye. Once both real
        // matches are scored, the 2 winners + the bye player (3 players)
        // feed round 2: 1 real match + 1 bye.
        val ps = players((1..5).map { "P$it" })
        val five = Knockout.drawRound(ps, Random(3))
        val bye = five.first { it.bye }
        assertNull(bye.p2Id)
        assertTrue("a bye is played from the start", bye.played)
        assertEquals(bye.p1Id, bye.winnerId())
        assertEquals(-1, bye.p1Games)
        var t = Tournament(name = "KO", date = "2026-12-06", totalRounds = 0,
            players = ps, knockoutSize = 5, knockoutRounds = listOf(Round(1, five)),
            knockoutCut = 0, knockoutOnly = true)
        for (real in five.filter { !it.bye }) {
            t = withKnockoutResult(t, 1, real.id, 2, 1)
        }
        assertTrue(t.knockoutRounds[0].matches.all { it.played })
        val byId = ps.associateBy { it.id }
        val next = Knockout.nextKoOnlyRound(t.knockoutRounds[0], byId, Random(4))
        assertEquals(2, next.size)
        assertEquals(1, next.count { it.bye })
        assertEquals(1, next.count { !it.bye })
        assertEquals(3, playerIds(next).toSet().size)
    }

    @Test
    fun nextKoOnlyRoundRePairsWinnersToTheFinal() {
        // Full 5-player flow: R1 (2 real + 1 bye) -> R2 (1 real + 1 bye)
        // -> final (1 real). Every round has at most one bye, and the
        // champion is the final winner.
        val ps = players((1..5).map { "P$it" })
        val byId = ps.associateBy { it.id }
        var t = Tournament(name = "KO", date = "2026-12-06", totalRounds = 0,
            players = ps, knockoutSize = 5,
            knockoutRounds = listOf(Round(1, Knockout.drawRound(ps, Random(3)))),
            knockoutCut = 0, knockoutOnly = true)
        // Round 1: score both real matches.
        for (m in t.knockoutRounds[0].matches.filter { !it.bye }) {
            t = withKnockoutResult(t, 1, m.id, 2, 0)
        }
        val r2 = Knockout.nextKoOnlyRound(t.knockoutRounds[0], byId, Random(4))
        t = t.copy(knockoutRounds = t.knockoutRounds + Round(2, r2))
        assertEquals(2, r2.size)
        assertEquals(1, r2.count { it.bye })
        // Round 2: score the one real match.
        val r2Real = r2.first { !it.bye }
        t = withKnockoutResult(t, 2, r2Real.id, 2, 1)
        val fin = Knockout.nextKoOnlyRound(t.knockoutRounds[1], byId, Random(5))
        assertEquals(1, fin.size)
        assertEquals(0, fin.count { it.bye })
        t = t.copy(knockoutRounds = t.knockoutRounds + Round(3, fin))
        t = withKnockoutResult(t, 3, fin[0].id, 2, 0)
        // The final was scored 2-0, so the champion is fin's player 1.
        assertEquals(fin[0].p1Id, Knockout.championId(t))
    }

    @Test
    fun redrawBracketKeepsByesAndEveryone() {
        // Re-draw a 5-player bracket before the start: same 5 players, each
        // exactly once, still 2 real matches + 1 bye (who gets the bye may
        // change).
        val ps = players((1..5).map { "P$it" })
        val first = Knockout.drawRound(ps, Random(11))
        val byId = ps.associateBy { it.id }
        val redrawn = Knockout.redrawBracket(Round(1, first), byId, Random(99))
        assertEquals(3, redrawn.size)
        assertEquals(1, redrawn.count { it.bye })
        assertEquals(ps.map { it.id }.toSet(), playerIds(redrawn).toSet())
    }

    @Test
    fun knockoutCanRedrawStaysTrueWithByes() {
        // v1.8: bye matches are "played" from the start but must NOT block
        // the re-draw — only a real scored match does.
        val ps = players((1..5).map { "P$it" })
        val first = Knockout.drawRound(ps, Random(5))
        var t = Tournament(name = "KO", date = "2026-12-06", totalRounds = 0,
            players = ps, knockoutSize = 5, knockoutRounds = listOf(Round(1, first)),
            knockoutCut = 0, knockoutOnly = true)
        assertTrue("byes alone must not block the re-draw", t.knockoutCanRedraw)
        val real = t.knockoutRounds[0].matches.first { !it.bye }
        t = withKnockoutResult(t, 1, real.id, 2, 0)
        assertFalse("a scored match must block the re-draw", t.knockoutCanRedraw)
    }

    @Test
    fun drawRoundNeedsAtLeastTwoPlayers() {
        assertTrue(Knockout.drawRound(players(listOf("A")), Random(1)).isEmpty())
        assertTrue(Knockout.drawRound(emptyList(), Random(1)).isEmpty())
    }

    @Test
    fun drawRoundIsDeterministicForASeed() {
        val ps = players((1..8).map { "P$it" })
        val a = Knockout.drawRound(ps, Random(42)).map { it.p1Id to it.p2Id }
        val b = Knockout.drawRound(ps, Random(42)).map { it.p1Id to it.p2Id }
        assertEquals(a, b)
    }

    @Test
    fun redrawBracketKeepsTheSamePlayers() {
        // Re-draw before the start: same 4 participants, each exactly once.
        val ps = players((1..4).map { "P$it" })
        val first = Knockout.drawRound(ps, Random(11))
        val byId = ps.associateBy { it.id }
        val redrawn = Knockout.redrawBracket(Round(1, first), byId, Random(99))
        assertEquals(2, redrawn.size)
        assertEquals(ps.map { it.id }.toSet(), playerIds(redrawn).toSet())
    }

    // ---- v1.7: knockout-only tournament state ----

    private fun koOnlyTournament(): Tournament {
        val ps = players((1..4).map { "P$it" })
        val first = Knockout.drawRound(ps, Random(5))
        return Tournament(name = "KO", date = "2026-12-06", totalRounds = 0,
            players = ps, knockoutSize = 4, knockoutRounds = listOf(Round(1, first)),
            knockoutCut = 0, knockoutOnly = true)
    }

    @Test
    fun knockoutOnlyHasNoSwissRoundsAndCountsAsStarted() {
        val t = koOnlyTournament()
        assertTrue(t.knockoutOnly)
        assertTrue(t.rounds.isEmpty())
        assertFalse(t.swissComplete)
        // The bracket draw is the start: players can no longer be added or
        // removed (Store.removePlayer and the players tab key off started).
        assertTrue(t.started)
        assertTrue(t.knockoutStarted)
    }

    @Test
    fun knockoutCanRedrawOnlyBeforeAnyScore() {
        var t = koOnlyTournament()
        assertTrue(t.knockoutCanRedraw)
        val m = t.knockoutRounds[0].matches[0]
        t = withKnockoutResult(t, 1, m.id, 2, 0)
        assertFalse("a played match must block the re-draw", t.knockoutCanRedraw)
    }

    @Test
    fun knockoutOnlySurvivesJsonRoundTrip() {
        val t = koOnlyTournament()
        val back = tournamentFromJson(t.toJson())
        assertTrue(back.knockoutOnly)
        assertEquals(4, back.knockoutSize)
        assertEquals(0, back.totalRounds)
        assertEquals(1, back.knockoutRounds.size)
        assertEquals(2, back.knockoutRounds[0].matches.size)
        assertTrue(back.started)
        assertFalse(back.swissComplete)
    }

    @Test
    fun oldFileWithoutKnockoutOnlyDefaultsToSwiss() {
        // Simulate a v1.6 save (no knockoutOnly field): it must open as a
        // normal Swiss tournament, not as knockout-only.
        val o = JSONObject()
        o.put("id", "old-1"); o.put("name", "Old"); o.put("date", "2026-12-05")
        o.put("totalRounds", 3); o.put("finished", false); o.put("createdAt", 0L)
        o.put("players", JSONArray()); o.put("rounds", JSONArray())
        o.put("knockoutSize", 0); o.put("knockoutDeclined", false)
        o.put("knockoutFinished", false); o.put("knockoutRounds", JSONArray())
        o.put("knockoutCut", 8)
        val back = tournamentFromJson(o)
        assertFalse(back.knockoutOnly)
        assertFalse(back.started)
    }
}
