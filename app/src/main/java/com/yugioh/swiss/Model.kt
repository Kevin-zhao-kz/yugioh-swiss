package com.yugioh.swiss

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Player(val id: String = UUID.randomUUID().toString(), val name: String, val deck: String = "")

data class Match(
    val id: String = UUID.randomUUID().toString(),
    val table: Int,
    val p1Id: String,
    val p2Id: String?, // null = bye
    val bye: Boolean = false,
    val p1Games: Int = -1, // -1 = not played yet
    val p2Games: Int = -1,
    // v2.2 (TCG branch): double loss — the match did not finish in time,
    // both players lose and score 0 points. Recorded explicitly (not as a
    // 1-1 draw) with game score 0-0, so the game record is unchanged.
    // Old files default to false.
    val doubleLoss: Boolean = false
) {
    val played: Boolean get() = bye || doubleLoss || (p1Games >= 0 && p2Games >= 0)
    // winner id, null for draw / double loss / not played
    fun winnerId(): String? {
        if (bye) return p1Id
        if (doubleLoss || !played) return null
        return when {
            p1Games > p2Games -> p1Id
            p2Games > p1Games -> p2Id
            else -> null
        }
    }
}

data class Round(val number: Int, val matches: List<Match>)

// ---------- v2.0: quick-score buttons ----------
// A match card shows, for each player, "2-0" / "2-1" buttons (that player
// wins by that margin) and, in Swiss rounds, a "1-1" draw button. Each
// button maps to the games to record, so the UI never has to work out
// which side of the score a tap belongs to.
enum class QuickScore(val p1Games: Int, val p2Games: Int, val label: String, val doubleLoss: Boolean = false) {
    P1_WIN_2_0(2, 0, "2-0"),
    P1_WIN_2_1(2, 1, "2-1"),
    DRAW(1, 1, "1-1"),
    // v2.2: TCG branch replaces the draw button with double loss (0-0).
    // The chip text is the trilingual "double_loss" string, not this label.
    DOUBLE_LOSS(0, 0, "0-0", doubleLoss = true),
    P2_WIN_2_1(1, 2, "2-1"),
    P2_WIN_2_0(0, 2, "2-0")
}

// ---------- v2.2: TCG / OCG rules branch ----------
// Chosen at tournament creation and stored explicitly on the tournament,
// separately from the timer region: changing timer settings mid-tournament
// must never change the scoring rules. TCG = Win 3 / Loss 0, no draws
// (unfinished match = double loss), official tiebreakers. OCG = the
// pre-v2.2 behaviour (draws, 1/3 OMW floor, game-win % tiebreak), which
// is also the legacy default for a Tournament built without a branch.
object RulesBranch {
    const val TCG = "TCG"
    const val OCG = "OCG"
    fun normalize(value: String?, fallback: String): String = when (value) {
        TCG -> TCG
        OCG -> OCG
        else -> if (fallback == OCG) OCG else TCG
    }
}

