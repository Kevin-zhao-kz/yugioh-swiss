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
    val p2Games: Int = -1
) {
    val played: Boolean get() = bye || (p1Games >= 0 && p2Games >= 0)
    // winner id, null for draw / not played
    fun winnerId(): String? {
        if (bye) return p1Id
        if (!played) return null
        return when {
            p1Games > p2Games -> p1Id
            p2Games > p1Games -> p2Id
            else -> null
        }
    }
}

data class Round(val number: Int, val matches: List<Match>)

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
    val knockoutCut: Int = -1
) {
    val started: Boolean get() = rounds.isNotEmpty()
    val knockoutStarted: Boolean get() = knockoutSize > 0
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
            mj.put("bye", m.bye); mj.put("p1Games", m.p1Games); mj.put("p2Games", m.p2Games); ma.put(mj)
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
                p1Games = mj.optInt("p1Games", -1), p2Games = mj.optInt("p2Games", -1)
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
    return Tournament(
        id = o.getString("id"), name = o.getString("name"), date = o.optString("date", ""),
        totalRounds = o.optInt("totalRounds", 3), players = players, rounds = rounds,
        finished = o.optBoolean("finished", false), createdAt = o.optLong("createdAt", 0L),
        knockoutSize = o.optInt("knockoutSize", 0),
        knockoutRounds = roundsFromJson(o, "knockoutRounds"),
        knockoutDeclined = o.optBoolean("knockoutDeclined", false),
        knockoutFinished = o.optBoolean("knockoutFinished", false),
        knockoutCut = o.optInt("knockoutCut", -1)
    )
}

/** Valid knockout cut sizes for a given player count (powers of two, 2..32). */
fun validCutSizes(playerCount: Int): List<Int> =
    listOf(2, 4, 8, 16, 32).filter { it <= playerCount }

/** Largest valid bracket for a requested cut and player count (0 if none fits). */
fun clampCut(requested: Int, playerCount: Int): Int {
    if (requested <= 0) return 0
    return validCutSizes(playerCount).filter { it <= requested }.maxOrNull() ?: 0
}

/** Roster helper (pure, unit-testable): add a player to the saved roster, deduped by name. */
fun addToRoster(roster: List<Player>, name: String, deck: String): List<Player> {
    val clean = name.trim()
    if (clean.isEmpty()) return roster
    if (roster.any { it.name.equals(clean, ignoreCase = true) }) return roster
    return roster + Player(name = clean, deck = deck.trim())
}
