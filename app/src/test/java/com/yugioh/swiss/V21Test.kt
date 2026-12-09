package com.yugioh.swiss

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

// v2.1: round timer (5), share standings (6), mid-tournament dropout (7),
// manual pairing adjustment (9), third-place match (10), templates (12).
class V21Test {

    // ---------- item 5: round timer ----------
    @Test
    fun timerRegionDefaults() {
        assertEquals(50, RoundTimer.defaultMinutesForRegion("TCG"))
        assertEquals(40, RoundTimer.defaultMinutesForRegion("OCG"))
        assertEquals(50, RoundTimer.defaultMinutesForRegion("whatever"))
    }

    @Test
    fun timerEffectiveMinutes() {
        val tcg = Tournament(name = "T", date = "", totalRounds = 3)
        assertEquals(50, RoundTimer.effectiveMinutes(tcg))
        val ocg = tcg.copy(timerRegion = "OCG")
        assertEquals(40, RoundTimer.effectiveMinutes(ocg))
        assertEquals(30, RoundTimer.effectiveMinutes(tcg.copy(timerMinutes = 30)))
        assertEquals(40, RoundTimer.effectiveMinutes(ocg.copy(timerMinutes = 0)))
    }

    @Test
    fun timerFormatCountdownAndCountUp() {
        val dur = 50 * 60_000L
        assertEquals("50:00", RoundTimer.format(0L, "countdown", dur))
        assertEquals("49:30", RoundTimer.format(30_000L, "countdown", dur))
        assertEquals("0:00", RoundTimer.format(dur, "countdown", dur))
        assertEquals("0:00", RoundTimer.format(dur + 60_000L, "countdown", dur))
        assertEquals("0:00", RoundTimer.format(0L, "countup", dur))
        assertEquals("0:30", RoundTimer.format(30_000L, "countup", dur))
        assertEquals("52:13", RoundTimer.format(52 * 60_000L + 13_000L, "countup", dur))
    }

    @Test
    fun timerExpiry() {
        val dur = 40 * 60_000L
        assertFalse(RoundTimer.isExpired(dur - 1, "countdown", dur))
        assertTrue(RoundTimer.isExpired(dur, "countdown", dur))
        assertFalse(RoundTimer.isExpired(dur * 2, "countup", dur))
    }

    // BUG FIX (v2.1, Dec 9): the timer must reset at the start of every
    // round. The key is one timer per tournament + round, so a new round
    // gets a fresh key (and a fresh, stopped timer state).
    @Test
    fun timerKeyChangesWithEachRound() {
        val players = listOf("A", "B", "C", "D").map { Player(name = it) }
        fun m(table: Int, a: Int, b: Int) =
            Match(table = table, p1Id = players[a].id, p2Id = players[b].id)
        val base = Tournament(name = "T", date = "", totalRounds = 3, players = players)
        // No rounds yet: key ends with #0.
        assertTrue(timerKeyFor(base).endsWith("#0"))
        val r1 = base.copy(rounds = listOf(Round(1, listOf(m(1, 0, 1), m(2, 2, 3)))))
        val key1 = timerKeyFor(r1)
        assertTrue(key1.endsWith("#1"))
        // Generating round 2 changes the key: fresh timer, stopped.
        val r2 = r1.copy(rounds = r1.rounds + Round(2, listOf(m(1, 0, 2), m(2, 1, 3))))
        val key2 = timerKeyFor(r2)
        assertTrue(key2.endsWith("#2"))
        assertNotEquals(key1, key2)
        // Same round again: same key (viewing it reuses its state).
        assertEquals(key2, timerKeyFor(r2.copy()))
        // Knockout tournaments key on their latest bracket round.
        val ko = base.copy(totalRounds = 0, knockoutSize = 4,
            knockoutRounds = listOf(Round(1, listOf(m(1, 0, 1), m(2, 2, 3)))))
        assertTrue(timerKeyFor(ko).endsWith("#1"))
        val ko2 = ko.copy(knockoutRounds = ko.knockoutRounds +
            Round(2, listOf(m(1, 0, 1))))
        assertNotEquals(timerKeyFor(ko), timerKeyFor(ko2))
    }

    @Test
    fun staleTickStops() {
        // All good: the current tick, attached view, same round, running.
        assertTrue(RoundTimer.shouldKeepTicking(true, "t#2", "t#2", true, true))
        // Previous round's tick after a new round was generated: stops.
        assertFalse(RoundTimer.shouldKeepTicking(true, "t#2", "t#1", true, true))
        // View gone (tab switched / tournament finished / rotated away).
        assertFalse(RoundTimer.shouldKeepTicking(true, "t#2", "t#2", false, true))
        // Superseded by a newer tick.
        assertFalse(RoundTimer.shouldKeepTicking(false, "t#2", "t#2", true, true))
        // Paused or reset timer.
        assertFalse(RoundTimer.shouldKeepTicking(true, "t#2", "t#2", true, false))
    }

