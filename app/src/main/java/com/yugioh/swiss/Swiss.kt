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
    val omw: Double, // opponents' match-win % (0..1)
    // v2.2 (TCG tiebreakers): opponents' opponents' match-win % and the
    // sum of squares of the round numbers this player lost in.
    val oomw: Double = 0.0,
    val lostRoundSquares: Int = 0
) {
    val matchesPlayed: Int get() = wins + draws + losses
    val gameWinPct: Double get() = if (gameWins + gameLosses == 0) 0.0 else gameWins.toDouble() / (gameWins + gameLosses)
    /** v2.0: tiebreak numbers shown in the standings row: OMW% and game record "GW-GL". */
    val omwPct: Int get() = (omw * 100).toInt()
    val oomwPct: Int get() = (oomw * 100).toInt()
    val gameRecord: String get() = "$gameWins-$gameLosses"
    /** v2.2: official TCG composite tiebreaker AABBBCCCDDD — points,
     *  OMW% and OOMW% to one decimal (72.6% -> 726), lost-round squares. */
    val tiebreakerNumber: String get() = "%02d%03d%03d%03d".format(
        points,
        kotlin.math.round(omw * 1000).toInt(),
        kotlin.math.round(oomw * 1000).toInt(),
        lostRoundSquares
    )
}

