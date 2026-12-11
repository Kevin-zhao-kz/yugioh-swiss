package com.yugioh.swiss

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

// v2.2: data backup/restore (11), TCG/OCG branch (double loss, official
// TCG tiebreakers), landscape adaptation (UI; timer logic already tested).
class V22Test {

    private fun players(vararg names: String) = names.map { Player(name = it) }

    private fun match(
        players: List<Player>, table: Int, a: String, b: String,
        g1: Int = -1, g2: Int = -1, doubleLoss: Boolean = false
    ): Match {
        val p1 = players.first { it.name == a }
        val p2 = players.first { it.name == b }
        return Match(table = table, p1Id = p1.id, p2Id = p2.id,
            p1Games = g1, p2Games = g2, doubleLoss = doubleLoss)
    }

    private fun tcg(players: List<Player>, rounds: List<Round>) = Tournament(
        name = "T", date = "2026-12-11", totalRounds = rounds.size,
        players = players, rounds = rounds, rulesBranch = RulesBranch.TCG, timerRegion = "TCG"
    )

    // ---------- TCG double loss ----------
    @Test
    fun doubleLossScoresZeroForBoth() {
        val ps = players("A", "B", "C", "D")
        val t = tcg(ps, listOf(Round(1, listOf(
            match(ps, 1, "A", "B", 0, 0, doubleLoss = true),
            match(ps, 2, "C", "D", 2, 0)
        ))))
        val m = t.rounds[0].matches[0]
        assertTrue(m.played)
        assertNull(m.winnerId())
        val s = Swiss.computeStandings(t)
        val a = s.first { it.player.name == "A" }
        val b = s.first { it.player.name == "B" }
        assertEquals(0, a.points); assertEquals(0, b.points)
        assertEquals(1, a.losses); assertEquals(1, b.losses)
        assertEquals(0, a.draws); assertEquals(0, b.draws)
        // Game record unchanged by a double loss.
        assertEquals("0-0", a.gameRecord)
        assertEquals(3, s.first { it.player.name == "C" }.points)
        // Both are each other's opponent for tiebreakers, and round 1
        // counts as a lost round for both.
        assertEquals(1, a.lostRoundSquares)
        assertEquals(1, b.lostRoundSquares)
    }

    @Test
    fun doubleLossEditableToAndFromNormalScore() {
        val ps = players("A", "B", "C", "D")
        var t = tcg(ps, listOf(Round(1, listOf(
            match(ps, 1, "A", "B"), match(ps, 2, "C", "D", 2, 0)
        ))))
        val id = t.rounds[0].matches[0].id
        // Record double loss through the quick-score mapping.
        t = withResult(t, 1, id, QuickScore.DOUBLE_LOSS.p1Games,
            QuickScore.DOUBLE_LOSS.p2Games, QuickScore.DOUBLE_LOSS.doubleLoss)
        assertTrue(t.rounds[0].matches[0].doubleLoss)
        assertEquals(0, Swiss.computeStandings(t).first { it.player.name == "A" }.points)
        // Change it to A wins 2-1: flag cleared, points follow.
        t = withResult(t, 1, id, 2, 1)
        assertFalse(t.rounds[0].matches[0].doubleLoss)
        assertEquals(3, Swiss.computeStandings(t).first { it.player.name == "A" }.points)
        assertEquals(0, Swiss.computeStandings(t).first { it.player.name == "B" }.points)
        // And back to double loss.
        t = withResult(t, 1, id, 0, 0, doubleLoss = true)
        assertTrue(t.rounds[0].matches[0].doubleLoss)
        assertEquals(0, Swiss.computeStandings(t).first { it.player.name == "A" }.points)
    }

    @Test
    fun doubleLossAndBranchSurviveJsonRoundTrip() {
        val ps = players("A", "B")
        val t = tcg(ps, listOf(Round(1, listOf(match(ps, 1, "A", "B", 0, 0, doubleLoss = true)))))
        val restored = tournamentFromJson(t.toJson())
        assertEquals(RulesBranch.TCG, restored.rulesBranch)
        assertTrue(restored.isTcg)
        assertTrue(restored.rounds[0].matches[0].doubleLoss)
        assertTrue(restored.rounds[0].matches[0].played)
        assertNull(restored.rounds[0].matches[0].winnerId())
    }