    // ---------- item 7: mid-tournament dropout ----------
    private fun sixPlayerTournament(dropped: String? = null): Tournament {
        val players = listOf("A", "B", "C", "D", "E", "F").map { Player(name = it) }
        val droppedIds = if (dropped == null) emptySet() else setOf(players.first { it.name == dropped }.id)
        return Tournament(name = "T", date = "2026-12-09", totalRounds = 3,
            players = players, droppedPlayerIds = droppedIds)
    }

    @Test
    fun droppedPlayerExcludedFromPairings() {
        val t = sixPlayerTournament(dropped = "F")
        val matches = Swiss.generatePairings(t, 1, Random(42))
        val droppedId = t.players.first { it.name == "F" }.id
        assertTrue(matches.none { it.p1Id == droppedId || it.p2Id == droppedId })
        // 5 active players: 2 real matches + exactly one bye.
        assertEquals(3, matches.size)
        assertEquals(1, matches.count { it.bye })
        assertEquals(2, matches.count { !it.bye })
    }

    @Test
    fun droppedPlayerKeepsStandingsResults() {
        val players = listOf("A", "B", "C", "D").map { Player(name = it) }
        fun m(table: Int, a: Int, b: Int, g1: Int, g2: Int) =
            Match(table = table, p1Id = players[a].id, p2Id = players[b].id, p1Games = g1, p2Games = g2)
        var t = Tournament(name = "T", date = "2026-12-09", totalRounds = 2, players = players,
            rounds = listOf(Round(1, listOf(m(1, 0, 1, 2, 0), m(2, 2, 3, 2, 1)))))
        // C drops after round 1: still in the standings with 3 points.
        t = t.copy(droppedPlayerIds = setOf(players[2].id))
        val s = Swiss.computeStandings(t)
        assertEquals(4, s.size)
        assertEquals(3, s.first { it.player.name == "C" }.points)
        assertTrue(t.isDropped(players[2].id))
        assertEquals(3, t.activePlayers.size)
        // Round 2 pairs only the 3 active players: 1 match + 1 bye.
        val r2 = Swiss.generatePairings(t, 2, Random(7))
        assertEquals(2, r2.size)
        assertEquals(1, r2.count { it.bye })
        assertTrue(r2.none { it.p1Id == players[2].id || it.p2Id == players[2].id })
    }

    @Test
    fun newFieldsSurviveJsonRoundTrip() {
        val t = sixPlayerTournament(dropped = "F")
            .copy(timerRegion = "OCG", timerMode = "countup", timerMinutes = 35,
                thirdPlaceAsked = true,
                thirdPlace = Match(table = 0, p1Id = "p1", p2Id = "p2", p1Games = 2, p2Games = 1))
        val restored = tournamentFromJson(t.toJson())
        assertEquals(setOf(t.players.first { it.name == "F" }.id), restored.droppedPlayerIds)
        assertEquals("OCG", restored.timerRegion)
        assertEquals("countup", restored.timerMode)
        assertEquals(35, restored.timerMinutes)
        assertTrue(restored.thirdPlaceAsked)
        assertNotNull(restored.thirdPlace)
        val tp = restored.thirdPlace!!
        assertEquals(2, tp.p1Games)
        assertEquals(1, tp.p2Games)
    }

    @Test
    fun oldSaveFileOpensWithSafeDefaults() {
        val o = JSONObject()
        o.put("id", "old-1"); o.put("name", "Old"); o.put("date", "2026-12-05")
        o.put("totalRounds", 3); o.put("finished", false); o.put("createdAt", 0L)
        o.put("players", org.json.JSONArray())
        o.put("rounds", org.json.JSONArray())
        o.put("knockoutSize", 0); o.put("knockoutDeclined", false)
        o.put("knockoutFinished", false); o.put("knockoutRounds", org.json.JSONArray())
        o.put("knockoutCut", 8); o.put("knockoutOnly", false)
        val t = tournamentFromJson(o)
        assertTrue(t.droppedPlayerIds.isEmpty())
        assertEquals("TCG", t.timerRegion)
        assertEquals("countdown", t.timerMode)
        assertEquals(0, t.timerMinutes) // 0 = region default (TCG -> 50 min)
        assertEquals(50, RoundTimer.effectiveMinutes(t))
        assertFalse(t.thirdPlaceAsked)
        assertNull(t.thirdPlace)
    }

