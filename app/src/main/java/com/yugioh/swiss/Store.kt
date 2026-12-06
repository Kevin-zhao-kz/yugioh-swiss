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
        // v1.5: always work on the FRESH stored tournament, never on a stale
        // copy captured when a view was built (see setResult below).
        val cur = fresh(t)
        val fresh = roster.filter { it.id in rosterIds }
            .filter { rp -> cur.players.none { it.name.equals(rp.name, ignoreCase = true) } }
        if (fresh.isEmpty()) return null
        // v1.7: a knockout-only tournament has no Swiss rounds to count.
        val total = if (cur.knockoutOnly) 0 else if (cur.totalRounds > 0) cur.totalRounds else defaultRounds(cur.players.size + fresh.size)
        update(cur.copy(
            players = cur.players + fresh.map { Player(name = it.name, deck = it.deck) },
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

    /** v1.7: knockout-only tournament — no Swiss rounds (totalRounds 0),
     *  no knockout cut to choose at creation; the bracket is drawn later. */
    fun createKnockoutTournament(name: String): Tournament {
        val clean = name.trim().ifEmpty { t("new_tournament") }
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val tr = Tournament(name = clean, date = date, totalRounds = 0, knockoutCut = 0, knockoutOnly = true)
        persist(listOf(tr) + tournaments)
        return tr
    }

    fun deleteTournament(id: String) { persist(tournaments.filter { it.id != id }) }

    /** Returns false + message key when the player cannot be added. */
    fun addPlayer(t: Tournament, name: String, deck: String): String? {
        val cur = fresh(t)
        val clean = name.trim()
        if (clean.isEmpty()) return null
        if (cur.players.any { it.name.equals(clean, ignoreCase = true) }) return "duplicate_player"
        saveToRoster(clean, deck)
        // v1.7: a knockout-only tournament has no Swiss rounds to count.
        val total = if (cur.knockoutOnly) 0 else if (cur.totalRounds > 0) cur.totalRounds else defaultRounds(cur.players.size + 1)
        update(cur.copy(players = cur.players + Player(name = clean, deck = deck.trim()), totalRounds = total))
        return null
    }

    fun removePlayer(t: Tournament, playerId: String): String? {
        val cur = fresh(t)
        if (cur.started) return "cannot_remove_started"
        update(cur.copy(players = cur.players.filter { it.id != playerId }))
        return null
    }

    fun generateRound(t: Tournament): String? {
        // v1.5: re-fetch the fresh tournament — the caller may hold a stale
        // copy from when the view was built (v1.4 bug: this always returned
        // "enter_results_first" because the stale copy had no scores).
        val cur = fresh(t)
        if (cur.finished) return null
        if (cur.players.size < 4) return "need_players"
        val last = cur.rounds.lastOrNull()
        if (last != null && last.matches.any { !it.played }) return "enter_results_first"
        if (cur.rounds.size >= cur.totalRounds) return "all_rounds_done"
        val next = cur.rounds.size + 1
        update(cur.copy(rounds = cur.rounds + Round(next, Swiss.generatePairings(cur, next))))
        return null
    }

    fun setResult(t: Tournament, roundNumber: Int, matchId: String, p1Games: Int, p2Games: Int) {
        // v1.5 (v1.4 bug fix): apply the result to the FRESH stored
        // tournament, not to the possibly-stale copy the caller holds.
        // Applying to the stale base overwrote the stored tournament and
        // dropped every previously tapped score except the last one.
        update(withResult(fresh(t), roundNumber, matchId, p1Games, p2Games))
    }

    fun finishTournament(t: Tournament) { update(fresh(t).copy(finished = true)) }

    // ---------- knockout stage ----------
    /** User answered No to the knockout question: just end with the Swiss standings. */
    fun declineKnockout(t: Tournament) { update(fresh(t).copy(knockoutDeclined = true, finished = true)) }

    /** Start the knockout with the top [size] players from the final Swiss standings. */
    fun startKnockout(t: Tournament, size: Int): String? {
        val cur = fresh(t)
        if (!cur.swissComplete) return "all_rounds_done"
        if (cur.knockoutStarted) return null
        // Clamp to the largest valid bracket (2 / 4 / 8 / 16 / 32) that fits the player count.
        val bracket = clampCut(size, cur.players.size)
        if (bracket < 2) return "need_players"
        val top = Swiss.computeStandings(cur).take(bracket).map { it.player }
        if (top.size < 2) return "need_players"
        val first = Knockout.seedMatches(top)
        update(cur.copy(knockoutSize = bracket, knockoutRounds = listOf(Round(1, first))))
        return null
    }

    // ---------- v1.7: knockout-only mode (random draw) ----------
    /** Draw the bracket at random and start a knockout-only tournament.
     *  Returns an error key, or null on success.
     *  v1.9: the draw re-pairs every round (drawRound) — knockoutSize now
     *  holds the PLAYER count, not a padded bracket size, so the bracket
     *  view can work out each round's card count from it. */
    fun startKnockoutOnly(t: Tournament, random: kotlin.random.Random = kotlin.random.Random.Default): String? {
        val cur = fresh(t)
        if (!cur.knockoutOnly) return "all_rounds_done"
        if (cur.knockoutStarted) return null
        if (cur.players.size < 2) return "need_players_ko"
        val first = Knockout.drawRound(cur.players, random)
        if (first.isEmpty()) return "need_players_ko"
        update(cur.copy(knockoutSize = cur.players.size, knockoutRounds = listOf(Round(1, first))))
        return null
    }

    /** Re-draw the first round (same players, new random pairing). Only
     *  allowed before any knockout match has been played.
     *  v1.9: also reset knockoutSize to the player count — a v1.8 save
     *  holds the padded bracket size (8 for 5 players), which no longer
     *  describes the bracket. */
    fun redrawKnockout(t: Tournament, random: kotlin.random.Random = kotlin.random.Random.Default): String? {
        val cur = fresh(t)
        if (!cur.knockoutStarted) return startKnockoutOnly(cur, random)
        if (!cur.knockoutCanRedraw) return "redraw_blocked"
        val firstRound = cur.knockoutRounds.firstOrNull() ?: return "redraw_blocked"
        val byId = cur.players.associateBy { it.id }
        val redrawn = Knockout.redrawBracket(firstRound, byId, random)
        update(cur.copy(knockoutSize = cur.players.size, knockoutRounds = listOf(Round(1, redrawn))))
        return null
    }

    /** Knockout result: a draw is invalid (knockout must have a winner) - returns error key or null. */
    fun setKnockoutResult(t: Tournament, roundNumber: Int, matchId: String, p1Games: Int, p2Games: Int): String? {
        if (p1Games == p2Games) return "knockout_needs_winner"
        // v1.5: same stale-copy fix as setResult.
        update(withKnockoutResult(fresh(t), roundNumber, matchId, p1Games, p2Games))
        return null
    }

    /** Advance the knockout: next round from winners, or finish if the final was played.
     *  v1.9: a knockout-only tournament re-pairs the winners at random each
     *  round (nextKoOnlyRound, at most one bye); the Swiss-to-KO bracket
     *  keeps its fixed 1-vs-last seeding (nextRoundMatches). */
    fun advanceKnockout(t: Tournament, random: kotlin.random.Random = kotlin.random.Random.Default): String? {
        val cur = fresh(t)
        val last = cur.knockoutRounds.lastOrNull() ?: return null
        if (last.matches.any { !it.played }) return "enter_results_first"
        if (last.matches.any { it.winnerId() == null }) return "knockout_needs_winner"
        if (last.matches.size == 1) {
            update(cur.copy(knockoutFinished = true, finished = true))
            return null
        }
        val byId = cur.players.associateBy { it.id }
        val next = if (cur.knockoutOnly) Knockout.nextKoOnlyRound(last, byId, random)
            else Knockout.nextRoundMatches(last, byId)
        update(cur.copy(knockoutRounds = cur.knockoutRounds + Round(last.number + 1, next)))
        return null
    }

    /** The currently stored copy of [t] (by id), or [t] itself if not stored. */
    private fun fresh(t: Tournament): Tournament = tournament(t.id) ?: t

    private fun update(t: Tournament) {
        persist(tournaments.map { if (it.id == t.id) t else it })
    }
}