    // ---------- TCG tiebreakers ----------
    @Test
    fun tcgOmwDecidesTie() {
        // A and B both 3 pts. A's opponents (C 50%, E 100%) are stronger
        // than B's (D 0%, F 100%), so A ranks ahead on OMW%.
        val ps = players("A", "B", "C", "D", "E", "F")
        val t = tcg(ps, listOf(
            Round(1, listOf(match(ps, 1, "A", "C", 2, 0), match(ps, 2, "B", "D", 2, 0))),
            Round(2, listOf(match(ps, 1, "E", "A", 2, 0), match(ps, 2, "F", "B", 2, 0),
                match(ps, 3, "C", "D", 2, 0)))
        ))
        val s = Swiss.computeStandings(t)
        val a = s.first { it.player.name == "A" }
        val b = s.first { it.player.name == "B" }
        assertEquals(3, a.points); assertEquals(3, b.points)
        assertEquals(0.75, a.omw, 0.001)
        assertEquals(0.50, b.omw, 0.001)
        assertTrue(s.indexOf(a) < s.indexOf(b))
    }

    @Test
    fun tcgOomwDecidesTie() {
        // A and B both 6 pts and 50% OMW. B's opponents' opponents are
        // stronger (OOMW 50% vs 41.7%), so B ranks ahead — even though A
        // lost in much later rounds (higher lost-round squares).
        val ps = players("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N", "O", "P")
        val a = ps.first { it.name == "A" }
        val t = tcg(ps, listOf(
            Round(1, listOf(
                Match(table = 1, p1Id = a.id, p2Id = null, bye = true),
                match(ps, 2, "B", "F", 2, 0), match(ps, 3, "H", "B", 2, 0)
            )),
            Round(2, listOf(match(ps, 1, "B", "G", 2, 0), match(ps, 2, "I", "B", 2, 0))),
            Round(3, listOf(
                match(ps, 1, "C", "J", 2, 0), match(ps, 2, "J", "D", 2, 0),
                match(ps, 3, "K", "E", 2, 0), match(ps, 4, "K", "L", 0, 2)
            )),
            Round(4, listOf(
                match(ps, 1, "F", "M", 2, 0), match(ps, 2, "M", "N", 2, 0),
                match(ps, 3, "G", "N", 2, 0), match(ps, 4, "O", "H", 2, 0)
            )),
            Round(5, listOf(
                match(ps, 1, "P", "O", 2, 0), match(ps, 2, "P", "I", 2, 0),
                match(ps, 3, "A", "C", 2, 0)
            )),
            Round(8, listOf(match(ps, 1, "D", "A", 2, 0))),
            Round(9, listOf(match(ps, 1, "E", "A", 2, 0)))
        ))
        val s = Swiss.computeStandings(t)
        val ra = s.first { it.player.name == "A" }
        val rb = s.first { it.player.name == "B" }
        assertEquals(6, ra.points); assertEquals(6, rb.points)
        assertEquals(0.50, ra.omw, 0.001); assertEquals(0.50, rb.omw, 0.001)
        assertEquals(0.417, ra.oomw, 0.001)
        assertEquals(0.50, rb.oomw, 0.001)
        assertTrue(ra.lostRoundSquares > rb.lostRoundSquares)
        assertTrue(s.indexOf(rb) < s.indexOf(ra))
    }

    @Test
    fun tcgLostRoundSquaresDecideTie() {
        // Perfectly mirrored records: A and B tie on points, OMW% and
        // OOMW%. A lost in round 3 (9), B in round 2 (4) — later loss
        // ranks higher, so A is ahead.
        val ps = players("A", "B", "C", "D", "E", "F", "G", "H")
        val t = tcg(ps, listOf(
            Round(1, listOf(match(ps, 1, "A", "C", 2, 0), match(ps, 2, "B", "E", 2, 0))),
            Round(2, listOf(match(ps, 1, "F", "B", 2, 0), match(ps, 2, "C", "G", 2, 0),
                match(ps, 3, "E", "H", 2, 0))),
            Round(3, listOf(match(ps, 1, "D", "A", 2, 0), match(ps, 2, "H", "F", 2, 0))),
            Round(4, listOf(match(ps, 1, "G", "D", 2, 0)))
        ))
        val s = Swiss.computeStandings(t)
        val a = s.first { it.player.name == "A" }
        val b = s.first { it.player.name == "B" }
        assertEquals(a.points, b.points)
        assertEquals(a.omw, b.omw, 0.001)
        assertEquals(a.oomw, b.oomw, 0.001)
        assertEquals(9, a.lostRoundSquares)
        assertEquals(4, b.lostRoundSquares)
        assertTrue(s.indexOf(a) < s.indexOf(b))
        assertEquals("03500500009", a.tiebreakerNumber)
    }