    // ---------- item 9: manual pairing adjustment ----------
    private fun twoRoundTournament(): Tournament {
        val players = listOf("A", "B", "C", "D").map { Player(name = it) }
        fun m(table: Int, a: Int, b: Int, g1: Int = -1, g2: Int = -1) =
            Match(table = table, p1Id = players[a].id, p2Id = players[b].id, p1Games = g1, p2Games = g2)
        return Tournament(name = "T", date = "2026-12-09", totalRounds = 2, players = players,
            rounds = listOf(
                Round(1, listOf(m(1, 0, 1, 2, 0), m(2, 2, 3, 2, 1))),
                Round(2, listOf(m(1, 0, 2), m(2, 1, 3)))
            ))
    }

    @Test
    fun swapOpponentsExchangesOpponents() {
        val t = twoRoundTournament()
        val a = t.players[0].id; val b = t.players[1].id
        val swap = Swiss.swapOpponents(t, 2, a, b)
        assertNotNull(swap)
        assertFalse(swap!!.createsRematch)
        // Round 2 was A-C, B-D; after swapping A and B it is A-D, B-C.
        val byP1 = swap.matches.associateBy { it.p1Id }
        assertEquals(t.players[3].id, byP1[a]!!.p2Id)
        assertEquals(t.players[2].id, byP1[b]!!.p2Id)
        // Scores of other rounds untouched; applying keeps the swap.
        val swapped = Swiss.withSwappedPairing(t, 2, a, b)!!
        assertEquals(t.players[3].id, swapped.rounds[1].matches[0].p2Id)
        assertEquals(2, swapped.rounds[0].matches[0].p1Games)
    }

    @Test
    fun swapDetectsRematch() {
        val t = twoRoundTournament()
        val b = t.players[1].id; val c = t.players[2].id
        // Round 2 is A-C, B-D; swapping B and C gives B-A (round 1 rematch)
        // and C-D (also a round 1 rematch).
        val swap = Swiss.swapOpponents(t, 2, b, c)
        assertNotNull(swap)
        assertTrue(swap!!.createsRematch)
    }

    @Test
    fun swapRejectsSameMatchAndBye() {
        val t = twoRoundTournament()
        val a = t.players[0].id; val c = t.players[2].id
        // A and C are in the same round-2 match.
        assertNull(Swiss.swapOpponents(t, 2, a, c))
        // A player in a bye match cannot swap.
        val players = listOf("A", "B", "C").map { Player(name = it) }
        val tb = Tournament(name = "T", date = "", totalRounds = 2, players = players,
            rounds = listOf(Round(1, listOf(
                Match(table = 1, p1Id = players[0].id, p2Id = players[1].id),
                Match(table = 2, p1Id = players[2].id, p2Id = null, bye = true)
            ))))
        assertNull(Swiss.swapOpponents(tb, 1, players[2].id, players[0].id))
        assertNull(Swiss.withSwappedPairing(t, 99, a, c))
    }

    // ---------- item 10: third-place match ----------
    private fun semifinalTournament(): Tournament {
        val players = listOf("A", "B", "C", "D").map { Player(name = it) }
        fun m(table: Int, a: Int, b: Int, g1: Int = -1, g2: Int = -1) =
            Match(table = table, p1Id = players[a].id, p2Id = players[b].id, p1Games = g1, p2Games = g2)
        return Tournament(name = "T", date = "2026-12-09", totalRounds = 0, players = players,
            knockoutSize = 4,
            knockoutRounds = listOf(Round(1, listOf(m(1, 0, 3, 2, 0), m(2, 1, 2, 2, 1)))))
    }

    @Test
    fun semifinalLosersAreTheTwoLosers() {
        val t = semifinalTournament()
        val byId = t.players.associateBy { it.id }
        val losers = Knockout.semifinalLosers(t, byId)
        assertEquals(2, losers.size)
        // A beat D, B beat C: losers are D and C.
        assertTrue(losers.any { it.name == "D" })
        assertTrue(losers.any { it.name == "C" })
        val match = Knockout.thirdPlaceMatch(losers[0], losers[1])
        assertEquals(losers[0].id, match.p1Id)
        assertEquals(losers[1].id, match.p2Id)
        assertFalse(match.played)
    }

