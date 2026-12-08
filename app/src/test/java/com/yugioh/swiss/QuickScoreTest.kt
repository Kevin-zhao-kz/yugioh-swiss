package com.yugioh.swiss

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

// v2.0: quick-score buttons, changeable scores, standings tiebreak numbers,
// and the new vector icons.
class QuickScoreTest {

    @Test
    fun quickScoreMapping() {
        assertEquals(2, QuickScore.P1_WIN_2_0.p1Games)
        assertEquals(0, QuickScore.P1_WIN_2_0.p2Games)
        assertEquals("2-0", QuickScore.P1_WIN_2_0.label)
        assertEquals(2, QuickScore.P1_WIN_2_1.p1Games)
        assertEquals(1, QuickScore.P1_WIN_2_1.p2Games)
        assertEquals("2-1", QuickScore.P1_WIN_2_1.label)
        assertEquals(1, QuickScore.DRAW.p1Games)
        assertEquals(1, QuickScore.DRAW.p2Games)
        assertEquals("1-1", QuickScore.DRAW.label)
        assertEquals(1, QuickScore.P2_WIN_2_1.p1Games)
        assertEquals(2, QuickScore.P2_WIN_2_1.p2Games)
        assertEquals("2-1", QuickScore.P2_WIN_2_1.label)
        assertEquals(0, QuickScore.P2_WIN_2_0.p1Games)
        assertEquals(2, QuickScore.P2_WIN_2_0.p2Games)
        assertEquals("2-0", QuickScore.P2_WIN_2_0.label)
    }

    @Test
    fun quickScoreWinnerAndDraw() {
        val p1 = Player(name = "A")
        val p2 = Player(name = "B")
        fun matchFor(q: QuickScore) =
            Match(table = 1, p1Id = p1.id, p2Id = p2.id, p1Games = q.p1Games, p2Games = q.p2Games)
        assertEquals(p1.id, matchFor(QuickScore.P1_WIN_2_0).winnerId())
        assertEquals(p1.id, matchFor(QuickScore.P1_WIN_2_1).winnerId())
        assertNull(matchFor(QuickScore.DRAW).winnerId())
        assertEquals(p2.id, matchFor(QuickScore.P2_WIN_2_1).winnerId())
        assertEquals(p2.id, matchFor(QuickScore.P2_WIN_2_0).winnerId())
    }

    private fun fourPlayerTournament(): Tournament {
        val players = listOf("A", "B", "C", "D").map { Player(name = it) }
        val r1 = listOf(
            Match(table = 1, p1Id = players[0].id, p2Id = players[1].id),
            Match(table = 2, p1Id = players[2].id, p2Id = players[3].id)
        )
        return Tournament(name = "T", date = "2026-12-07", totalRounds = 2, players = players,
            rounds = listOf(Round(1, r1)))
    }

    @Test
    fun changingScoreUpdatesStandingsAndWinner() {
        var t = fourPlayerTournament()
        val m = t.rounds[0].matches[0]
        // A wins 2-0, C beats D 2-1.
        t = withResult(t, 1, m.id, QuickScore.P1_WIN_2_0.p1Games, QuickScore.P1_WIN_2_0.p2Games)
        t = withResult(t, 1, t.rounds[0].matches[1].id, 2, 1)
        var s = Swiss.computeStandings(t)
        assertEquals(3, s.first { it.player.name == "A" }.points)
        assertEquals(t.players[0].id, t.rounds[0].matches[0].winnerId())
        // Change A-B to B wins 2-1: standings and winner must follow.
        t = withResult(t, 1, m.id, QuickScore.P2_WIN_2_1.p1Games, QuickScore.P2_WIN_2_1.p2Games)
        s = Swiss.computeStandings(t)
        assertEquals(0, s.first { it.player.name == "A" }.points)
        assertEquals(3, s.first { it.player.name == "B" }.points)
        assertEquals(t.players[1].id, t.rounds[0].matches[0].winnerId())
        // Change to a 1-1 draw: 1 point each, no winner.
        t = withResult(t, 1, m.id, QuickScore.DRAW.p1Games, QuickScore.DRAW.p2Games)
        s = Swiss.computeStandings(t)
        assertEquals(1, s.first { it.player.name == "A" }.points)
        assertEquals(1, s.first { it.player.name == "B" }.points)
        assertNull(t.rounds[0].matches[0].winnerId())
    }