data class Tournament(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val date: String,
    val totalRounds: Int,
    val players: List<Player> = emptyList(),
    val rounds: List<Round> = emptyList(),
    val finished: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    // Knockout stage (v1.1): 0 = not started, otherwise 2 / 4 / 8.
    val knockoutSize: Int = 0,
    val knockoutRounds: List<Round> = emptyList(),
    val knockoutDeclined: Boolean = false,
    val knockoutFinished: Boolean = false,
    // Knockout cut chosen at creation (v1.2): -1 = unset (old files: ask after Swiss),
    // 0 = no knockout, otherwise 2 / 4 / 8 / 16 / 32.
    val knockoutCut: Int = -1,
    // v1.7: knockout-only mode — no Swiss rounds at all, straight to a
    // randomly drawn bracket. Old files (field missing) default to false,
    // i.e. the existing Swiss flow.
    val knockoutOnly: Boolean = false,
    // v2.1 (item 7): players who dropped out mid-tournament. Dropped
    // players keep their played results in the standings but are excluded
    // from all later pairings. Old files default to empty.
    val droppedPlayerIds: Set<String> = emptySet(),
    // v2.1 (item 5): round timer settings. Region: "TCG" (50 min) or
    // "OCG" (40 min). Mode: "countdown" or "countup" (default countdown).
    // Minutes: 0 = use the region default; a positive value overrides it.
    val timerRegion: String = "TCG",
    val timerMode: String = "countdown",
    val timerMinutes: Int = 0,
    // v2.1 (item 10): third-place match — optional, default off. Asked
    // becomes true once the semifinal prompt was answered; thirdPlace is
    // the match between the two semifinal losers (null when not played).
    val thirdPlaceAsked: Boolean = false,
    val thirdPlace: Match? = null,
    // v2.2: rules branch chosen at creation ("TCG" / "OCG"), independent
    // of timerRegion. The constructor default is the legacy OCG behaviour
    // so pre-v2.2 code/tests keep their meaning; the creation dialogs and
    // Store always set it explicitly, and old JSON files derive it from
    // their timerRegion (see tournamentFromJson).
    val rulesBranch: String = RulesBranch.OCG
) {
    val isTcg: Boolean get() = rulesBranch == RulesBranch.TCG
    // A tournament counts as started once it has Swiss rounds OR a drawn
    // knockout bracket — for knockout-only tournaments the bracket draw is
    // the start, so players can no longer be added/removed after it.
    val started: Boolean get() = rounds.isNotEmpty() || knockoutStarted
    val knockoutStarted: Boolean get() = knockoutSize > 0
    /** The bracket may be re-drawn only before any knockout match is played.
     *  v1.8: bye matches count as played from the start (they advance
     *  automatically), so they must NOT block the re-draw — only a real
     *  scored match does. */
    val knockoutCanRedraw: Boolean
        get() = knockoutStarted && knockoutRounds.all { r -> r.matches.none { !it.bye && it.played } }
    /** All Swiss rounds generated and every match played. */
    val swissComplete: Boolean
        get() = rounds.isNotEmpty() && rounds.size >= totalRounds &&
            rounds.all { r -> r.matches.all { it.played } }
    /** Winner of the knockout final, if the knockout is finished. */
    val knockoutChampionId: String?
        get() {
            if (!knockoutFinished) return null
            val finalRound = knockoutRounds.lastOrNull() ?: return null
            return finalRound.matches.firstOrNull()?.winnerId()
        }
    /** v2.1 (item 7): players still in the tournament (not dropped). */
    val activePlayers: List<Player> get() = players.filter { it.id !in droppedPlayerIds }
    fun isDropped(playerId: String): Boolean = playerId in droppedPlayerIds
    /** v2.1 (item 10): winner of the third-place match, if played. */
    val thirdPlaceWinnerId: String? get() = thirdPlace?.winnerId()
}

fun defaultRounds(playerCount: Int): Int {
    if (playerCount < 2) return 3
    var r = 0
    var n = 1
    while (n < playerCount) { n *= 2; r++ }
    return r.coerceIn(3, 7)
}

// ---------- JSON persistence (org.json, no extra dependency) ----------
fun Tournament.toJson(): JSONObject {
    val o = JSONObject()
    o.put("id", id); o.put("name", name); o.put("date", date)
    o.put("totalRounds", totalRounds); o.put("finished", finished); o.put("createdAt", createdAt)
    val pa = JSONArray()
    players.forEach { p -> val j = JSONObject(); j.put("id", p.id); j.put("name", p.name); j.put("deck", p.deck); pa.put(j) }
    o.put("players", pa)
    o.put("rounds", roundsToJson(rounds))
    o.put("knockoutSize", knockoutSize)
    o.put("knockoutDeclined", knockoutDeclined)
    o.put("knockoutFinished", knockoutFinished)
    o.put("knockoutRounds", roundsToJson(knockoutRounds))
    o.put("knockoutCut", knockoutCut)
    o.put("knockoutOnly", knockoutOnly)
    // v2.1
    val da = JSONArray()
    droppedPlayerIds.forEach { da.put(it) }
    o.put("droppedPlayerIds", da)
    o.put("timerRegion", timerRegion)
    o.put("timerMode", timerMode)
    o.put("timerMinutes", timerMinutes)
    o.put("thirdPlaceAsked", thirdPlaceAsked)
    o.put("rulesBranch", rulesBranch)
    if (thirdPlace != null) {
        val mj = JSONObject()
        mj.put("id", thirdPlace.id); mj.put("table", thirdPlace.table)
        mj.put("p1Id", thirdPlace.p1Id); mj.put("p2Id", if (thirdPlace.p2Id == null) JSONObject.NULL else thirdPlace.p2Id)
        mj.put("bye", thirdPlace.bye); mj.put("p1Games", thirdPlace.p1Games); mj.put("p2Games", thirdPlace.p2Games)
        mj.put("doubleLoss", thirdPlace.doubleLoss)
        o.put("thirdPlace", mj)
    }
    return o
}