object Swiss {
    /** Points / W-D-L / games, ignoring byes for game stats. Bye = 3 points, counts as a win.
     *
     *  v2.2 branches:
     *  - TCG: Win 3 / Loss 0, no draws (a double-loss match gives both
     *    players 0 points and a loss). Tiebreakers in order: total points,
     *    OMW%, OOMW%, sum of squares of lost round numbers (losing rounds
     *    2 and 7 = 53). No game-win %, no 1/3 floor. An opponent's
     *    match-win % is the match points they earned in NON-BYE matches
     *    divided by 3 x non-bye matches played (a bye is 3 points and a
     *    win in the standings, but is excluded from both the numerator and
     *    the denominator; an opponent with no non-bye matches counts as
     *    0%). OOMW% is the average of the opponents' OMW%. Dropped
     *    players' played results still count. A legacy 1-1 recorded before
     *    v2.2 still scores as a draw — the TCG UI simply never offers it.
     *  - OCG: exactly the pre-v2.2 behaviour — Win 3 / Draw 1 / Loss 0,
     *    OMW% with the 1/3 floor, then game-win %. */
    fun computeStandings(t: Tournament): List<StandingRow> {
        data class Acc(
            var pts: Int = 0, var w: Int = 0, var d: Int = 0, var l: Int = 0,
            var gw: Int = 0, var gl: Int = 0,
            var nonByePts: Int = 0, var nonByePlayed: Int = 0,
            var lostSquares: Int = 0
        )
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
                a1.nonByePlayed++; a2.nonByePlayed++
                if (m.doubleLoss) {
                    // Both lose, 0 points, game record unchanged (0-0), and
                    // the round counts as a lost round for both.
                    a1.l++; a2.l++
                    a1.lostSquares += round.number * round.number
                    a2.lostSquares += round.number * round.number
                    continue
                }
                a1.gw += m.p1Games; a1.gl += m.p2Games
                a2.gw += m.p2Games; a2.gl += m.p1Games
                when {
                    m.p1Games > m.p2Games -> {
                        a1.pts += 3; a1.nonByePts += 3; a1.w++; a2.l++
                        a2.lostSquares += round.number * round.number
                    }
                    m.p2Games > m.p1Games -> {
                        a2.pts += 3; a2.nonByePts += 3; a2.w++; a1.l++
                        a1.lostSquares += round.number * round.number
                    }
                    else -> {
                        a1.pts += 1; a2.pts += 1; a1.nonByePts += 1; a2.nonByePts += 1
                        a1.d++; a2.d++
                    }
                }
            }
        }
        val isTcg = t.isTcg
        // One player's match-win %, as used for their opponents' OMW%.
        fun matchWinPct(pid: String): Double {
            val a = acc[pid] ?: return 0.0
            return if (isTcg) {
                // TCG: non-bye match points / (3 x non-bye matches), no floor.
                if (a.nonByePlayed == 0) 0.0 else a.nonByePts.toDouble() / (3.0 * a.nonByePlayed)
            } else {
                // OCG (pre-v2.2, unchanged): points rate over all played
                // matches (bye win included), with the usual 1/3 floor.
                val played = a.w + a.d + a.l
                if (played == 0) 0.0 else max((a.w * 3.0 + a.d) / (3.0 * played), 1.0 / 3.0)
            }
        }
        val omwById = t.players.associate { p ->
            val opps = opponents[p.id] ?: emptyList()
            p.id to if (opps.isEmpty()) 0.0 else opps.map { matchWinPct(it) }.average()
        }
        val rows = t.players.map { p ->
            val a = acc[p.id]!!
            val opps = opponents[p.id] ?: emptyList()
            val oomw = if (opps.isEmpty()) 0.0 else opps.map { omwById[it] ?: 0.0 }.average()
            StandingRow(p, a.pts, a.w, a.d, a.l, a.gw, a.gl, omwById[p.id] ?: 0.0, oomw, a.lostSquares)
        }
        return if (isTcg) {
            // OMW%/OOMW% compare at the official one-decimal precision
            // (the BBB/CCC digits), so near-identical averages tie and
            // fall through to the next component.
            rows.sortedWith(
                compareByDescending<StandingRow> { it.points }
                    .thenByDescending { kotlin.math.round(it.omw * 1000) }
                    .thenByDescending { kotlin.math.round(it.oomw * 1000) }
                    .thenByDescending { it.lostRoundSquares }
                    .thenBy { it.player.name }
            )
        } else {
            rows.sortedWith(
                compareByDescending<StandingRow> { it.points }
                    .thenByDescending { it.omw }
                    .thenByDescending { it.gameWinPct }
                    .thenBy { it.player.name }
            )
        }
    }

    fun hasPlayed(t: Tournament, a: String, b: String): Boolean {
        return t.rounds.any { r -> r.matches.any { m ->
            !m.bye && ((m.p1Id == a && m.p2Id == b) || (m.p1Id == b && m.p2Id == a))
        } }
    }

    fun hadBye(t: Tournament, pid: String): Boolean {
        return t.rounds.any { r -> r.matches.any { m -> m.bye && m.p1Id == pid } }
    }

    /** Generate pairings for [roundNumber]. First round is random; later rounds pair by score.
     *  v2.1 (item 7): dropped players are excluded from the pool entirely —
     *  they keep their played results in the standings but never get paired
     *  again. The bye rule then works on the remaining (active) players, so
     *  an odd active count still leaves at most one bye. */
    fun generatePairings(t: Tournament, roundNumber: Int, random: Random = Random.Default): List<Match> {
        val standings = computeStandings(t).filter { !t.isDropped(it.player.id) }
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

    // ---------- v2.1 (item 9): manual pairing adjustment ----------
    /** Result of swapping two players' opponents in a round. */
    data class SwapResult(val matches: List<Match>, val createsRematch: Boolean)

    /** Swap the opponents of [playerAId] and [playerBId] in [roundNumber]:
     *  A takes B's opponent and B takes A's. Returns null when either
     *  player is not in a real (non-bye) match in that round, or when both
     *  are in the same match. [createsRematch] is true when the swap would
     *  pair two players who already played each other — the UI warns about
     *  it but still allows the swap after confirmation. */
    fun swapOpponents(t: Tournament, roundNumber: Int, playerAId: String, playerBId: String): SwapResult? {
        if (playerAId == playerBId) return null
        val round = t.rounds.firstOrNull { it.number == roundNumber } ?: return null
        val matchA = round.matches.firstOrNull { !it.bye && (it.p1Id == playerAId || it.p2Id == playerAId) } ?: return null
        val matchB = round.matches.firstOrNull { !it.bye && (it.p1Id == playerBId || it.p2Id == playerBId) } ?: return null
        if (matchA.id == matchB.id) return null
        val oppA = if (matchA.p1Id == playerAId) matchA.p2Id else matchA.p1Id
        val oppB = if (matchB.p1Id == playerBId) matchB.p2Id else matchB.p1Id
        if (oppA == null || oppB == null) return null
        val newA = if (matchA.p1Id == playerAId) matchA.copy(p2Id = oppB) else matchA.copy(p1Id = oppB)
        val newB = if (matchB.p1Id == playerBId) matchB.copy(p2Id = oppA) else matchB.copy(p1Id = oppA)
        val matches = round.matches.map { when (it.id) {
            matchA.id -> newA
            matchB.id -> newB
            else -> it
        } }
        // A rematch is only a problem against an opponent from an EARLIER
        // round: hasPlayed also sees the current round, but the current
        // round is unplayed when swaps are allowed, and A/B's current
        // opponents are oppA/oppB, not each other — so a hit here means a
        // real earlier-round rematch.
        val rematch = hasPlayed(t, playerAId, oppB) || hasPlayed(t, playerBId, oppA)
        return SwapResult(matches, rematch)
    }

    /** Returns [t] with the two players' opponents swapped in [roundNumber],
     *  or null when the swap is not possible (see swapOpponents). */
    fun withSwappedPairing(t: Tournament, roundNumber: Int, playerAId: String, playerBId: String): Tournament? {
        val swap = swapOpponents(t, roundNumber, playerAId, playerBId) ?: return null
        val rounds = t.rounds.map { r -> if (r.number == roundNumber) r.copy(matches = swap.matches) else r }
        return t.copy(rounds = rounds)
    }
}

