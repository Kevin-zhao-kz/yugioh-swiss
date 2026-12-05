package com.yugioh.swiss

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

// Dark Yu-Gi-Oh theme: dark blue/black + gold.
private val C_BG = Color.parseColor("#0B1026")
private val C_SURFACE = Color.parseColor("#161D3A")
private val C_SURFACE2 = Color.parseColor("#1F2A52")
private val C_GOLD = Color.parseColor("#D4AF37")
private val C_GOLD_SOFT = Color.parseColor("#FFD76A")
private val C_WHITE = Color.parseColor("#F2F2F2")
private val C_GREY = Color.parseColor("#B0B7D1")
private val C_GREEN = Color.parseColor("#4CAF50")
private val C_RED = Color.parseColor("#E57373")

class MainActivity : Activity() {
    private lateinit var store: Store
    private var screen = 0 // 0 list, 1 settings, 2 detail
    private var detailId: String? = null
    private var tab = 0 // 0 players, 1 pairings, 2 standings
    private var koSize = 4 // knockout size selected in the prompt (2 / 4 / 8 / 16 / 32)
    private var createKoCut = 8 // knockout cut chosen when creating a tournament (0 = none)
    private val selectedRoster = mutableSetOf<String>() // roster ids picked for this tournament

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        render()
    }

    // ---------- helpers ----------
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun bg(color: Int, radiusDp: Int = 12): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(radiusDp).toFloat()
        return d
    }

    private fun tv(text: String, sizeSp: Float = 16f, color: Int = C_WHITE, bold: Boolean = false): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
    }

    private fun goldButton(text: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            setTextColor(Color.BLACK)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            background = bg(C_GOLD, 12)
            setOnClickListener { onClick() }
            minHeight = dp(52)
        }
    }

    private fun outlineButton(text: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            setTextColor(C_GOLD_SOFT)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            background = bg(C_SURFACE2, 12)
            setOnClickListener { onClick() }
            minHeight = dp(52)
        }
    }

    private fun chip(text: String, selected: Boolean, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (selected) Color.BLACK else C_WHITE)
            background = bg(if (selected) C_GOLD else C_SURFACE2, 10)
            setOnClickListener { onClick() }
            minHeight = dp(44)
        }
    }

    private fun edit(hint: String, inputType: Int = InputType.TYPE_CLASS_TEXT): EditText {
        return EditText(this).apply {
            this.hint = hint
            setHintTextColor(C_GREY)
            setTextColor(C_WHITE)
            this.inputType = inputType
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
    }

    private fun card(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg(C_SURFACE, 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
    }

    private fun row(): LinearLayout {
        return LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    }

    private fun space(h: Int): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun lpW(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun lpW(weight: Float): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)

    // ---------- render ----------
    private fun render() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C_BG)
        }
        // Top bar
        val bar = row().apply {
            setBackgroundColor(C_SURFACE)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            gravity = Gravity.CENTER_VERTICAL
        }
        if (screen != 0) {
            bar.addView(tv("‹", 30f, C_GOLD).apply {
                setPadding(0, 0, dp(14), 0)
                setOnClickListener { screen = 0; render() }
            })
        }
        bar.addView(tv(store.t("app_title"), 22f, C_GOLD_SOFT, true).apply {
            layoutParams = lpW(1f)
        })
        bar.addView(tv(store.t("settings"), 16f, C_WHITE).apply {
            setOnClickListener { screen = 1; render() }
        })
        root.addView(bar)

        when (screen) {
            0 -> root.addView(listView())
            1 -> root.addView(settingsView())
            2 -> {
                val t = detailId?.let { store.tournament(it) }
                if (t == null) { screen = 0; render(); return }
                root.addView(detailView(t))
            }
        }
        setContentView(root)
    }

    // ---------- list ----------
    private fun listView(): View {
        val frame = FrameLayout(this)
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val list = store.tournaments
        if (list.isEmpty()) {
            col.addView(tv(store.t("no_tournaments"), 17f, C_GREY).apply { gravity = Gravity.CENTER })
        } else {
            list.forEach { t ->
                val c = card()
                val titleRow = row()
                titleRow.addView(tv(t.name, 19f, C_WHITE, true).apply { layoutParams = lpW(1f) })
                titleRow.addView(tv(store.t("delete"), 15f, C_RED).apply {
                    setOnClickListener { confirmDelete(t) }
                })
                c.addView(titleRow)
                c.addView(tv("${t.date} • ${t.players.size} ${store.t("player_count")} • ${store.t("rounds")}: ${if (t.totalRounds > 0) t.totalRounds.toString() else store.t("rounds_auto")} • ${when { t.knockoutCut > 0 -> store.tf("knockout_cut_set", t.knockoutCut); t.knockoutCut == 0 -> store.t("knockout_cut_none"); else -> store.t("knockout_cut_unset") }}", 14f, C_GREY))
                c.addView(tv(when {
                    t.finished -> store.t("finished")
                    t.started -> store.t("in_progress")
                    else -> store.t("not_started")
                }, 14f, if (t.finished) C_GREEN else C_GOLD_SOFT, true))
                c.setOnClickListener { detailId = t.id; tab = 0; screen = 2; koSize = if (t.knockoutCut > 0) t.knockoutCut else if (t.players.size >= 4) 4 else 2; selectedRoster.clear(); render() }
                col.addView(c)
                col.addView(space(12))
            }
        }
        scroll.addView(col)
        frame.addView(scroll)
        val fab = Button(this).apply {
            text = "+"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.BLACK)
            background = bg(C_GOLD, 28)
            setOnClickListener { showCreateDialog() }
        }
        val fabLp = FrameLayout.LayoutParams(dp(64), dp(64)).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            setMargins(0, 0, dp(20), dp(20))
        }
        frame.addView(fab, fabLp)
        return frame
    }

    private fun showCreateDialog() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val nameEd = edit(store.t("tournament_name_hint"))
        val roundsEd = edit("${store.t("rounds")} (${store.t("rounds_auto")})", InputType.TYPE_CLASS_NUMBER)
        col.addView(nameEd); col.addView(space(10)); col.addView(roundsEd)
        // Knockout cut chosen at creation: No knockout / Top 2 / 4 / 8 / 16 / 32. Default Top 8.
        col.addView(space(14))
        col.addView(tv(store.t("knockout_at_creation"), 16f, C_WHITE, true))
        col.addView(space(8))
        val koOptions = listOf(0, 2, 4, 8, 16, 32)
        val koRow1 = row()
        val koRow2 = row()
        val koChips = mutableMapOf<Int, Button>()
        fun refreshKoChips() {
            koChips.forEach { (size, b) ->
                val selected = createKoCut == size
                b.setTextColor(if (selected) Color.BLACK else C_WHITE)
                b.background = bg(if (selected) C_GOLD else C_SURFACE2, 10)
            }
        }
        koOptions.forEachIndexed { idx, size ->
            val label = if (size == 0) store.t("no_knockout_option") else store.tf("top_n", size)
            val b = chip(label, createKoCut == size) { createKoCut = size; refreshKoChips() }
            b.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(3); rightMargin = dp(3)
            }
            koChips[size] = b
            if (idx < 3) koRow1.addView(b) else koRow2.addView(b)
        }
        col.addView(koRow1); col.addView(space(6)); col.addView(koRow2)
        AlertDialog.Builder(this)
            .setTitle(store.t("new_tournament"))
            .setView(col)
            .setPositiveButton(store.t("create")) { _, _ ->
                val tr = store.createTournament(nameEd.text.toString(), roundsEd.text.toString(), createKoCut)
                detailId = tr.id; tab = 0; screen = 2; koSize = if (createKoCut > 0) createKoCut else 4; selectedRoster.clear(); render()
            }
            .setNegativeButton(store.t("cancel"), null)
            .show()
    }

    private fun confirmDelete(t: Tournament) {
        AlertDialog.Builder(this)
            .setTitle(store.t("delete"))
            .setMessage(store.t("delete_confirm"))
            .setPositiveButton(store.t("delete")) { _, _ -> store.deleteTournament(t.id); render() }
            .setNegativeButton(store.t("cancel"), null)
            .show()
    }

    // ---------- settings ----------
    private fun settingsView(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        col.addView(tv(store.t("language"), 20f, C_WHITE, true))
        col.addView(space(12))
        val group = RadioGroup(this)
        AppLanguage.values().forEach { l ->
            val rb = RadioButton(this).apply {
                text = l.label
                textSize = 18f
                setTextColor(C_WHITE)
                isChecked = store.lang == l
                setOnClickListener { store.setLanguage(l); render() }
            }
            group.addView(rb)
        }
        col.addView(group)
        col.addView(space(12))
        col.addView(tv(store.t("language_note"), 14f, C_GREY))
        col.addView(space(8))
        col.addView(tv(store.t("about"), 14f, C_GREY))
        col.addView(space(8))
        col.addView(tv(store.t("min_players_note"), 14f, C_GREY))
        col.addView(space(20))
        // Saved player roster management
        col.addView(tv(store.t("roster"), 20f, C_WHITE, true))
        col.addView(space(12))
        if (store.roster.isEmpty()) {
            col.addView(tv(store.t("no_saved_players"), 15f, C_GREY))
        } else {
            store.roster.forEach { p ->
                val c = card()
                val r = row()
                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = lpW(1f) }
                info.addView(tv(p.name, 17f, C_WHITE, true))
                if (p.deck.isNotBlank()) info.addView(tv(p.deck, 14f, C_GREY))
                r.addView(info)
                r.addView(tv(store.t("remove"), 15f, C_RED).apply {
                    setOnClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(store.t("remove_from_roster"))
                            .setMessage(store.t("remove_roster_confirm"))
                            .setPositiveButton(store.t("delete")) { _, _ -> store.removeRosterPlayer(p.id); render() }
                            .setNegativeButton(store.t("cancel"), null)
                            .show()
                    }
                })
                c.addView(r)
                col.addView(c)
                col.addView(space(8))
            }
        }
        col.addView(space(8))
        val rNameEd = edit(store.t("player_name_hint"))
        val rDeckEd = edit(store.t("deck_hint"))
        col.addView(rNameEd); col.addView(space(8)); col.addView(rDeckEd); col.addView(space(10))
        val rAdd = goldButton(store.t("add_player")) {
            val err = store.addRosterPlayer(rNameEd.text.toString(), rDeckEd.text.toString())
            if (err != null) toast(store.t(err)) else render()
        }
        rAdd.layoutParams = lpW()
        col.addView(rAdd)
        scroll.addView(col)
        return scroll
    }

    // ---------- detail ----------
    private fun detailView(t: Tournament): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv(t.name, 20f, C_WHITE, true).apply { setPadding(dp(16), dp(12), dp(16), dp(4)) })
        col.addView(tv("${t.date} • ${t.players.size} ${store.t("player_count")}", 14f, C_GREY).apply { setPadding(dp(16), 0, dp(16), 0) })
        col.addView(tv(when { t.knockoutCut > 0 -> store.tf("knockout_cut_set", t.knockoutCut); t.knockoutCut == 0 -> store.t("knockout_cut_none"); else -> store.t("knockout_cut_unset") }, 14f, C_GOLD_SOFT, true).apply { setPadding(dp(16), dp(4), dp(16), 0) })
        if (t.finished) {
            val label = if (t.knockoutFinished) store.t("knockout_finished") else store.t("tournament_finished")
            col.addView(tv("★ $label", 16f, C_GOLD_SOFT, true).apply { setPadding(dp(16), dp(8), dp(16), 0) })
        }
        val tabs = row().apply { setPadding(dp(16), dp(12), dp(16), dp(12)) }
        listOf(store.t("players") to 0, store.t("pairings") to 1, store.t("standings") to 2).forEach { (label, idx) ->
            val b = chip(label, tab == idx) { tab = idx; render() }
            b.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) leftMargin = dp(8)
            }
            tabs.addView(b)
        }
        col.addView(tabs)
        when (tab) {
            0 -> col.addView(playersView(t))
            1 -> col.addView(pairingsView(t))
            2 -> col.addView(standingsView(t))
        }
        return col
    }

    private fun playersView(t: Tournament): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(16))
        }
        if (!t.started && !t.finished) {
            val nameEd = edit(store.t("player_name_hint"))
            val deckEd = edit(store.t("deck_hint"))
            col.addView(nameEd); col.addView(space(8)); col.addView(deckEd); col.addView(space(10))
            val add = goldButton(store.t("add_player")) {
                val err = store.addPlayer(t, nameEd.text.toString(), deckEd.text.toString())
                if (err != null) toast(store.t(err)) else render()
            }
            add.layoutParams = lpW()
            col.addView(add)
            col.addView(space(16))
            // Saved players: tap to select, then add all selected at once.
            val available = store.roster.filter { rp -> t.players.none { it.name.equals(rp.name, ignoreCase = true) } }
            col.addView(tv(store.t("saved_players"), 18f, C_GOLD_SOFT, true))
            col.addView(space(4))
            col.addView(tv(store.t("select_saved_players"), 13f, C_GREY))
            col.addView(space(10))
            if (available.isEmpty()) {
                col.addView(tv(store.t("no_saved_players"), 14f, C_GREY))
            } else {
                available.forEach { rp ->
                    val label = if (rp.deck.isNotBlank()) "${rp.name} (${rp.deck})" else rp.name
                    val b = chip("${if (selectedRoster.contains(rp.id)) "✓ " else "＋ "}$label", selectedRoster.contains(rp.id)) {
                        if (selectedRoster.contains(rp.id)) selectedRoster.remove(rp.id) else selectedRoster.add(rp.id)
                        render()
                    }
                    b.layoutParams = lpW()
                    col.addView(b)
                    col.addView(space(6))
                }
                col.addView(space(6))
                val addSel = goldButton(store.t("add_selected")) {
                    store.addPlayersFromRoster(t, selectedRoster.toList())
                    selectedRoster.clear()
                    render()
                }
                addSel.layoutParams = lpW()
                addSel.isEnabled = selectedRoster.isNotEmpty()
                col.addView(addSel)
            }
            col.addView(space(16))
        }
        t.players.forEachIndexed { i, p ->
            val c = card()
            val r = row()
            r.addView(tv("${i + 1}.", 16f, C_GOLD, true).apply { setPadding(0, 0, dp(10), 0) })
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = lpW(1f) }
            info.addView(tv(p.name, 17f, C_WHITE, true))
            if (p.deck.isNotBlank()) info.addView(tv(p.deck, 14f, C_GREY))
            r.addView(info)
            if (!t.started && !t.finished) {
                r.addView(tv(store.t("remove"), 15f, C_RED).apply {
                    setOnClickListener {
                        val err = store.removePlayer(t, p.id)
                        if (err != null) toast(store.t(err)) else render()
                    }
                })
            }
            c.addView(r)
            col.addView(c)
            col.addView(space(8))
        }
        col.addView(tv(store.t("min_players_note"), 13f, C_GREY))
        scroll.addView(col)
        return scroll
    }

    private fun matchCard(t: Tournament, roundNumber: Int, m: Match, isKnockout: Boolean, byId: Map<String, Player>): View {
        val p1 = byId[m.p1Id]
        val p2 = m.p2Id?.let { byId[it] }
        val c = card()
        c.addView(tv("${store.t("table")} ${m.table}", 13f, C_GREY))
        if (m.bye) {
            c.addView(tv("${p1?.name ?: "?"} — ${store.t("bye")}", 17f, C_WHITE, true))
            c.addView(tv(store.t("bye_points"), 14f, C_GREEN))
        } else {
            c.addView(tv("${p1?.name ?: "?"}  vs  ${p2?.name ?: "?"}", 17f, C_WHITE, true))
            c.addView(space(10))
            val btnRow = row()
            // Knockout must have a winner: no draw (1-1) option.
            val options = if (isKnockout) {
                listOf(Triple("2-0", 2, 0), Triple("2-1", 2, 1), Triple("1-2", 1, 2), Triple("0-2", 0, 2))
            } else {
                listOf(Triple("2-0", 2, 0), Triple("2-1", 2, 1), Triple("1-1", 1, 1), Triple("1-2", 1, 2), Triple("0-2", 0, 2))
            }
            options.forEach { (label, g1, g2) ->
                val selected = m.played && m.p1Games == g1 && m.p2Games == g2
                val b = chip(label, selected) {
                    if (!t.finished) {
                        if (isKnockout) {
                            val err = store.setKnockoutResult(t, roundNumber, m.id, g1, g2)
                            if (err != null) toast(store.t(err)) else render()
                        } else {
                            store.setResult(t, roundNumber, m.id, g1, g2); render()
                        }
                    }
                }
                b.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) }
                btnRow.addView(b)
            }
            c.addView(btnRow)
            if (!m.played) c.addView(tv(store.t("not_played"), 13f, C_GREY))
        }
        return c
    }

    private fun pairingsView(t: Tournament): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this)
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(8))
        }
        val byId = t.players.associateBy { it.id }
        // Knockout bracket first (newest stage at the top), then Swiss rounds newest-first.
        if (t.knockoutStarted) {
            inner.addView(tv(store.t("knockout"), 19f, C_GOLD_SOFT, true))
            inner.addView(space(8))
            t.knockoutRounds.sortedByDescending { it.number }.forEach { round ->
                val stageKey = Knockout.stageKey(t.knockoutSize, round.number - 1)
                inner.addView(tv(store.t(stageKey), 17f, C_WHITE, true))
                inner.addView(space(8))
                round.matches.forEach { m ->
                    inner.addView(matchCard(t, round.number, m, true, byId))
                    inner.addView(space(8))
                }
            }
        }
        if (t.rounds.isEmpty()) {
            inner.addView(tv(store.t("not_started"), 16f, C_GREY))
        }
        t.rounds.sortedByDescending { it.number }.forEach { round ->
            inner.addView(tv(store.tf("round", round.number), 19f, C_GOLD_SOFT, true))
            inner.addView(space(8))
            round.matches.forEach { m ->
                inner.addView(matchCard(t, round.number, m, false, byId))
                inner.addView(space(8))
            }
        }
        scroll.addView(inner)
        col.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (!t.finished) {
            val bottom = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(8), dp(16), dp(16))
            }
            when {
                t.knockoutStarted -> {
                    val last = t.knockoutRounds.lastOrNull()
                    val allPlayed = last != null && last.matches.all { it.played }
                    val isFinal = last != null && last.matches.size == 1
                    val adv = goldButton(if (isFinal) store.t("finish_tournament") else store.t("generate_next_knockout")) {
                        val err = store.advanceKnockout(t)
                        if (err != null) toast(store.t(err)) else render()
                    }
                    adv.layoutParams = lpW()
                    adv.isEnabled = allPlayed
                    bottom.addView(adv)
                    if (!allPlayed) bottom.addView(tv(store.t("enter_results_first"), 13f, C_GREY).apply { setPadding(0, dp(8), 0, 0) })
                }
                t.swissComplete -> {
                    if (t.knockoutCut == 0) {
                        // Created with "No knockout": end with the Swiss standings, no prompt.
                        val fin = goldButton(store.t("finish_tournament")) {
                            AlertDialog.Builder(this)
                                .setTitle(store.t("finish_tournament"))
                                .setMessage(store.t("finish_confirm"))
                                .setPositiveButton(store.t("finish_tournament")) { _, _ -> store.finishTournament(t); render() }
                                .setNegativeButton(store.t("cancel"), null)
                                .show()
                        }
                        fin.layoutParams = lpW()
                        bottom.addView(fin)
                    } else {
                        // Swiss is done: ask whether to enter the knockout stage.
                        // Pre-select the cut chosen at creation (if it fits the player count).
                        val validSizes = validCutSizes(t.players.size)
                        if (koSize !in validSizes) {
                            koSize = if (t.knockoutCut > 0) clampCut(t.knockoutCut, t.players.size) else validSizes.lastOrNull() ?: 2
                        }
                        val qc = card()
                        qc.addView(tv(store.t("enter_knockout"), 18f, C_WHITE, true))
                        qc.addView(space(6))
                        if (t.knockoutCut > t.players.size) {
                            qc.addView(tv(store.tf("cut_too_large", t.knockoutCut, t.players.size), 14f, C_RED))
                            qc.addView(space(6))
                        } else if (t.knockoutCut > 0) {
                            qc.addView(tv(store.tf("knockout_preset", t.knockoutCut), 14f, C_GOLD_SOFT, true))
                            qc.addView(space(6))
                        }
                        qc.addView(tv(store.t("knockout_size"), 14f, C_GREY))
                        qc.addView(space(10))
                        val sizeRow = row()
                        validSizes.forEach { size ->
                            val b = chip(store.tf("top_n", size), koSize == size) {
                                koSize = size; render()
                            }
                            b.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) }
                            sizeRow.addView(b)
                        }
                        qc.addView(sizeRow)
                        qc.addView(space(12))
                        val start = goldButton(store.t("start_knockout")) {
                            val err = store.startKnockout(t, koSize)
                            if (err != null) toast(store.t(err)) else render()
                        }
                        start.layoutParams = lpW()
                        qc.addView(start)
                        qc.addView(space(8))
                        val no = outlineButton(store.t("no_knockout")) {
                            store.declineKnockout(t); render()
                        }
                        no.layoutParams = lpW()
                        qc.addView(no)
                        bottom.addView(qc)
                    }
                }
                else -> {
                    val gen = goldButton(store.t("generate_round")) {
                        val err = store.generateRound(t)
                        if (err != null) toast(store.t(err)) else render()
                    }
                    gen.layoutParams = lpW()
                    gen.isEnabled = t.players.size >= 4 && t.rounds.size < t.totalRounds
                    bottom.addView(gen)
                    bottom.addView(space(8))
                    val fin = outlineButton(store.t("finish_tournament")) {
                        AlertDialog.Builder(this)
                            .setTitle(store.t("finish_tournament"))
                            .setMessage(store.t("finish_confirm"))
                            .setPositiveButton(store.t("finish_tournament")) { _, _ -> store.finishTournament(t); render() }
                            .setNegativeButton(store.t("cancel"), null)
                            .show()
                    }
                    fin.layoutParams = lpW()
                    bottom.addView(fin)
                }
            }
            col.addView(bottom)
        }
        return col
    }

    private fun standingsView(t: Tournament): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(16))
        }
        val standings = Swiss.computeStandings(t)
        val koChampion = if (t.knockoutFinished) t.knockoutChampionId?.let { id -> t.players.firstOrNull { it.id == id } } else null
        if (koChampion != null) {
            col.addView(tv("🏆 ${store.t("knockout_champion")}: ${koChampion.name}", 20f, C_GOLD_SOFT, true))
            col.addView(space(12))
        } else if (t.finished && standings.isNotEmpty()) {
            col.addView(tv("🏆 ${store.t("champion")}: ${standings.first().player.name}", 20f, C_GOLD_SOFT, true))
            col.addView(space(12))
        }
        val header = row().apply {
            background = bg(C_SURFACE2, 8)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        header.addView(tv(store.t("rank"), 14f, C_GOLD, true).apply { width = dp(32) })
        header.addView(tv(store.t("name"), 14f, C_GOLD, true).apply { layoutParams = lpW(1f) })
        header.addView(tv(store.t("points"), 14f, C_GOLD, true).apply { width = dp(44); gravity = Gravity.CENTER })
        header.addView(tv(store.t("omw"), 14f, C_GOLD, true).apply { width = dp(64); gravity = Gravity.CENTER })
        col.addView(header)
        col.addView(space(6))
        standings.forEachIndexed { i, r ->
            val c = card()
            val rowView = row()
            rowView.addView(tv("${i + 1}", 16f, C_GOLD, true).apply { width = dp(32) })
            rowView.addView(tv(r.player.name, 16f, C_WHITE, true).apply { layoutParams = lpW(1f) })
            rowView.addView(tv("${r.points}", 17f, C_WHITE, true).apply { width = dp(44); gravity = Gravity.CENTER })
            rowView.addView(tv("${(r.omw * 100).toInt()}%", 14f, C_GREY).apply { width = dp(64); gravity = Gravity.CENTER })
            c.addView(rowView)
            c.addView(tv("${r.wins}${store.t("wins")} • ${r.draws}${store.t("draws")} • ${r.losses}${store.t("losses")}  |  ${store.t("games")}: ${r.gameWins}-${r.gameLosses}  |  ${store.t("game_pct")}: ${(r.gameWinPct * 100).toInt()}%", 13f, C_GREY))
            col.addView(c)
            col.addView(space(6))
        }
        scroll.addView(col)
        return scroll
    }
}
