package com.yugioh.swiss

import org.json.JSONArray
import org.json.JSONObject

// ---------- v2.2 (item 11): data backup / restore ----------
// Pure bundle encode/decode (no Android UI dependency), so it is unit
// tested on the JVM. One versioned JSON file holds everything the app
// persists: tournaments, the saved roster, templates, and the language
// setting. Decoding validates the whole bundle first and returns null
// for anything invalid/corrupt, so an import can never half-overwrite
// the current data.
data class BackupData(
    val tournaments: List<Tournament>,
    val roster: List<Player>,
    val templates: List<TournamentTemplate>,
    val langCode: String
)

object Backup {
    const val FORMAT = "yugioh-swiss-backup"
    const val VERSION = 1

    fun encode(
        tournaments: List<Tournament>,
        roster: List<Player>,
        templates: List<TournamentTemplate>,
        langCode: String,
        exportedAt: Long = System.currentTimeMillis()
    ): String {
        val o = JSONObject()
        o.put("format", FORMAT)
        o.put("version", VERSION)
        o.put("exportedAt", exportedAt)
        o.put("settings", JSONObject().put("lang", langCode))
        val ta = JSONArray()
        tournaments.forEach { ta.put(it.toJson()) }
        o.put("tournaments", ta)
        val ra = JSONArray()
        roster.forEach { p ->
            ra.put(JSONObject().put("id", p.id).put("name", p.name).put("deck", p.deck))
        }
        o.put("roster", ra)
        val pa = JSONArray()
        templates.forEach { pa.put(it.toJson()) }
        o.put("templates", pa)
        return o.toString(2)
    }

    /** Parse + validate a backup bundle. Null = invalid/corrupt file. */
    fun decode(text: String): BackupData? {
        return try {
            val o = JSONObject(text)
            if (o.optString("format", "") != FORMAT) return null
            val version = o.optInt("version", -1)
            if (version < 1 || version > VERSION) return null
            // All three collections must be present and really arrays.
            val ta = o.optJSONArray("tournaments") ?: return null
            val ra = o.optJSONArray("roster") ?: return null
            val pa = o.optJSONArray("templates") ?: return null
            val tournaments = (0 until ta.length()).map { tournamentFromJson(ta.getJSONObject(it)) }
            if (tournaments.map { it.id }.distinct().size != tournaments.size) return null
            val roster = (0 until ra.length()).map {
                val j = ra.getJSONObject(it)
                Player(j.getString("id"), j.getString("name"), j.optString("deck", ""))
            }
            if (roster.map { it.id }.distinct().size != roster.size) return null
            val templates = (0 until pa.length()).map { tournamentTemplateFromJson(pa.getJSONObject(it)) }
            if (templates.map { it.id }.distinct().size != templates.size) return null
            val lang = o.optJSONObject("settings")?.optString("lang", "es") ?: "es"
            BackupData(
                tournaments = tournaments,
                roster = roster,
                templates = templates,
                langCode = if (lang in listOf("es", "zh", "en")) lang else "es"
            )
        } catch (e: Exception) {
            null
        }
    }
}