/** Round timer helpers (v2.1, item 5) — pure and unit-testable. */
object RoundTimer {
    const val REGION_TCG = "TCG"
    const val REGION_OCG = "OCG"
    const val MODE_COUNTDOWN = "countdown"
    const val MODE_COUNTUP = "countup"

    /** Official Swiss round length: TCG 50 min (policy v2.5), OCG 40 min. */
    fun defaultMinutesForRegion(region: String): Int = if (region == REGION_OCG) 40 else 50

    /** The duration a tournament actually uses: its own setting when set,
     *  otherwise its region default. */
    fun effectiveMinutes(t: Tournament): Int =
        if (t.timerMinutes > 0) t.timerMinutes else defaultMinutesForRegion(t.timerRegion)

    fun durationMillis(t: Tournament): Long = effectiveMinutes(t) * 60_000L

    /** "MM:SS" for the timer display. Countdown shows the time left
     *  (clamped at 00:00); count-up shows the elapsed time (it may run past
     *  the duration). */
    fun format(elapsedMillis: Long, mode: String, durationMillis: Long): String {
        val shown = if (mode == MODE_COUNTUP) elapsedMillis.coerceAtLeast(0L)
            else (durationMillis - elapsedMillis).coerceAtLeast(0L)
        val totalSeconds = shown / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return "%d:%02d".format(minutes, seconds)
    }

    /** True once a countdown timer has run out. */
    fun isExpired(elapsedMillis: Long, mode: String, durationMillis: Long): Boolean =
        mode != MODE_COUNTUP && elapsedMillis >= durationMillis

    /** Whether a posted tick runnable should keep going: only while it is
     *  still the current tick, its view is still attached, the displayed
     *  timer card is for the same tournament+round it ticks for, and that
     *  timer is running. A stale tick (e.g. the previous round's, after a
     *  new round was generated) stops instead of writing old time into the
     *  new round's card. */
    fun shouldKeepTicking(isCurrentTick: Boolean, displayKey: String?, tickKey: String, viewAttached: Boolean, running: Boolean): Boolean =
        isCurrentTick && viewAttached && displayKey == tickKey && running
}

/** Key for the runtime-only timer state: one timer per tournament +
 *  round, so generating a new round starts a fresh timer. Knockout
 *  tournaments key on their latest bracket round. */
fun timerKeyFor(t: Tournament): String {
    val roundNo = if (t.knockoutStarted) t.knockoutRounds.lastOrNull()?.number ?: 0
        else t.rounds.lastOrNull()?.number ?: 0
    return "${t.id}#$roundNo"
}

/** Share text (v2.1, item 6) — the formatted standings a user sends to a
 *  group. Rows look like "1. Kevin - 9 pts (4-2) OMW% 66.7%". */
fun formatStandingsText(t: Tournament, standings: List<StandingRow>, lang: String): String {
    val sb = StringBuilder()
    sb.append(Strings.get(lang, "share_standings_title")).append("\n")
    val roundNo = t.rounds.maxOfOrNull { it.number } ?: 0
    val info = if (t.date.isNotBlank() && roundNo > 0)
        "${t.date} · ${Strings.format(lang, "share_round_label", roundNo)}"
    else if (t.date.isNotBlank()) t.date
    else if (roundNo > 0) Strings.format(lang, "share_round_label", roundNo)
    else ""
    if (info.isNotBlank()) sb.append(info).append("\n")
    sb.append("\n")
    standings.forEachIndexed { i, r ->
        val dropped = if (t.isDropped(r.player.id)) " ${Strings.get(lang, "dropped_suffix")}" else ""
        val extra = if (t.isTcg) " ${Strings.get(lang, "oomw")} ${r.oomwPct}% ${Strings.get(lang, "tiebreaker")} ${r.tiebreakerNumber}" else ""
        sb.append("${i + 1}. ${r.player.name}$dropped - ${r.points} ${Strings.get(lang, "points")} (${r.gameRecord}) ${Strings.get(lang, "omw")} ${r.omwPct}%$extra\n")
    }
    return sb.toString().trimEnd()
}