private fun roundsToJson(rounds: List<Round>): JSONArray {
    val ra = JSONArray()
    rounds.forEach { r ->
        val rj = JSONObject(); rj.put("number", r.number)
        val ma = JSONArray()
        r.matches.forEach { m ->
            val mj = JSONObject(); mj.put("id", m.id); mj.put("table", m.table)
            mj.put("p1Id", m.p1Id); mj.put("p2Id", if (m.p2Id == null) JSONObject.NULL else m.p2Id)
            mj.put("bye", m.bye); mj.put("p1Games", m.p1Games); mj.put("p2Games", m.p2Games)
            mj.put("doubleLoss", m.doubleLoss); ma.put(mj)
        }
        rj.put("matches", ma); ra.put(rj)
    }
    return ra
}

private fun roundsFromJson(o: JSONObject, key: String): List<Round> {
    val rounds = mutableListOf<Round>()
    val ra = o.optJSONArray(key) ?: JSONArray()
    for (i in 0 until ra.length()) {
        val rj = ra.getJSONObject(i)
        val matches = mutableListOf<Match>()
        val ma = rj.optJSONArray("matches") ?: JSONArray()
        for (k in 0 until ma.length()) {
            val mj = ma.getJSONObject(k)
            matches += Match(
                id = mj.getString("id"), table = mj.getInt("table"),
                p1Id = mj.getString("p1Id"),
                p2Id = if (mj.isNull("p2Id")) null else mj.getString("p2Id"),
                bye = mj.optBoolean("bye", false),
                p1Games = mj.optInt("p1Games", -1), p2Games = mj.optInt("p2Games", -1),
                doubleLoss = mj.optBoolean("doubleLoss", false)
            )
        }
        rounds += Round(rj.getInt("number"), matches)
    }
    return rounds
}

fun tournamentFromJson(o: JSONObject): Tournament {
    val players = mutableListOf<Player>()
    val pa = o.optJSONArray("players") ?: JSONArray()
    for (i in 0 until pa.length()) {
        val j = pa.getJSONObject(i)
        players += Player(j.getString("id"), j.getString("name"), j.optString("deck", ""))
    }
    val rounds = roundsFromJson(o, "rounds")
    val dropped = mutableSetOf<String>()
    val da = o.optJSONArray("droppedPlayerIds")
    if (da != null) for (i in 0 until da.length()) dropped += da.getString(i)
    val thirdPlace = if (o.isNull("thirdPlace")) null else o.optJSONObject("thirdPlace")?.let { mj ->
        Match(
            id = mj.getString("id"), table = mj.optInt("table", 0),
            p1Id = mj.getString("p1Id"),
            p2Id = if (mj.isNull("p2Id")) null else mj.getString("p2Id"),
            bye = mj.optBoolean("bye", false),
            p1Games = mj.optInt("p1Games", -1), p2Games = mj.optInt("p2Games", -1),
            doubleLoss = mj.optBoolean("doubleLoss", false)
        )
    }
    return Tournament(
        id = o.getString("id"), name = o.getString("name"), date = o.optString("date", ""),
        totalRounds = o.optInt("totalRounds", 3), players = players, rounds = rounds,
        finished = o.optBoolean("finished", false), createdAt = o.optLong("createdAt", 0L),
        knockoutSize = o.optInt("knockoutSize", 0),
        knockoutRounds = roundsFromJson(o, "knockoutRounds"),
        knockoutDeclined = o.optBoolean("knockoutDeclined", false),
        knockoutFinished = o.optBoolean("knockoutFinished", false),
        knockoutCut = o.optInt("knockoutCut", -1),
        knockoutOnly = o.optBoolean("knockoutOnly", false),
        droppedPlayerIds = dropped,
        timerRegion = o.optString("timerRegion", "TCG"),
        timerMode = o.optString("timerMode", "countdown"),
        timerMinutes = o.optInt("timerMinutes", 0),
        thirdPlaceAsked = o.optBoolean("thirdPlaceAsked", false),
        thirdPlace = thirdPlace,
        // v2.2: old files have no branch — derive it from the timer
        // region they were created with.
        rulesBranch = RulesBranch.normalize(
            if (o.has("rulesBranch")) o.optString("rulesBranch", "") else null,
            o.optString("timerRegion", "TCG")
        )
    )
}