    @Test
    fun tcgOmwHasNoFloorAndByeExcluded() {
        // A beats B, C beats D: A's only opponent B has 0% — no 1/3 floor.
        val ps = players("A", "B", "C", "D")
        val t = tcg(ps, listOf(Round(1, listOf(
            match(ps, 1, "A", "B", 2, 0), match(ps, 2, "C", "D", 2, 0)
        ))))
        val s = Swiss.computeStandings(t)
        assertEquals(0.0, s.first { it.player.name == "A" }.omw, 0.001)
        // A bye is 3 points/a win in the standings but excluded from the
        // opponent's match-win %: P got a bye then lost to Q, so Q's OMW
        // from P is 0%, not inflated by the bye.
        val p = ps[0]; val q = ps[1]
        val t2 = tcg(ps, listOf(
            Round(1, listOf(Match(table = 1, p1Id = p.id, p2Id = null, bye = true))),
            Round(2, listOf(match(ps, 1, "B", "A", 2, 0)))
        ))
        val s2 = Swiss.computeStandings(t2)
        assertEquals(3, s2.first { it.player.id == p.id }.points)
        assertEquals(0.0, s2.first { it.player.id == q.id }.omw, 0.001)
    }

    // ---------- OCG unchanged ----------
    @Test
    fun ocgDrawAndFloorUnchanged() {
        val ps = players("A", "B", "C", "D")
        val t = Tournament(name = "T", date = "", totalRounds = 1, players = ps,
            rulesBranch = RulesBranch.OCG, timerRegion = "OCG",
            rounds = listOf(Round(1, listOf(
                match(ps, 1, "A", "B", 1, 1), match(ps, 2, "C", "D", 2, 0)
            ))))
        val s = Swiss.computeStandings(t)
        assertEquals(1, s.first { it.player.name == "A" }.points)
        assertEquals(1, s.first { it.player.name == "B" }.points)
        assertEquals(1, s.first { it.player.name == "A" }.draws)
        // 1/3 floor still applies in OCG: C's opponent D is 0% -> 33%.
        assertEquals(1.0 / 3.0, s.first { it.player.name == "C" }.omw, 0.001)
    }

    // ---------- branch defaults / old saves ----------
    private fun oldSaveJson(timerRegion: String?): JSONObject {
        val o = JSONObject()
        o.put("id", "old-1"); o.put("name", "Old"); o.put("date", "2026-12-09")
        o.put("totalRounds", 3); o.put("finished", false); o.put("createdAt", 0L)
        o.put("players", JSONArray()); o.put("rounds", JSONArray())
        o.put("knockoutSize", 0); o.put("knockoutDeclined", false)
        o.put("knockoutFinished", false); o.put("knockoutRounds", JSONArray())
        o.put("knockoutCut", 8); o.put("knockoutOnly", false)
        if (timerRegion != null) o.put("timerRegion", timerRegion)
        return o
    }

    @Test
    fun oldSaveBranchDefaultsFromTimerRegion() {
        assertEquals(RulesBranch.OCG, tournamentFromJson(oldSaveJson("OCG")).rulesBranch)
        assertEquals(RulesBranch.TCG, tournamentFromJson(oldSaveJson("TCG")).rulesBranch)
        // No timer region at all (pre-v2.1): TCG branch, 50-minute default.
        val t = tournamentFromJson(oldSaveJson(null))
        assertEquals(RulesBranch.TCG, t.rulesBranch)
        assertEquals(50, RoundTimer.effectiveMinutes(t))
        // An explicit branch wins over a different timer region, so
        // changing timer settings can never change the scoring rules.
        val explicit = oldSaveJson("OCG").put("rulesBranch", "TCG")
        val restored = tournamentFromJson(explicit)
        assertEquals(RulesBranch.TCG, restored.rulesBranch)
        assertEquals("OCG", restored.timerRegion)
        assertEquals(40, RoundTimer.effectiveMinutes(restored))
    }