/** Knockout W-L record per player (item 6 share text for knockout-only
 *  tournaments, and the KO standings table). Byes are not wins. */
fun koRecords(t: Tournament): Map<String, Pair<Int, Int>> {
    val wins = mutableMapOf<String, Int>()
    val losses = mutableMapOf<String, Int>()
    for (round in t.knockoutRounds) for (m in round.matches) {
        if (m.bye || !m.played) continue
        val w = m.winnerId() ?: continue
        val loser = if (w == m.p1Id) m.p2Id else m.p1Id
        wins[w] = (wins[w] ?: 0) + 1
        if (loser != null) losses[loser] = (losses[loser] ?: 0) + 1
    }
    return t.players.associate { it.id to ((wins[it.id] ?: 0) to (losses[it.id] ?: 0)) }
}

fun formatKoStandingsText(t: Tournament, lang: String): String {
    val records = koRecords(t)
    val ordered = t.players.sortedWith(
        compareByDescending<Player> { records[it.id]?.first ?: 0 }
            .thenBy { records[it.id]?.second ?: 0 }
            .thenBy { it.name }
    )
    val sb = StringBuilder()
    sb.append(Strings.get(lang, "share_ko_title")).append("\n")
    if (t.date.isNotBlank()) sb.append(t.date).append("\n")
    sb.append("\n")
    ordered.forEachIndexed { i, p ->
        val rec = records[p.id] ?: (0 to 0)
        val dropped = if (t.isDropped(p.id)) " ${Strings.get(lang, "dropped_suffix")}" else ""
        sb.append("${i + 1}. ${p.name}$dropped - ${rec.first}${Strings.get(lang, "wins")} • ${rec.second}${Strings.get(lang, "losses")}\n")
    }
    return sb.toString().trimEnd()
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

    // ---------- v1.7: knockout-only mode (random draw) ----------
    // No Swiss standings exist to seed from, so each round is drawn at
    // random.
    // v1.9: EVERY round is re-paired — as many players as possible play
    // each round; only ONE player gets a bye when the remaining count is
    // odd. (v1.8 padded the bracket UP to the next power of two, so 5
    // players meant 3 byes in round 1 and only 2 players playing while 3
    // watched — friends ended up watching.) The Swiss-to-KO bracket still
    // uses the fixed power-of-two seeding (seedMatches / nextRoundMatches)
    // — no byes are needed there, so clampCut is untouched.
    /** One round of a random draw: shuffle, pair 1st vs last; if the count
     *  is odd, one player (the last drawn) gets a bye — the bye match is
     *  the LAST match of the round, so real matches come first. Empty
     *  below 2 players. */
    fun drawRound(players: List<Player>, random: Random = Random.Default): List<Match> {
        if (players.size < 2) return emptyList()
        val shuffled = players.shuffled(random)
        val matches = mutableListOf<Match>()
        var table = 1
        val paired = if (shuffled.size % 2 == 1) shuffled.dropLast(1) else shuffled
        var i = 0
        var j = paired.size - 1
        while (i < j) {
            matches += Match(table = table++, p1Id = paired[i].id, p2Id = paired[j].id)
            i++; j--
        }
        if (shuffled.size % 2 == 1) {
            matches += Match(table = table, p1Id = shuffled.last().id, p2Id = null, bye = true)
        }
        return matches
    }

    /** Next round for a knockout-only tournament: the previous round's
     *  winners (in table order) are re-drawn at random — same pairing rule
     *  as drawRound, so an odd winner count leaves exactly one bye. The
     *  bye is drawn AFTER the previous round is fully scored, so it can
     *  never be known earlier. */
    fun nextKoOnlyRound(previous: Round, byId: Map<String, Player>, random: Random = Random.Default): List<Match> {
        val winners = previous.matches.mapNotNull { it.winnerId()?.let { id -> byId[id] } }
        return drawRound(winners, random)
    }

    /** Re-draw the first round from its current participants (same players,
     *  new random pairing — including who gets the bye). Used before any
     *  knockout match has been played. */
    fun redrawBracket(firstRound: Round, byId: Map<String, Player>, random: Random = Random.Default): List<Match> {
        val participants = firstRound.matches.flatMap { listOfNotNull(it.p1Id, it.p2Id) }
            .mapNotNull { byId[it] }
        return drawRound(participants, random)
    }

    /** Champion: winner of the single match in the last round, once it is played. */
    fun championId(t: Tournament): String? {
        if (t.knockoutRounds.isEmpty()) return null
        val last = t.knockoutRounds.last()
        if (last.matches.size != 1) return null
        return last.matches.first().winnerId()
    }

    // ---------- v2.1 (item 10): third-place match ----------
    /** Losers of the semifinal round: the last knockout round when it has
     *  exactly 2 real matches, both played. Empty in every other case
     *  (not at the semifinal yet, a match unplayed, or a bye in the round). */
    fun semifinalLosers(t: Tournament, byId: Map<String, Player>): List<Player> {
        val last = t.knockoutRounds.lastOrNull() ?: return emptyList()
        if (last.matches.size != 2) return emptyList()
        if (last.matches.any { it.bye || !it.played }) return emptyList()
        val losers = mutableListOf<Player>()
        for (m in last.matches) {
            val w = m.winnerId() ?: return emptyList()
            val loserId = if (w == m.p1Id) m.p2Id else m.p1Id
            val loser = loserId?.let { byId[it] } ?: return emptyList()
            losers += loser
        }
        return losers
    }

    /** The third-place match between the two semifinal losers. */
    fun thirdPlaceMatch(loser1: Player, loser2: Player): Match =
        Match(table = 0, p1Id = loser1.id, p2Id = loser2.id)
}