// ---------- v2.1 (item 12): tournament templates ----------
// A saved tournament setup: format, rounds, knockout cut and timer
// defaults. Templates live in templates.json (see Store).
data class TournamentTemplate(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val knockoutOnly: Boolean = false,
    val totalRounds: Int = 0, // 0 = auto
    val knockoutCut: Int = 8,
    val timerRegion: String = "TCG",
    val timerMode: String = "countdown",
    val timerMinutes: Int = 50,
    // v2.2: rules branch saved with the template. Defaults to the timer
    // region, which is how pre-v2.2 templates behaved.
    val rulesBranch: String = timerRegion
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id); o.put("name", name); o.put("knockoutOnly", knockoutOnly)
        o.put("totalRounds", totalRounds); o.put("knockoutCut", knockoutCut)
        o.put("timerRegion", timerRegion); o.put("timerMode", timerMode)
        o.put("timerMinutes", timerMinutes)
        o.put("rulesBranch", rulesBranch)
        return o
    }
}

fun tournamentTemplateFromJson(o: JSONObject): TournamentTemplate = TournamentTemplate(
    id = o.optString("id", UUID.randomUUID().toString()),
    name = o.optString("name", ""),
    knockoutOnly = o.optBoolean("knockoutOnly", false),
    totalRounds = o.optInt("totalRounds", 0),
    knockoutCut = o.optInt("knockoutCut", 8),
    timerRegion = o.optString("timerRegion", "TCG"),
    timerMode = o.optString("timerMode", "countdown"),
    timerMinutes = o.optInt("timerMinutes", 50),
    rulesBranch = RulesBranch.normalize(
        if (o.has("rulesBranch")) o.optString("rulesBranch", "") else null,
        o.optString("timerRegion", "TCG")
    )
)

/** Valid knockout cut sizes for a given player count (powers of two, 2..32). */
fun validCutSizes(playerCount: Int): List<Int> =
    listOf(2, 4, 8, 16, 32).filter { it <= playerCount }

/** Largest valid bracket for a requested cut and player count (0 if none fits). */
fun clampCut(requested: Int, playerCount: Int): Int {
    if (requested <= 0) return 0
    return validCutSizes(playerCount).filter { it <= requested }.maxOrNull() ?: 0
}

// ---------- v1.5: pure result application (unit-testable) ----------
// v1.4 bug: score taps used the STALE Tournament captured when the view was
// built, so each tap overwrote the stored tournament from the stale base and
// only the last tapped score survived. The fix is to always apply a result to
// the FRESH tournament (re-fetched from the store) — these pure helpers make
// that application explicit and testable: applying them in sequence, each
// time to the result of the previous application, keeps every score.
/** Returns [t] with one Swiss match result set (bye matches are untouched). */
fun withResult(t: Tournament, roundNumber: Int, matchId: String, p1Games: Int, p2Games: Int, doubleLoss: Boolean = false): Tournament {
    val rounds = t.rounds.map { r ->
        if (r.number != roundNumber) r
        else r.copy(matches = r.matches.map { m ->
            if (m.id == matchId && !m.bye) {
                // v2.2: a double loss is stored as 0-0 + the flag; recording
                // any normal score clears the flag, so results stay editable
                // to and from double loss.
                if (doubleLoss) m.copy(p1Games = 0, p2Games = 0, doubleLoss = true)
                else m.copy(p1Games = p1Games, p2Games = p2Games, doubleLoss = false)
            } else m
        })
    }
    return t.copy(rounds = rounds)
}

/** Returns [t] with one knockout match result set (bye matches are untouched). */
fun withKnockoutResult(t: Tournament, roundNumber: Int, matchId: String, p1Games: Int, p2Games: Int): Tournament {
    val rounds = t.knockoutRounds.map { r ->
        if (r.number != roundNumber) r
        else r.copy(matches = r.matches.map { m ->
            if (m.id == matchId && !m.bye) m.copy(p1Games = p1Games, p2Games = p2Games, doubleLoss = false) else m
        })
    }
    return t.copy(knockoutRounds = rounds)
}

/** Roster helper (pure, unit-testable): add a player to the saved roster, deduped by name. */
fun addToRoster(roster: List<Player>, name: String, deck: String): List<Player> {
    val clean = name.trim()
    if (clean.isEmpty()) return roster
    if (roster.any { it.name.equals(clean, ignoreCase = true) }) return roster
    return roster + Player(name = clean, deck = deck.trim())
}