    @Test
    fun templateBranchRoundTripAndOldDefault() {
        val tpl = TournamentTemplate(name = "TCG viernes", timerRegion = "OCG",
            timerMinutes = 40, rulesBranch = RulesBranch.TCG)
        val restored = tournamentTemplateFromJson(tpl.toJson())
        assertEquals(RulesBranch.TCG, restored.rulesBranch)
        assertEquals("OCG", restored.timerRegion)
        // Old template without a branch derives it from the timer region.
        val old = JSONObject().put("name", "Old").put("timerRegion", "OCG")
        assertEquals(RulesBranch.OCG, tournamentTemplateFromJson(old).rulesBranch)
    }

    // ---------- backup / restore ----------
    @Test
    fun backupRoundTrip() {
        val ps = players("A", "B", "C", "D")
        val t = tcg(ps, listOf(Round(1, listOf(
            match(ps, 1, "A", "B", 0, 0, doubleLoss = true),
            match(ps, 2, "C", "D", 2, 1)
        ))))
        val roster = players("Kevin", "Julio")
        val templates = listOf(TournamentTemplate(name = "Viernes",
            rulesBranch = RulesBranch.OCG, timerRegion = "OCG", timerMinutes = 40))
        val text = Backup.encode(listOf(t), roster, templates, "zh", exportedAt = 123L)
        assertTrue(text.contains(Backup.FORMAT))
        val data = Backup.decode(text)
        assertNotNull(data)
        assertEquals("zh", data!!.langCode)
        assertEquals(1, data.tournaments.size)
        assertEquals(t.id, data.tournaments[0].id)
        assertEquals(RulesBranch.TCG, data.tournaments[0].rulesBranch)
        assertTrue(data.tournaments[0].rounds[0].matches[0].doubleLoss)
        assertEquals(listOf("Kevin", "Julio"), data.roster.map { it.name })
        assertEquals(1, data.templates.size)
        assertEquals(RulesBranch.OCG, data.templates[0].rulesBranch)
        // Empty backup is valid too (clean-state restore).
        val empty = Backup.decode(Backup.encode(emptyList(), emptyList(), emptyList(), "es"))
        assertNotNull(empty)
        assertTrue(empty!!.tournaments.isEmpty())
    }

    @Test
    fun backupRejectsCorruptInput() {
        assertNull(Backup.decode("not json at all"))
        assertNull(Backup.decode(""))
        assertNull(Backup.decode("""{"format":"something-else","version":1}"""))
        assertNull(Backup.decode(
            """{"format":"${Backup.FORMAT}","version":99,"tournaments":[],"roster":[],"templates":[]}"""))
        // Missing a collection.
        assertNull(Backup.decode(
            """{"format":"${Backup.FORMAT}","version":1,"tournaments":[],"templates":[]}"""))
        // Collection of the wrong type.
        assertNull(Backup.decode(
            """{"format":"${Backup.FORMAT}","version":1,"tournaments":{},"roster":[],"templates":[]}"""))
        // Tournament without an id.
        assertNull(Backup.decode(
            """{"format":"${Backup.FORMAT}","version":1,"tournaments":[{"name":"X"}],"roster":[],"templates":[]}"""))
        // Roster entry without a name.
        assertNull(Backup.decode(
            """{"format":"${Backup.FORMAT}","version":1,"tournaments":[],"roster":[{"id":"1"}],"templates":[]}"""))
    }

    // ---------- strings ----------
    @Test
    fun v22StringsExistInAllLanguages() {
        val keys = listOf(
            "rules_branch", "rules_branch_note", "double_loss", "oomw", "tiebreaker",
            "backup", "backup_note", "backup_export", "backup_share", "backup_import",
            "backup_exported", "backup_export_failed", "backup_import_confirm",
            "backup_imported", "backup_invalid"
        )
        for (lang in listOf("es", "zh", "en")) {
            for (key in keys) {
                val v = Strings.get(lang, key)
                assertNotEquals("Missing $key in $lang", key, v)
                assertTrue("Empty $key in $lang", v.isNotBlank())
            }
        }
        assertEquals("双败", Strings.get("zh", "double_loss"))
        assertEquals("Double loss", Strings.get("en", "double_loss"))
        assertEquals("Doble derrota", Strings.get("es", "double_loss"))
    }
}