/**
 * Bracket (对阵图) geometry, pure and unit-testable. All values are in dp.
 * Every match card has the same fixed height [cardH] and the gap between
 * cards in the first round is [gap]. Round r's pitch doubles each round, so
 * a match is always vertically centred on its two feeder matches:
 * centre(r, i) is the midpoint of centre(r-1, 2i) and centre(r-1, 2i+1).
 */
object BracketLayout {
    const val CARD_H = 92
    const val GAP = 12
    const val COLUMN_W = 170
    const val CONNECTOR_W = 20
    const val HEADER_H = 30

    /** Number of matches in round [roundIndex] (0-based) of a [size] bracket. */
    fun matchesInRound(size: Int, roundIndex: Int): Int {
        var n = size / 2
        repeat(roundIndex) { n /= 2 }
        return n.coerceAtLeast(1)
    }

    /** Total height of a bracket column (the match area, header excluded). */
    fun columnHeight(size: Int, cardH: Int = CARD_H, gap: Int = GAP): Int {
        val unit = cardH + gap
        return (size / 2) * unit - gap
    }

    /** Vertical centre of match [matchIndex] in round [roundIndex]. */
    fun matchCenter(roundIndex: Int, matchIndex: Int, cardH: Int = CARD_H, gap: Int = GAP): Int {
        val pitch = (cardH + gap) * (1 shl roundIndex)
        // Cards sit at tops 0, pitch, 2*pitch, ... in round 0, so a card's
        // centre is pitch/2 - gap/2 into its slot; each later round's pitch
        // doubles, which keeps every match centred on its two feeders.
        return (2 * matchIndex + 1) * pitch / 2 - gap / 2
    }

    /** Top edge of match [matchIndex] in round [roundIndex]. */
    fun matchTop(roundIndex: Int, matchIndex: Int, cardH: Int = CARD_H, gap: Int = GAP): Int =
        matchCenter(roundIndex, matchIndex, cardH, gap) - cardH / 2

    /** (feeder1Centre, feeder2Centre, targetCentre) for the connector into
     *  match [matchIndex] of round [roundIndex] (roundIndex >= 1). */
    fun connectorYs(roundIndex: Int, matchIndex: Int, cardH: Int = CARD_H, gap: Int = GAP): Triple<Int, Int, Int> {
        val y1 = matchCenter(roundIndex - 1, matchIndex * 2, cardH, gap)
        val y2 = matchCenter(roundIndex - 1, matchIndex * 2 + 1, cardH, gap)
        val yt = matchCenter(roundIndex, matchIndex, cardH, gap)
        return Triple(y1, y2, yt)
    }

