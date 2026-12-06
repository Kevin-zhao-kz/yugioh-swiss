package com.yugioh.swiss

import org.junit.Assert.*
import org.junit.Test

class StringsTest {
    private val newKeys = listOf(
        "knockout", "enter_knockout", "knockout_size", "top_n", "start_knockout",
        "no_knockout", "quarterfinal", "semifinal", "final", "knockout_needs_winner",
        "generate_next_knockout", "knockout_finished", "knockout_champion",
        "saved_players", "select_saved_players", "add_selected", "no_saved_players",
        "roster", "roster_hint", "remove_from_roster", "remove_roster_confirm",
        "knockout_at_creation", "no_knockout_option", "knockout_cut_set",
        "knockout_cut_none", "knockout_cut_unset", "knockout_preset",
        "cut_too_large", "round_of_32", "round_of_16",
        "tbd", "tap_match_to_score",
        "swiss", "knockout_only", "ko_only_create_note", "draw_and_start",
        "redraw", "redraw_blocked", "need_players_ko", "ko_only_hint",
        "ko_only_note", "ko_bye_advances"
    )

    @Test
    fun newKeysExistInAllLanguages() {
        for (lang in listOf("es", "zh", "en")) {
            for (key in newKeys) {
                val v = Strings.get(lang, key)
                assertNotEquals("Missing $key in $lang", key, v)
                assertTrue("Empty $key in $lang", v.isNotBlank())
            }
        }
    }

    @Test
    fun topNFormatsInAllLanguages() {
        for (lang in listOf("es", "zh", "en")) {
            val v = Strings.format(lang, "top_n", 4)
            assertTrue("top_n did not format in $lang: $v", v.contains("4"))
        }
    }
}