    @Test
    fun semifinalLosersEmptyWhenNotReady() {
        val t = semifinalTournament()
        val byId = t.players.associateBy { it.id }
        // One semifinal unplayed.
        val unplayed = t.copy(knockoutRounds = listOf(Round(1, listOf(
            Match(table = 1, p1Id = t.players[0].id, p2Id = t.players[3].id, p1Games = 2, p2Games = 0),
            Match(table = 2, p1Id = t.players[1].id, p2Id = t.players[2].id)
        ))))
        assertTrue(Knockout.semifinalLosers(unplayed, byId).isEmpty())
        // Final round (single match) is not a semifinal.
        val final = t.copy(knockoutRounds = listOf(
            Round(1, listOf(Match(table = 1, p1Id = t.players[0].id, p2Id = t.players[3].id, p1Games = 2, p2Games = 0),
                Match(table = 2, p1Id = t.players[1].id, p2Id = t.players[2].id, p1Games = 2, p2Games = 1))),
            Round(2, listOf(Match(table = 1, p1Id = t.players[0].id, p2Id = t.players[1].id)))
        ))
        assertTrue(Knockout.semifinalLosers(final, byId).isEmpty())
    }

    // ---------- item 12: templates ----------
    @Test
    fun templateJsonRoundTrip() {
        val tpl = TournamentTemplate(
            name = "Viernes 8", knockoutOnly = false, totalRounds = 4,
            knockoutCut = 4, timerRegion = "OCG", timerMode = "countup", timerMinutes = 35
        )
        val restored = tournamentTemplateFromJson(tpl.toJson())
        assertEquals(tpl.id, restored.id)
        assertEquals("Viernes 8", restored.name)
        assertFalse(restored.knockoutOnly)
        assertEquals(4, restored.totalRounds)
        assertEquals(4, restored.knockoutCut)
        assertEquals("OCG", restored.timerRegion)
        assertEquals("countup", restored.timerMode)
        assertEquals(35, restored.timerMinutes)
    }

    @Test
    fun templateDefaultsForMissingFields() {
        val o = JSONObject()
        o.put("name", "Solo nombre")
        val tpl = tournamentTemplateFromJson(o)
        assertEquals("Solo nombre", tpl.name)
        assertFalse(tpl.knockoutOnly)
        assertEquals(0, tpl.totalRounds)
        assertEquals(8, tpl.knockoutCut)
        assertEquals("TCG", tpl.timerRegion)
        assertEquals("countdown", tpl.timerMode)
        assertEquals(50, tpl.timerMinutes)
    }

    // ---------- item 6: share text ----------
    @Test
    fun standingsShareText() {
        val players = listOf("Kevin", "Julio", "Fernando", "Miguel").map { Player(name = it) }
        fun m(table: Int, a: Int, b: Int, g1: Int, g2: Int) =
            Match(table = table, p1Id = players[a].id, p2Id = players[b].id, p1Games = g1, p2Games = g2)
        val t = Tournament(name = "T", date = "2026-12-27", totalRounds = 3, players = players,
            rounds = listOf(Round(1, listOf(m(1, 0, 1, 2, 0), m(2, 2, 3, 2, 1)))))
        val text = formatStandingsText(t, Swiss.computeStandings(t), "es")
        assertTrue(text.contains("Tabla de Posiciones"))
        assertTrue(text.contains("2026-12-27"))
        assertTrue(text.contains("1. Kevin - 3 Pts (2-0) OMW%"))
        assertTrue(text.contains("2. Fernando - 3 Pts (2-1) OMW%"))
        // A dropped player is marked in the shared text.
        val dropped = t.copy(droppedPlayerIds = setOf(players[3].id))
        val text2 = formatStandingsText(dropped, Swiss.computeStandings(dropped), "es")
        assertTrue(text2.contains("Miguel (retirado)"))
        val zhText = formatStandingsText(t, Swiss.computeStandings(t), "zh")
        assertTrue(zhText.contains("积分榜"))
    }

    @Test
    fun koStandingsShareText() {
        val players = listOf("A", "B", "C", "D").map { Player(name = it) }
        fun m(table: Int, a: Int, b: Int, g1: Int, g2: Int) =
            Match(table = table, p1Id = players[a].id, p2Id = players[b].id, p1Games = g1, p2Games = g2)
        val t = Tournament(name = "T", date = "2026-12-27", totalRounds = 0, players = players,
            knockoutSize = 4, knockoutOnly = true,
            knockoutRounds = listOf(Round(1, listOf(m(1, 0, 3, 2, 0), m(2, 1, 2, 1, 2)))))
        val records = koRecords(t)
        assertEquals(1 to 0, records[players[0].id])
        assertEquals(0 to 1, records[players[3].id])
        val text = formatKoStandingsText(t, "es")
        assertTrue(text.contains("Eliminatorias"))
        assertTrue(text.contains("1. A - 1G"))
    }
}