    // ---------- v1.9: dynamic (re-paired) bracket for knockout-only ----------
    // Round sizes are NOT fixed powers of two: every round pairs as many
    // remaining players as possible, with at most one bye (odd count).
    // Round r's card count is ceil(players at round r / 2); the bye card
    // (if any) is the LAST card of the round. A round r+1 real match is
    // centred on its two feeder cards (2i, 2i+1) of round r; a bye card
    // sits at the same height as its feeder (the last card of round r) —
    // the bye player simply stays in place while the others play.
    /** Card counts per round for a [playerCount]-player dynamic bracket,
     *  e.g. 5 -> [3, 2, 1], 6 -> [3, 2, 1], 9 -> [5, 3, 2, 1]. */
    fun dynamicRoundCounts(playerCount: Int): List<Int> {
        if (playerCount < 2) return emptyList()
        val counts = mutableListOf<Int>()
        var n = playerCount
        while (true) {
            val cards = (n + 1) / 2
            counts += cards
            if (cards == 1) break
            n = cards
        }
        return counts
    }

    /** Whether round [roundIndex] has a bye card (always the last card). */
    fun dynamicRoundHasBye(playerCount: Int, roundIndex: Int, counts: List<Int>): Boolean {
        val remaining = if (roundIndex == 0) playerCount else counts[roundIndex - 1]
        return remaining % 2 == 1
    }

    /** Vertical centre of match [matchIndex] in round [roundIndex]. */
    fun dynamicMatchCenter(counts: List<Int>, playerCount: Int, roundIndex: Int, matchIndex: Int, cardH: Int = CARD_H, gap: Int = GAP): Int {
        if (roundIndex == 0) return matchIndex * (cardH + gap) + cardH / 2
        val prev = roundIndex - 1
        val isBye = dynamicRoundHasBye(playerCount, roundIndex, counts) && matchIndex == counts[roundIndex] - 1
        return if (isBye) {
            dynamicMatchCenter(counts, playerCount, prev, counts[prev] - 1, cardH, gap)
        } else {
            (dynamicMatchCenter(counts, playerCount, prev, matchIndex * 2, cardH, gap) +
                dynamicMatchCenter(counts, playerCount, prev, matchIndex * 2 + 1, cardH, gap)) / 2
        }
    }

    /** Top edge of match [matchIndex] in round [roundIndex]. */
    fun dynamicMatchTop(counts: List<Int>, playerCount: Int, roundIndex: Int, matchIndex: Int, cardH: Int = CARD_H, gap: Int = GAP): Int =
        dynamicMatchCenter(counts, playerCount, roundIndex, matchIndex, cardH, gap) - cardH / 2

    /** Total height of a dynamic bracket column (the match area). */
    fun dynamicColumnHeight(counts: List<Int>, playerCount: Int, cardH: Int = CARD_H, gap: Int = GAP): Int {
        var maxBottom = 0
        for (r in counts.indices) for (i in 0 until counts[r]) {
            maxBottom = maxOf(maxBottom, dynamicMatchCenter(counts, playerCount, r, i, cardH, gap) + cardH / 2)
        }
        return maxBottom
    }

    /** (feeder1Centre, feeder2Centre, targetCentre) for the connector into
     *  match [matchIndex] of round [roundIndex] (roundIndex >= 1). For a
     *  bye card all three are the feeder's centre (a straight line). */
    fun dynamicConnectorYs(counts: List<Int>, playerCount: Int, roundIndex: Int, matchIndex: Int, cardH: Int = CARD_H, gap: Int = GAP): Triple<Int, Int, Int> {
        val prev = roundIndex - 1
        val isBye = dynamicRoundHasBye(playerCount, roundIndex, counts) && matchIndex == counts[roundIndex] - 1
        val (y1, y2) = if (isBye) {
            val y = dynamicMatchCenter(counts, playerCount, prev, counts[prev] - 1, cardH, gap)
            y to y
        } else {
            dynamicMatchCenter(counts, playerCount, prev, matchIndex * 2, cardH, gap) to
                dynamicMatchCenter(counts, playerCount, prev, matchIndex * 2 + 1, cardH, gap)
        }
        val yt = dynamicMatchCenter(counts, playerCount, roundIndex, matchIndex, cardH, gap)
        return Triple(y1, y2, yt)
    }
}
