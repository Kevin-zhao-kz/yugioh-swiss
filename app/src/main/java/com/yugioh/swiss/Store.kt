package com.yugioh.swiss

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Plain (no AndroidX) state + JSON-file persistence. */
class Store(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("yugioh_swiss", Context.MODE_PRIVATE)
    private val dataFile = File(ctx.filesDir, "tournaments.json")
    private val rosterFile = File(ctx.filesDir, "roster.json")

    var lang: AppLanguage = AppLanguage.fromCode(prefs.getString("lang", "es") ?: "es")
        private set

    var tournaments: List<Tournament> = load()
        private set

    /** Saved player library, shared across tournaments. */
    var roster: List<Player> = loadRoster()
        private set

    fun t(key: String): String = Strings.get(lang.code, key)
    fun tf(key: String, vararg args: Any): String = Strings.format(lang.code, key, *args)

    fun setLanguage(l: AppLanguage) {
        lang = l
        prefs.edit().putString("lang", l.code).apply()
        Locale.setDefault(Locale(l.code))
    }

    private fun load(): List<Tournament> {
        return try {
            if (!dataFile.exists()) emptyList()
            else {
                val arr = JSONArray(dataFile.readText())
                (0 until arr.length()).map { tournamentFromJson(arr.getJSONObject(it)) }
                    .sortedByDescending { it.createdAt }
            }
        } catch (e: Exception) { emptyList() }
    }

    private fun persist(list: List<Tournament>) {
        tournaments = list.sortedByDescending { it.createdAt }
        try {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            dataFile.writeText(arr.toString())
        } catch (e: Exception) { /* keep in-memory state */ }
    }

    // ---------- saved player roster ----------
    private fun loadRoster(): List<Player> {
        return try {
            if (!rosterFile.exists()) emptyList()
            else {
                val arr = JSONArray(rosterFile.readText())
                (0 until arr.length()).map {
                    val j = arr.getJSONObject(it)
                    Player(j.getString("id"), j.getString("name"), j.optString("deck", ""))
                }.sortedBy { it.name.lowercase() }
            }
        } catch (e: Exception) { emptyList() }
    }

    private fun persistRoster(list: List<Player>) {
        roster = list.sortedBy { it.name.lowercase() }
        try {
            val arr = JSONArray()
            list.forEach { p ->
                val j = org.json.JSONObject()
                j.put("id", p.id); j.put("name", p.name); j.put("deck", p.deck); arr.put(j)
            }
            rosterFile.writeText(arr.toString())
        } catch (e: Exception) { /* keep in-memory state */ }
    }

    /** Save a player to the library (dedupe by name, case-insensitive). */
    fun saveToRoster(name: String, deck: String) {
        val updated = addToRoster(roster, name, deck)
        if (updated.size != roster.size) persistRoster(updated)
    }

    /** Add a new player to the library directly (from roster management). Returns error key or null. */
    fun addRosterPlayer(name: String, deck: String): String? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        if (roster.any { it.name.equals(clean, ignoreCase = true) }) return "duplicate_player"
        persistRoster(roster + Player(name = clean, deck = deck.trim()))
        return null
    }

    fun removeRosterPlayer(playerId: String) {
        persistRoster(roster.filter { it.id != playerId })
    }

    /** Add selected saved players to a tournament (skips ones already in it). */
    fun addPlayersFromRoster(t: Tournament, rosterIds: List<String>): String? {
        val fresh = roster.filter { it.id in rosterIds }
            .filter { rp -> t.players.none { it.name.equals(rp.name, ignoreCase = true) } }
        if (fresh.isEmpty()) return null
        val total = if (t.totalRounds > 0) t.totalRounds else defaultRounds(t.players.size + fresh.size)
        update(t.copy(
            players = t.players + fresh.map { Player(name = it.name, deck = it.deck) },
            totalRounds = total
        ))
        return null
    }

    fun tournament(id: String): Tournament? = tournaments.firstOrNull { it.id == id }

    fun createTournament(name: String, roundsText: String, knockoutCut: Int = 8): Tournament {
        val clean = name.trim().ifEmpty { t("new_tournament") }
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val rounds = roundsText.trim().toIntOrNull()
        val tr = Tournament(name = clean, date = date, totalRounds = rounds ?: 0, knockoutCut = knockoutCut)
        persist(listOf(tr) + tournaments)
        return tr
    }

    fun deleteTournament(id: String) { persist(tournaments.filter { it.id != id }) }

    /** Returns false + message key when the player cannot be added. */
    fun addPlayer(t: Tournament, name: String, deck: String): String? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        if (t.players.any { it.name.equals(clean, ignoreCase = true) }) return "duplicate_player"
        saveToRoster(clean, deck)
        val total = if (t.totalRounds > 0) t.totalRounds else defaultRounds(t.players.size + 1)
        update(t.copy(players = t.players + Player(name = clean, deck = deck.trim()), totalRounds = total))
        return null
    }

    fun removePlayer(t: Tournament, playerId: String): String? {
        if (t.started) return "cannot_remove_started"
        update(t.copy(players = t.players.filter { it.id != playerId }))
        return null
    }

    fun generateRound(t: Tournament): String? {
        if (t.finished) return null
        if (t.players.size < 4) return "need_players"
        val last = t.rounds.lastOrNull()
        if (last != null && last.matches.any { !it.played }) return "enter_results_first"
        if (t.rounds.size >= t.totalRounds) return "all_rounds_done"
        val next = t.rounds.size + 1
        update(t.copy(rounds = t.rounds + Round(next, Swiss.generatePairings(t, next))))
        return null
    }

    fun setResult(t: Tournament, roundNumber: Int, matchId: String, p1Games: Int, p2Games: Int) {
        val rounds = t.rounds.map { r ->
            if (r.number != roundNumber) r
            else r.copy(matches = r.matches.map { m ->
                if (m.id == matchId && !m.bye) m.copy(p1Games = p1Games, p2Games = p2Games) else m
            })
        }
        update(t.copy(rounds = rounds))
    }

    fun finishTournament(t: Tournament) { update(t.copy(finished = true)) }

    // ---------- knockout stage ----------
    /** User answered No to the knockout question: just end with the Swiss standings. */
    fun declineKnockout(t: Tournament) { update(t.copy(knockoutDeclined = true, finished = true)) }

    /** Start the knockout with the top [size] players from the final Swiss standings. */
    fun startKnockout(t: Tournament, size: Int): String? {
        if (!t.swissComplete) return "all_rounds_done"
        if (t.knockoutStarted) return null
        // Clamp to the largest valid bracket (2 / 4 / 8 / 16 / 32) that fits the player count.
        val bracket = clampCut(size, t.players.size)
        if (bracket < 2) return "need_players"
        val top = Swiss.computeStandings(t).take(bracket).map { it.player }
        if (top.size < 2) return "need_players"
        val first = Knockout.seedMatches(top)
        update(t.copy(knockoutSize = bracket, knockoutRounds = listOf(Round(1, first))))
        return null
    }

    /** Knockout result: a draw is invalid (knockout must have a winner) - returns error key or null. */
    fun setKnockoutResult(t: Tournament, roundNumber: Int, matchId: String, p1Games: Int, p2Games: Int): String? {
        if (p1Games == p2Games) return "knockout_needs_winner"
        val rounds = t.knockoutRounds.map { r ->
            if (r.number != roundNumber) r
            else r.copy(matches = r.matches.map { m ->
                if (m.id == matchId && !m.bye) m.copy(p1Games = p1Games, p2Games = p2Games) else m
            })
        }
        update(t.copy(knockoutRounds = rounds))
        return null
    }

    /** Advance the knockout: next round from winners, or finish if the final was played. */
    fun advanceKnockout(t: Tournament): String? {
        val last = t.knockoutRounds.lastOrNull() ?: return null
        if (last.matches.any { !it.played }) return "enter_results_first"
        if (last.matches.any { it.winnerId() == null }) return "knockout_needs_winner"
        if (last.matches.size == 1) {
            update(t.copy(knockoutFinished = true, finished = true))
            return null
        }
        val byId = t.players.associateBy { it.id }
        val next = Knockout.nextRoundMatches(last, byId)
        update(t.copy(knockoutRounds = t.knockoutRounds + Round(last.number + 1, next)))
        return null
    }

    private fun update(t: Tournament) {
        persist(tournaments.map { if (it.id == t.id) t else it })
    }
}