    @Test
    fun changedScoreSurvivesJsonRoundTrip() {
        var t = fourPlayerTournament()
        val m = t.rounds[0].matches[0]
        t = withResult(t, 1, m.id, 2, 0)
        t = withResult(t, 1, m.id, 0, 2) // changed: B wins 2-0
        val restored = tournamentFromJson(t.toJson())
        val rm = restored.rounds[0].matches[0]
        assertEquals(0, rm.p1Games)
        assertEquals(2, rm.p2Games)
        assertEquals(t.players[1].id, rm.winnerId())
    }

    @Test
    fun standingsRowsExposeOmwAndGameRecord() {
        // Round 1: A beats B 2-0, C beats D 2-1. Round 2: A beats C 2-1, B beats D 2-0.
        val players = listOf("A", "B", "C", "D").map { Player(name = it) }
        fun m(table: Int, a: Int, b: Int, g1: Int, g2: Int) =
            Match(table = table, p1Id = players[a].id, p2Id = players[b].id, p1Games = g1, p2Games = g2)
        val t = Tournament(name = "T", date = "2026-12-07", totalRounds = 2, players = players,
            rounds = listOf(
                Round(1, listOf(m(1, 0, 1, 2, 0), m(2, 2, 3, 2, 1))),
                Round(2, listOf(m(1, 0, 2, 2, 1), m(2, 1, 3, 2, 0)))
            ))
        val s = Swiss.computeStandings(t)
        val a = s.first { it.player.name == "A" }
        assertEquals("4-1", a.gameRecord)
        assertEquals(50, a.omwPct) // opponents B (50%) and C (50%)
        val b = s.first { it.player.name == "B" }
        assertEquals("2-2", b.gameRecord)
        assertEquals(66, b.omwPct) // opponents A (100%) and D (33% floor)
        val d = s.first { it.player.name == "D" }
        assertEquals("1-4", d.gameRecord)
        assertEquals(50, d.omwPct) // opponents C (50%) and B (50%)
    }

    @Test
    fun changingKnockoutScoreUpdatesWinner() {
        val players = listOf("A", "B").map { Player(name = it) }
        val m = Match(table = 1, p1Id = players[0].id, p2Id = players[1].id)
        var t = Tournament(name = "T", date = "2026-12-07", totalRounds = 0, players = players,
            knockoutSize = 2, knockoutRounds = listOf(Round(1, listOf(m))), knockoutOnly = true)
        t = withKnockoutResult(t, 1, m.id, 2, 0)
        assertEquals(players[0].id, t.knockoutRounds[0].matches[0].winnerId())
        t = withKnockoutResult(t, 1, m.id, 0, 2)
        assertEquals(players[1].id, t.knockoutRounds[0].matches[0].winnerId())
        assertEquals(players[1].id, Knockout.championId(t.copy(knockoutFinished = true)))
    }

    // ---------- v2.0: icon drawables ----------
    private fun drawableDir(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val cand = File(dir, "app/src/main/res/drawable")
            if (cand.isDirectory) return cand
            dir = dir.parentFile
        }
        throw AssertionError("drawable dir not found from ${System.getProperty("user.dir")}")
    }

    @Test
    fun iconDrawablesExistAndParseAsVectors() {
        val icons = listOf("ic_players", "ic_pairings", "ic_standings", "ic_add_player",
            "ic_settings", "ic_knockout", "ic_swiss")
        val dir = drawableDir()
        val factory = DocumentBuilderFactory.newInstance()
        for (name in icons) {
            val f = File(dir, "$name.xml")
            assertTrue("missing drawable: $name.xml", f.isFile)
            val doc = factory.newDocumentBuilder().parse(f)
            val root = doc.documentElement
            assertEquals("vector", root.tagName)
            assertTrue("$name: missing width", root.getAttribute("android:width").isNotBlank())
            assertTrue("$name: missing height", root.getAttribute("android:height").isNotBlank())
            assertTrue("$name: missing viewportWidth", root.getAttribute("android:viewportWidth").isNotBlank())
            assertTrue("$name: missing viewportHeight", root.getAttribute("android:viewportHeight").isNotBlank())
            val paths = root.getElementsByTagName("path")
            assertTrue("$name: no <path>", paths.length > 0)
            var hasData = false
            for (i in 0 until paths.length) {
                val d = (paths.item(i) as org.w3c.dom.Element).getAttribute("android:pathData")
                if (d.isNotBlank()) hasData = true
            }
            assertTrue("$name: no path with pathData", hasData)
        }
    }
}
