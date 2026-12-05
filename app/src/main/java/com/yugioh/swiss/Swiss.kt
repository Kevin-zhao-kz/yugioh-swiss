package com.yugioh.swiss

import kotlin.math.max
import kotlin.random.Random

data class StandingRow(
    val player: Player,
    val points: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int,
    val gameWins: Int,
    val gameLosses: Int,
    val omw: Double // opponents' match-win % (0..1)
) {
    val matchesPlayed: Int get() = wins + draws + losses
    val gameWinPct: Double get() = if (gameWins + gameLosses == 0) 0.0 else gameWins.toDouble() / (gameWins + gameLosses)
}

object Swiss {
    /** Points / W-D-L / games, ignoring byes for game stats. Bye = 3 points, counts as a win. */
    fun computeStandings(t: Tournament): List<StandingRow> {
        val byId = t.players.associateBy { it.id }
        data class Acc(var pts: Int = 0, var w: Int = 0, var d: Int = 0, var l: Int = 0, var gw: Int = 0, var gl: Int = 0)
        val acc = t.players.associate { it.id to Acc() }.toMutableMap()
        val opponents = t.players.associate { it.id to mutableListOf<String>() }.toMutableMap()
        for (round in t.rounds) {
            for (m in round.matches) {
                if (m.bye) {
                    val a = acc[m.p1Id] ?: continue
                    a.pts += 3; a.w += 1
                    continue
                }
                val p2 = m.p2Id ?: continue
                if (!m.played) continue
                val a1 = acc[m.p1Id] ?: continue
                val a2 = acc[p2] ?: continue
                opponents[m.p1Id]?.add(p2); opponents[p2]?.add(m.p1Id)
                a1.gw += m.p1Games; a1.gl += m.p2Games
                a2.gw += m.p2Games; a2.gl += m.p1Games
                when {
                    m.p1Games > m.p2Games -> { a1.pts += 3; a1.w++; a2.l++ }
                    m.p2Games > m.p1Games -> { a2.pts += 3; a2.w++; a1.l++ }
                    else -> { a1.pts += 1; a2.pts += 1; a1.d++; a2.d++ }
                }
            }
        }
        // Opponent match-win % with the usual 1/3 floor.
        fun oppMw(pid: String): Double {
            val a = acc[pid] ?: return 0.0
            val played = a.w + a.d + a.l
            if (played == 0) return 0.0
            // match-win % from points, excluding bye wins: recompute from opponents' W/D/L is
            // approximated by points/ (3*played); bye inflates it, so use wins+draws only.
            val mw = (a.w * 3.0 + a.d) / (3.0 * played)
            return max(mw, 1.0 / 3.0)
        }
        return t.players.map { p ->
            val a = acc[p.id]!!
            val opps = opponents[p.id] ?: emptyList()
            val omw = if (opps.isEmpty()) 0.0 else opps.map { oppMw(it) }.average()
            StandingRow(p, a.pts, a.w, a.d, a.l, a.gw, a.gl, omw)
        }.sortedWith(
            compareByDescending<StandingRow> { it.points }
                .thenByDescending { it.omw }
                .thenByDescending { it.gameWinPct }
                .thenBy { it.player.name }
        )
    }

    fun hasPlayed(t: Tournament, a: String, b: String): Boolean {
        return t.rounds.any { r -> r.matches.any { m ->
            !m.bye && ((m.p1Id == a && m.p2Id == b) || (m.p1Id == b && m.p2Id == a))
        } }
    }

    fun hadBye(t: Tournament, pid: String): Boolean {
        return t.rounds.any { r -> r.matches.any { m -> m.bye && m.p1Id == pid } }
    }

    /** Generate pairings for [roundNumber]. First round is random; later rounds pair by score. */
    fun generatePairings(t: Tournament, roundNumber: Int, random: Random = Random.Default): List<Match> {
        val standings = computeStandings(t)
        val ordered = if (roundNumber == 1) {
            standings.map { it.player }.shuffled(random)
        } else {
            standings.map { it.player }
        }
        val pool = ordered.toMutableList()
        val matches = mutableListOf<Match>()
        var table = 1
        if (pool.size % 2 == 1) {
            // Lowest-ranked player without a bye gets the bye.
            val byePlayer = ordered.asReversed().firstOrNull { !hadBye(t, it.id) } ?: ordered.last()
            pool.remove(byePlayer)
            matches += Match(table = table++, p1Id = byePlayer.id, p2Id = null, bye = true)
        }
        while (pool.size >= 2) {
            val first = pool.removeAt(0)
            // Prefer same-points, no rematch; then no rematch; then anyone.
            val firstPts = standings.first { it.player.id == first.id }.points
            var idx = pool.indexOfFirst { cand ->
                standings.first { it.player.id == cand.id }.points == firstPts && !hasPlayed(t, first.id, cand.id)
            }
            if (idx < 0) idx = pool.indexOfFirst { !hasPlayed(t, first.id, it.id) }
            if (idx < 0) idx = 0
            val second = pool.removeAt(idx)
            matches += Match(table = table++, p1Id = first.id, p2Id = second.id)
        }
        return matches
    }
}

/** Single-elimination bracket seeded from final Swiss standings (pure, unit-testable). */
object Knockout {
    /** Number of knockout rounds for a bracket size (log2). */
    fun totalRoundsFor(size: Int): Int {
        var n = 0
        var p = 1
        while (p < size) { p *= 2; n++ }
        return n
    }

    /** Stage label key for a knockout round index (0-based) given the bracket size. */
    fun stageKey(size: Int, roundIndex: Int): String {
        val totalRounds = totalRoundsFor(size).coerceAtLeast(1)
        val fromFinal = totalRounds - 1 - roundIndex
        return when (fromFinal) {
            0 -> "final"
            1 -> "semifinal"
            2 -> "quarterfinal"
            3 -> "round_of_16"
            else -> "round_of_32"
        }
    }

    /** First-round matches: 1st vs last, 2nd vs second-last, ... */
    fun seedMatches(orderedPlayers: List<Player>): List<Match> {
        val matches = mutableListOf<Match>()
        var table = 1
        var i = 0
        var j = orderedPlayers.size - 1
        while (i < j) {
            matches += Match(table = table++, p1Id = orderedPlayers[i].id, p2Id = orderedPlayers[j].id)
            i++; j--
        }
        return matches
    }

    /** Next round from the previous round's winners (in table order): 1st winner vs last winner, etc. */
    fun nextRoundMatches(previous: Round, byId: Map<String, Player>): List<Match> {
        val winners = previous.matches.mapNotNull { it.winnerId()?.let { id -> byId[id] } }
        return seedMatches(winners)
    }

    /** Champion: winner of the single match in the last round, once it is played. */
    fun championId(t: Tournament): String? {
        if (t.knockoutRounds.isEmpty()) return null
        val last = t.knockoutRounds.last()
        if (last.matches.size != 1) return null
        return last.matches.first().winnerId()
    }
}
