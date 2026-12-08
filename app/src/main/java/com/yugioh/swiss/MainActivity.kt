package com.yugioh.swiss

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.widget.HorizontalScrollView
import android.widget.ImageView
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
private val C_GOLD_LIGHT = Color.parseColor("#FFF6C9")
private val C_GOLD_MID = Color.parseColor("#F5D76E")
private val C_GOLD_DEEP = Color.parseColor("#9A7418")
private val C_BRONZE = Color.parseColor("#6B4E0F")
private val C_PLATE_TEXT = Color.parseColor("#241A02")
private val C_DARK_PLATE_TOP = Color.parseColor("#4A5C9E")
private val C_DARK_PLATE_BOT = Color.parseColor("#1B2342")

class MainActivity : Activity() {
    private lateinit var store: Store
    private var screen = 0 // 0 list, 1 settings, 2 detail, 3 roster
    private var detailId: String? = null
    private var tab = 0 // 0 players, 1 pairings, 2 standings
    private var koSize = 4 // knockout size selected in the prompt (2 / 4 / 8 / 16 / 32)
    private var createKoCut = 8 // knockout cut chosen when creating a tournament (0 = none)
    private val selectedRoster = mutableSetOf<String>() // roster ids picked for this tournament
    // v1.4: scroll position of the last fully rendered screen, so a refresh
    // (render()) does not jump back to the top. Only restored when the
    // screen/tab/tournament are unchanged; navigation starts at the top.
    private var lastScreen = -1
    private var lastTab = -1
    private var lastDetailId: String? = null
    // v1.4: cached constant state of the background art. Reusing it avoids
    // re-decoding the background on every render(), which was part of the flicker.
    private var bgState: Drawable.ConstantState? = null
    // v1.5: refresh the knockout "advance" button after a score is entered
    // in place in the bracket (no full render(), so the screen does not jump).
    // Set each time pairingsView() is built; bracket score taps invoke it.
    private var refreshKoAdv: (() -> Unit)? = null
    // v1.6: which bottom bar pairingsView() built for this render ("ko" /
    // "done" / "swiss"). A Swiss score tap can flip swissComplete, changing
    // the branch — the tap handler compares and re-renders when it changes,
    // so the knockout prompt appears at once instead of only after the user
    // exits and re-enters (v1.5 user-reported bug).
    private var bottomBranch = ""

    private fun bottomBranchOf(t: Tournament): String = when {
        t.knockoutStarted -> "ko"
        // v1.7: a knockout-only tournament with no bracket yet has its own
        // bottom bar (draw & start) instead of the Swiss "generate round".
        t.knockoutOnly -> "ko_draw"
        t.swissComplete -> "done"
        else -> "swiss"
    }

    // v1.6: winner marking — a ☆ before the name, gold + bold. A draw
    // highlights nobody; an unplayed match highlights nobody either.
    private fun paintWinnerName(nameTv: TextView, name: String, isWinner: Boolean, played: Boolean) {
        nameTv.text = if (isWinner) "☆ $name" else name
        nameTv.setTextColor(if (isWinner) C_GOLD_SOFT else if (played) C_GREY else C_WHITE)
        nameTv.typeface = if (isWinner) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    // Same winner marking for the Swiss match card, which shows both names
    // in ONE TextView ("A  vs  B") — a span keeps the layout identical and
    // only the winner's part turns gold + bold with a ☆. Loser stays
    // white + bold, as before; a draw (1-1) marks neither player.
    private fun matchNamesText(p1Name: String, p2Name: String, winnerId: String?, p1Id: String, p2Id: String): CharSequence {
        val p1Text = if (winnerId == p1Id) "☆ $p1Name" else p1Name
        val p2Text = if (winnerId == p2Id) "☆ $p2Name" else p2Name
        val full = "$p1Text  vs  $p2Text"
        val sp = SpannableString(full)
        if (winnerId == p1Id) {
            sp.setSpan(ForegroundColorSpan(C_GOLD_SOFT), 0, p1Text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(StyleSpan(Typeface.BOLD), 0, p1Text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (winnerId == p2Id) {
            val start = p1Text.length + 6 // "  vs  " is 6 chars
            sp.setSpan(ForegroundColorSpan(C_GOLD_SOFT), start, start + p2Text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(StyleSpan(Typeface.BOLD), start, start + p2Text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sp
    }

    // v1.5 (v1.4 bug fix): the Tournament captured when a view was built
    // goes stale as soon as any score is saved, because Store replaces it
    // with a new copy. Always re-fetch the fresh copy before mutating.
    private fun fresh(t: Tournament): Tournament = store.tournament(t.id) ?: t

    private fun findScrollView(v: View?): ScrollView? {
        if (v == null) return null
        if (v is ScrollView) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val found = findScrollView(v.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    // v1.5: draws the gold elbow connector lines between bracket columns.
    // Each triple is (feeder1CentreY, feeder2CentreY, targetCentreY) in px,
    // relative to the match area below the column headers.
    // v1.8: brighter, higher-contrast lines — a dark-gold outline under a
    // bright-gold core, so the elbows stand out against the dark background
    // art. Stroke widths are density-scaled (dp, not raw px); the old 4px
    // line was ~1.5dp on a dense screen.
    private class BracketConnectorView(ctx: android.content.Context, private val connectors: List<Triple<Float, Float, Float>>) : View(ctx) {
        private val density = resources.displayMetrics.density
        private val outlinePaint = Paint().apply {
            color = Color.parseColor("#7A5C14")
            strokeWidth = 5.5f * density
            style = Paint.Style.STROKE
            isAntiAlias = true
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val paint = Paint().apply {
            color = C_GOLD_SOFT
            strokeWidth = 3f * density
            style = Paint.Style.STROKE
            isAntiAlias = true
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val midX = w / 2f
            for ((y1, y2, yt) in connectors) {
                // Outline first, bright core on top.
                for (p in listOf(outlinePaint, paint)) {
                    canvas.drawLine(0f, y1, midX, y1, p)
                    canvas.drawLine(0f, y2, midX, y2, p)
                    canvas.drawLine(midX, y1, midX, y2, p)
                    canvas.drawLine(midX, yt, w, yt, p)
                }
            }
        }
    }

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

    // ---------- Yu-Gi-Oh! card name-plate 3D buttons (v1.3) ----------
    // Raised like the "卡名" name plate on a Yu-Gi-Oh! card: a dark bronze
    // shadow layer shows at the bottom edge, a bright metallic gold gradient
    // on top, dark text. Dark version for unselected / secondary buttons.
    private fun plateLayer(gold: Boolean, pressed: Boolean, dim: Boolean = false): Drawable {
        val shadow = GradientDrawable().apply {
            setColor(if (gold) Color.parseColor("#4A3405") else Color.parseColor("#0A0E22"))
            cornerRadius = dp(12).toFloat()
        }
        val colors = when {
            dim && gold -> intArrayOf(Color.parseColor("#C9C2AC"), Color.parseColor("#9A9178"), Color.parseColor("#6E6752"))
            dim -> intArrayOf(Color.parseColor("#4A4F66"), Color.parseColor("#2A2E42"))
            gold && pressed -> intArrayOf(Color.parseColor("#E8C766"), Color.parseColor("#C9A227"), Color.parseColor("#8C6D1F"))
            gold -> intArrayOf(C_GOLD_LIGHT, C_GOLD_MID, C_GOLD, C_GOLD_DEEP)
            pressed -> intArrayOf(Color.parseColor("#2E3A6E"), Color.parseColor("#141B36"))
            else -> intArrayOf(C_DARK_PLATE_TOP, Color.parseColor("#2A3560"), C_DARK_PLATE_BOT)
        }
        val face = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply {
            cornerRadius = dp(10).toFloat()
            setStroke(dp(2), if (gold) C_BRONZE else C_GOLD)
        }
        return LayerDrawable(arrayOf(shadow, face)).apply {
            setLayerInset(1, 0, 0, 0, dp(4))
        }
    }

    private fun plateBackground(gold: Boolean): Drawable {
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), plateLayer(gold, pressed = true))
            addState(intArrayOf(-android.R.attr.state_enabled), plateLayer(gold, pressed = false, dim = true))
            addState(intArrayOf(), plateLayer(gold, pressed = false))
        }
    }

    private fun tv(text: String, sizeSp: Float = 16f, color: Int = C_WHITE, bold: Boolean = false): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
    }

    private fun goldButton(text: String, iconRes: Int? = null, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            setTextColor(C_PLATE_TEXT)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(dp(1).toFloat(), 0f, dp(1).toFloat(), Color.parseColor("#FFF3C4"))
            background = plateBackground(true)
            if (iconRes != null) withIcon(this, iconRes, C_PLATE_TEXT)
            setOnClickListener { onClick() }
            minHeight = dp(52)
        }
    }

    // Big bottom-screen button (v1.3): tall, full-width, large text.
    private fun bigButton(text: String, iconRes: Int? = null, onClick: () -> Unit): Button {
        return goldButton(text, iconRes, onClick).apply {
            textSize = 20f
            minHeight = dp(76)
        }
    }

    private fun outlineButton(text: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            setTextColor(C_GOLD_SOFT)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            background = plateBackground(false)
            setOnClickListener { onClick() }
            minHeight = dp(52)
        }
    }

    private fun chip(text: String, selected: Boolean, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (selected) C_PLATE_TEXT else C_WHITE)
            if (selected) setShadowLayer(dp(1).toFloat(), 0f, dp(1).toFloat(), Color.parseColor("#FFF3C4"))
            background = plateBackground(selected)
            setOnClickListener { onClick() }
            minHeight = dp(44)
        }
    }

    // v2.0: vector icons. The drawables are drawn black and tinted here to
    // match the text next to them (gold on a selected tab, dark on a gold
    // button); set as compound drawables so the plate button styling is kept.
    private fun iconDrawable(res: Int, color: Int): Drawable {
        val d = resources.getDrawable(res, theme).mutate()
        d.setTint(color)
        return d
    }

    private fun withIcon(v: TextView, res: Int, color: Int) {
        v.setCompoundDrawablesWithIntrinsicBounds(iconDrawable(res, color), null, null, null)
        v.compoundDrawablePadding = dp(6)
    }

    // v2.0: repaint one quick-score chip in place (same look as chip()).
    private fun paintScoreChip(b: Button, selected: Boolean) {
        b.setTextColor(if (selected) C_PLATE_TEXT else C_WHITE)
        if (selected) b.setShadowLayer(dp(1).toFloat(), 0f, dp(1).toFloat(), Color.parseColor("#FFF3C4")) else b.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        b.background = plateBackground(selected)
    }

    // v2.0: one quick-score row — a player's name + "2-0" / "2-1" chips for
    // that player. [current] is the recorded (p1Games, p2Games), or null if
    // the match is unplayed. Chips are collected in [out] when given, so the
    // caller can repaint the selected state in place after a tap.
    private fun quickScoreRow(name: String, scores: List<QuickScore>, current: Pair<Int, Int>?, onTap: (QuickScore) -> Unit, out: MutableList<Pair<Button, QuickScore>>? = null): View {
        val r = row()
        r.addView(tv(name, 14f, C_GREY).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
        })
        scores.forEach { q ->
            val selected = current != null && current.first == q.p1Games && current.second == q.p2Games
            val b = chip(q.label, selected) { onTap(q) }
            b.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) }
            r.addView(b)
            out?.add(b to q)
        }
        return r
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
        // v1.4 BUG FIX — root cause of the shake + jump-to-top: every click
        // called render(), which rebuilt the WHOLE view hierarchy with
        // setContentView(frame), created a brand-new ScrollView starting at
        // scrollY = 0, and re-decoded the background art. So remember the
        // scroll position when we stay on the same screen/tab/tournament,
        // and restore it after the new hierarchy is laid out.
        val sameView = screen == lastScreen && tab == lastTab && detailId == lastDetailId
        val restoreY = if (sameView) findScrollView(findViewById(android.R.id.content))?.scrollY ?: -1 else -1
        // Full-screen background (v1.8): Dark Magician + Yugi on a starry
        // background (vertical art, so CENTER_CROP crops very little on a
        // phone); a dark scrim keeps text and buttons readable.
        val frame = FrameLayout(this)
        frame.addView(ImageView(this).apply {
            // v1.4: reuse the cached background instead of re-decoding it.
            val cachedState = bgState
            if (cachedState != null) {
                setImageDrawable(cachedState.newDrawable())
            } else {
                val d = resources.getDrawable(R.drawable.bg_yugi, theme)
                bgState = d.constantState
                setImageDrawable(d)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#D90B1026"), Color.parseColor("#800B1026"), Color.parseColor("#D90B1026"))
            )
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        frame.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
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
            // v2.0: real vector gear icon instead of the ⚙️ emoji.
            withIcon(this, R.drawable.ic_settings, C_GOLD)
            setOnClickListener { screen = 1; render() }
        })
        root.addView(bar)

        val content: View = when (screen) {
            0 -> listView()
            1 -> settingsView()
            2 -> {
                val t = detailId?.let { store.tournament(it) }
                if (t == null) { screen = 0; render(); return }
                detailView(t)
            }
            else -> rosterView()
        }
        // v1.4 (item 1): the content view used to be added with no layout
        // params, so it defaulted to WRAP_CONTENT height — the list never
        // filled the screen and the bottom button bar sat right under the
        // content in the middle of the screen (v1.3 screenshot). Fill the
        // whole screen so the pinned bottom bar really sits at the bottom,
        // empty list or long list alike.
        content.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        root.addView(content)
        setContentView(frame)
        lastScreen = screen; lastTab = tab; lastDetailId = detailId
        if (restoreY > 0) {
            val sv = findScrollView(frame)
            sv?.post { sv.scrollTo(0, restoreY) }
        }
    }

    // ---------- list ----------
    private fun listView(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this)
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val list = store.tournaments
        if (list.isEmpty()) {
            inner.addView(tv(store.t("no_tournaments"), 17f, C_GREY).apply { gravity = Gravity.CENTER })
        } else {
            list.forEach { t ->
                val c = card()
                val titleRow = row()
                titleRow.addView(tv(t.name, 19f, C_WHITE, true).apply { layoutParams = lpW(1f) })
                titleRow.addView(tv(store.t("delete"), 15f, C_RED).apply {
                    setOnClickListener { confirmDelete(t) }
                })
                c.addView(titleRow)
                c.addView(tv("${t.date} • ${t.players.size} ${store.t("player_count")} • ${if (t.knockoutOnly) store.t("knockout_only") else "${store.t("rounds")}: ${if (t.totalRounds > 0) t.totalRounds.toString() else store.t("rounds_auto")} • ${when { t.knockoutCut > 0 -> store.tf("knockout_cut_set", t.knockoutCut); t.knockoutCut == 0 -> store.t("knockout_cut_none"); else -> store.t("knockout_cut_unset") }}"}", 14f, C_GREY))
                c.addView(tv(when {
                    t.finished -> store.t("finished")
                    t.started -> store.t("in_progress")
                    else -> store.t("not_started")
                }, 14f, if (t.finished) C_GREEN else C_GOLD_SOFT, true))
                c.setOnClickListener { detailId = t.id; tab = 0; screen = 2; koSize = if (t.knockoutCut > 0) t.knockoutCut else if (t.players.size >= 4) 4 else 2; selectedRoster.clear(); render() }
                inner.addView(c)
                inner.addView(space(12))
            }
        }
        scroll.addView(inner)
        col.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // Bottom bar (v1.3): big "添加选手" directly above big "新建比赛".
        // v1.7: "新建比赛" is split in two halves — left 淘汰赛 (knockout
        // only), right 瑞士轮 (the existing Swiss flow). Same gold plate
        // style and height, still pinned to the very bottom.
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg(Color.parseColor("#CC161D3A"), 14)
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        val addPlayers = bigButton(store.t("add_player"), R.drawable.ic_add_player) { screen = 3; render() }
        addPlayers.layoutParams = lpW()
        bottom.addView(addPlayers)
        bottom.addView(space(12))
        val createRow = row()
        val koBtn = bigButton(store.t("knockout"), R.drawable.ic_knockout) { showCreateKnockoutDialog() }.apply {
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) }
        }
        val swissBtn = bigButton(store.t("swiss"), R.drawable.ic_swiss) { showCreateDialog() }.apply {
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) }
        }
        createRow.addView(koBtn)
        createRow.addView(swissBtn)
        bottom.addView(createRow)
        col.addView(bottom)
        return col
    }

    // v1.7: knockout-only creation — name only. No rounds, no knockout cut:
    // the bracket is drawn at random once players are added.
    private fun showCreateKnockoutDialog() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val nameEd = edit(store.t("tournament_name_hint"))
        col.addView(nameEd)
        col.addView(space(10))
        col.addView(tv(store.t("ko_only_create_note"), 14f, C_GREY))
        AlertDialog.Builder(this)
            .setTitle(store.t("knockout_only"))
            .setView(col)
            .setPositiveButton(store.t("create")) { _, _ ->
                val tr = store.createKnockoutTournament(nameEd.text.toString())
                detailId = tr.id; tab = 0; screen = 2; selectedRoster.clear(); render()
            }
            .setNegativeButton(store.t("cancel"), null)
            .show()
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
                b.background = plateBackground(selected)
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
        scroll.addView(col)
        return scroll
    }

    // ---------- roster (moved out of Settings in v1.3) ----------
    private fun rosterView(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        col.addView(tv(store.t("roster"), 20f, C_WHITE, true))
        col.addView(space(4))
        col.addView(tv(store.t("roster_hint"), 13f, C_GREY))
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
        val rAdd = goldButton(store.t("add_player"), R.drawable.ic_add_player) {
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
        col.addView(tv(when {
            // v1.7: a knockout-only tournament shows its mode (and the
            // bracket size once drawn) instead of a Swiss knockout cut.
            t.knockoutOnly && t.knockoutStarted -> store.tf("knockout_cut_set", t.knockoutSize)
            t.knockoutOnly -> store.t("knockout_only")
            t.knockoutCut > 0 -> store.tf("knockout_cut_set", t.knockoutCut)
            t.knockoutCut == 0 -> store.t("knockout_cut_none")
            else -> store.t("knockout_cut_unset")
        }, 14f, C_GOLD_SOFT, true).apply { setPadding(dp(16), dp(4), dp(16), 0) })
        if (t.finished) {
            val label = if (t.knockoutFinished) store.t("knockout_finished") else store.t("tournament_finished")
            col.addView(tv("★ $label", 16f, C_GOLD_SOFT, true).apply { setPadding(dp(16), dp(8), dp(16), 0) })
        }
        val tabs = row().apply { setPadding(dp(16), dp(12), dp(16), dp(12)) }
        // v2.0: real vector icons instead of the 👥 / ⚔️ / 🏆 emoji.
        listOf(Triple(R.drawable.ic_players, store.t("players"), 0), Triple(R.drawable.ic_pairings, store.t("pairings"), 1), Triple(R.drawable.ic_standings, store.t("standings"), 2)).forEach { (icon, label, idx) ->
            val b = chip(label, tab == idx) { tab = idx; render() }
            withIcon(b, icon, if (tab == idx) C_GOLD_SOFT else C_WHITE)
            b.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) leftMargin = dp(8)
            }
            tabs.addView(b)
        }
        col.addView(tabs)
        val tabView = when (tab) {
            0 -> playersView(t)
            1 -> pairingsView(t)
            else -> standingsView(t)
        }
        // v1.4: let the tab content fill the space below the tabs, so the
        // pairings bottom bar (generate round / knockout) is pinned at the
        // bottom instead of floating under the content.
        tabView.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        col.addView(tabView)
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
            val add = goldButton(store.t("add_player"), R.drawable.ic_add_player) {
                val err = store.addPlayer(fresh(t), nameEd.text.toString(), deckEd.text.toString())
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
            var addSelBtn: Button? = null
            if (available.isEmpty()) {
                col.addView(tv(store.t("no_saved_players"), 14f, C_GREY))
            } else {
                available.forEach { rp ->
                    val label = if (rp.deck.isNotBlank()) "${rp.name} (${rp.deck})" else rp.name
                    val b = chip("${if (selectedRoster.contains(rp.id)) "✓ " else "＋ "}$label", selectedRoster.contains(rp.id)) {}
                    // v1.4: repaint this chip in place, no full render().
                    // (listener set after creation so it can reference b)
                    b.setOnClickListener {
                        if (selectedRoster.contains(rp.id)) selectedRoster.remove(rp.id) else selectedRoster.add(rp.id)
                        val sel = selectedRoster.contains(rp.id)
                        b.text = "${if (sel) "✓ " else "＋ "}$label"
                        b.setTextColor(if (sel) C_PLATE_TEXT else C_WHITE)
                        if (sel) b.setShadowLayer(dp(1).toFloat(), 0f, dp(1).toFloat(), Color.parseColor("#FFF3C4")) else b.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                        b.background = plateBackground(sel)
                        addSelBtn?.isEnabled = selectedRoster.isNotEmpty()
                    }
                    b.layoutParams = lpW()
                    col.addView(b)
                    col.addView(space(6))
                }
                col.addView(space(6))
                val addSel = goldButton(store.t("add_selected")) {
                    store.addPlayersFromRoster(fresh(t), selectedRoster.toList())
                    selectedRoster.clear()
                    render()
                }
                addSel.layoutParams = lpW()
                addSel.isEnabled = selectedRoster.isNotEmpty()
                addSelBtn = addSel
                col.addView(addSel)
            }
            col.addView(space(16))
            // v1.7: knockout-only — draw the bracket once players are in.
            // The draw shuffles the players at random; after it, the
            // tournament counts as started and players can no longer change.
            if (t.knockoutOnly && !t.knockoutStarted) {
                val draw = goldButton(store.t("draw_and_start")) {
                    val err = store.startKnockoutOnly(fresh(t))
                    if (err != null) toast(store.t(err)) else { tab = 1; render() }
                }
                draw.layoutParams = lpW()
                draw.isEnabled = t.players.size >= 2
                col.addView(draw)
                col.addView(space(16))
            }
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
                        val err = store.removePlayer(fresh(t), p.id)
                        if (err != null) toast(store.t(err)) else render()
                    }
                })
            }
            c.addView(r)
            col.addView(c)
            col.addView(space(8))
        }
        col.addView(tv(if (t.knockoutOnly) store.t("ko_only_note") else store.t("min_players_note"), 13f, C_GREY))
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
            // v1.6: winner gets a ☆ + gold highlight (draw: neither player).
            val namesTv = tv("", 17f, C_WHITE, true)
            namesTv.text = matchNamesText(p1?.name ?: "?", p2?.name ?: "?", m.winnerId(), m.p1Id, m.p2Id ?: "")
            c.addView(namesTv)
            c.addView(space(10))
            // v2.0: quick-score buttons — one row per player ("2-0" / "2-1"
            // = that player wins by that margin) plus a "1-1" draw button
            // in Swiss rounds (knockout has no draw). Tapping a button
            // records the result at once; tapping a different button
            // changes it; the selected button stays gold.
            val current = if (m.played) m.p1Games to m.p2Games else null
            val scoreChips = mutableListOf<Pair<Button, QuickScore>>()
            val notPlayedTv = tv(store.t("not_played"), 13f, C_GREY)
            fun repaintScores(sel: Pair<Int, Int>) {
                scoreChips.forEach { (b, q) -> paintScoreChip(b, q.p1Games == sel.first && q.p2Games == sel.second) }
            }
            fun recordScore(q: QuickScore) {
                // v1.5: re-fetch the FRESH tournament first. In v1.4 this
                // handler used the stale `t` captured when the view was
                // built, so each tap overwrote the stored tournament from
                // the stale base and only the last tapped score survived.
                val cur = fresh(t)
                if (cur.finished) return
                if (isKnockout) {
                    val err = store.setKnockoutResult(cur, roundNumber, m.id, q.p1Games, q.p2Games)
                    if (err != null) { toast(store.t(err)); return }
                } else {
                    store.setResult(cur, roundNumber, m.id, q.p1Games, q.p2Games)
                }
                // v1.6: repaint this match's winner marking in place
                // (☆ + gold on the winner, nobody on a 1-1 draw).
                val w2 = if (q.p1Games > q.p2Games) m.p1Id else if (q.p2Games > q.p1Games) m.p2Id else null
                namesTv.text = matchNamesText(p1?.name ?: "?", p2?.name ?: "?", w2, m.p1Id, m.p2Id ?: "")
                repaintScores(q.p1Games to q.p2Games)
                notPlayedTv.visibility = View.GONE
                // v1.6: this tap may have changed which bottom bar
                // applies (e.g. the last Swiss round just completed,
                // so the knockout prompt must appear now). Compare
                // against the branch this render was built with; if
                // it changed, re-render — render() restores scrollY
                // on the same screen/tab/tournament (v1.4), so the
                // screen still does not jump.
                val updatedT = store.tournament(t.id)
                if (updatedT != null && bottomBranchOf(updatedT) != bottomBranch) {
                    render()
                    return
                }
            }
            c.addView(quickScoreRow(p1?.name ?: "?", listOf(QuickScore.P1_WIN_2_0, QuickScore.P1_WIN_2_1), current, ::recordScore, scoreChips))
            c.addView(space(6))
            c.addView(quickScoreRow(p2?.name ?: "?", listOf(QuickScore.P2_WIN_2_0, QuickScore.P2_WIN_2_1), current, ::recordScore, scoreChips))
            if (!isKnockout) {
                c.addView(space(6))
                c.addView(quickScoreRow(store.t("draw"), listOf(QuickScore.DRAW), current, ::recordScore, scoreChips))
            }
            if (!m.played) c.addView(notPlayedTv)
        }
        return c
    }

    // ---------- knockout bracket (对阵图, v1.5) ----------
    // Columns left -> right, one per knockout round, then the champion column.
    // A match card is always centred on its two feeder matches (see
    // BracketLayout), with gold elbow connector lines between columns.
    // Rounds not yet generated show "待定" placeholder cards. Tapping a real
    // match opens a score dialog (BO3, no draw in knockout).
    private fun bracketView(t: Tournament): View {
        val byId = t.players.associateBy { it.id }
        val hScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = true }
        val row = row().apply { setPadding(dp(16), 0, dp(16), dp(8)) }
        if (t.knockoutOnly) {
            // v1.9: dynamic bracket — rounds are re-paired each round, so
            // round sizes are not fixed powers of two. knockoutSize holds
            // the player count; each round's card count comes from the
            // round counts, and labels are generic round numbers (the last
            // round is still 决赛). Connectors and tap-to-score are the
            // same as the fixed bracket below.
            val counts = BracketLayout.dynamicRoundCounts(t.knockoutSize)
            val totalRounds = counts.size.coerceAtLeast(1)
            val colH = BracketLayout.dynamicColumnHeight(counts, t.knockoutSize)
            for (roundIndex in 0 until totalRounds) {
                val round = t.knockoutRounds.firstOrNull { it.number == roundIndex + 1 }
                row.addView(dynamicBracketColumn(t, roundIndex, round, byId, counts, colH))
                val connectors: List<Triple<Int, Int, Int>> = if (roundIndex == totalRounds - 1) {
                    val y = BracketLayout.dynamicMatchCenter(counts, t.knockoutSize, roundIndex, 0)
                    listOf(Triple(y, y, y))
                } else {
                    (0 until counts[roundIndex + 1]).map { i ->
                        BracketLayout.dynamicConnectorYs(counts, t.knockoutSize, roundIndex + 1, i)
                    }
                }
                row.addView(bracketConnectorColumn(connectors, colH))
            }
            row.addView(dynamicChampionColumn(t, byId, counts, colH))
            hScroll.addView(row)
            return hScroll
        }
        val size = t.knockoutSize
        val totalRounds = Knockout.totalRoundsFor(size).coerceAtLeast(1)
        val colH = BracketLayout.columnHeight(size)
        for (roundIndex in 0 until totalRounds) {
            val round = t.knockoutRounds.firstOrNull { it.number == roundIndex + 1 }
            row.addView(bracketColumn(t, roundIndex, round, byId, colH))
            // Connector into the next column (next round, or the champion column).
            val connectors: List<Triple<Int, Int, Int>> = if (roundIndex == totalRounds - 1) {
                val y = BracketLayout.matchCenter(roundIndex, 0)
                listOf(Triple(y, y, y))
            } else {
                (0 until BracketLayout.matchesInRound(size, roundIndex + 1)).map { i ->
                    BracketLayout.connectorYs(roundIndex + 1, i)
                }
            }
            row.addView(bracketConnectorColumn(connectors, colH))
        }
        row.addView(championColumn(t, byId, colH, totalRounds))
        hScroll.addView(row)
        return hScroll
    }

    private fun bracketColumn(t: Tournament, roundIndex: Int, round: Round?, byId: Map<String, Player>, colH: Int): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(BracketLayout.COLUMN_W), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        col.addView(tv(store.t(Knockout.stageKey(t.knockoutSize, roundIndex)), 14f, C_GOLD_SOFT, true).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BracketLayout.HEADER_H))
            gravity = Gravity.CENTER
        })
        val area = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(colH))
        }
        val count = BracketLayout.matchesInRound(t.knockoutSize, roundIndex)
        for (i in 0 until count) {
            val top = BracketLayout.matchTop(roundIndex, i)
            val prevBottom = if (i == 0) 0 else BracketLayout.matchTop(roundIndex, i - 1) + BracketLayout.CARD_H
            val spacerH = top - prevBottom
            if (spacerH > 0) area.addView(space(spacerH))
            val m = round?.matches?.getOrNull(i)
            if (m != null) area.addView(bracketMatchCard(t, roundIndex + 1, m, byId))
            else area.addView(bracketPlaceholderCard())
        }
        col.addView(area)
        return col
    }

    // v1.9: one column of a DYNAMIC knockout-only bracket. Same structure
    // as bracketColumn, but the card count / positions come from the
    // dynamic round counts, and the header is a generic round number
    // ("第 N 轮") except the last round, which is still 决赛.
    private fun dynamicBracketColumn(t: Tournament, roundIndex: Int, round: Round?, byId: Map<String, Player>, counts: List<Int>, colH: Int): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(BracketLayout.COLUMN_W), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val isFinal = roundIndex == counts.size - 1
        val label = if (isFinal) store.t("final") else store.tf("round", roundIndex + 1)
        col.addView(tv(label, 14f, C_GOLD_SOFT, true).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BracketLayout.HEADER_H))
            gravity = Gravity.CENTER
        })
        val area = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(colH))
        }
        // v1.9: real matches first, the bye card last — the dynamic layout
        // expects the bye to be the last card of the round. New draws
        // already store it last; this also fixes the display of a v1.8
        // save, where byes were stored first (padded bracket).
        val ordered = round?.matches?.sortedBy { if (it.bye) 1 else 0 }
        val count = counts[roundIndex]
        for (i in 0 until count) {
            val top = BracketLayout.dynamicMatchTop(counts, t.knockoutSize, roundIndex, i)
            val prevBottom = if (i == 0) 0 else BracketLayout.dynamicMatchTop(counts, t.knockoutSize, roundIndex, i - 1) + BracketLayout.CARD_H
            val spacerH = top - prevBottom
            if (spacerH > 0) area.addView(space(spacerH))
            val m = ordered?.getOrNull(i)
            if (m != null) area.addView(bracketMatchCard(t, roundIndex + 1, m, byId))
            else area.addView(bracketPlaceholderCard())
        }
        col.addView(area)
        return col
    }

    // v1.9: champion column for a dynamic bracket — same gold champion
    // card, positioned at the final round's centre.
    private fun dynamicChampionColumn(t: Tournament, byId: Map<String, Player>, counts: List<Int>, colH: Int): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(BracketLayout.COLUMN_W), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        col.addView(tv("🏆 ${store.t("champion")}", 14f, C_GOLD_SOFT, true).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BracketLayout.HEADER_H))
            gravity = Gravity.CENTER
        })
        val area = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(colH))
        }
        val top = BracketLayout.dynamicMatchTop(counts, t.knockoutSize, counts.size - 1, 0)
        if (top > 0) area.addView(space(top))
        val champName = t.knockoutChampionId?.let { byId[it]?.name } ?: store.t("tbd")
        val champ = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BracketLayout.CARD_H))
            background = plateBackground(true)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            gravity = Gravity.CENTER
        }
        champ.addView(tv("🏆", 22f, C_PLATE_TEXT, true).apply { gravity = Gravity.CENTER })
        champ.addView(tv(champName, 16f, C_PLATE_TEXT, true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        area.addView(champ)
        col.addView(area)
        return col
    }

    private fun bracketConnectorColumn(connectors: List<Triple<Int, Int, Int>>, colH: Int): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(BracketLayout.CONNECTOR_W), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        col.addView(space(BracketLayout.HEADER_H))
        val view = BracketConnectorView(this, connectors.map { (y1, y2, yt) ->
            Triple(dp(y1).toFloat(), dp(y2).toFloat(), dp(yt).toFloat())
        })
        view.layoutParams = LinearLayout.LayoutParams(dp(BracketLayout.CONNECTOR_W), dp(colH))
        col.addView(view)
        return col
    }

    private fun bracketPlayerRow(nameTv: TextView, gamesTv: TextView): View {
        val r = row()
        nameTv.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        gamesTv.apply {
            layoutParams = LinearLayout.LayoutParams(dp(30), ViewGroup.LayoutParams.WRAP_CONTENT)
            gravity = Gravity.END
        }
        r.addView(nameTv)
        r.addView(gamesTv)
        return r
    }

    private fun bracketMatchCard(t: Tournament, roundNumber: Int, m: Match, byId: Map<String, Player>): View {
        val p1 = byId[m.p1Id]
        val p2 = m.p2Id?.let { byId[it] }
        val c = card().apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BracketLayout.CARD_H))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        // v1.8: a bye match (knockout-only draw with a non-power-of-two
        // player count). The player advances automatically — no score to
        // enter, so the card shows the ☆ winner + "轮空，直接晋级" and has
        // no tap-to-score handler. (A bye's p1Games is -1, so the normal
        // score row below would print "-1" — it must not run for byes.)
        if (m.bye) {
            val name1 = tv(p1?.name ?: "?", 15f)
            paintWinnerName(name1, p1?.name ?: "?", true, true)
            c.addView(bracketPlayerRow(name1, tv("", 15f, C_GOLD_SOFT, true)))
            c.addView(space(4))
            c.addView(tv(store.t("ko_bye_advances"), 14f, C_GOLD_SOFT, true).apply { gravity = Gravity.CENTER })
            c.addView(space(4))
            c.addView(tv(store.t("bye"), 12f, C_GREY).apply { gravity = Gravity.CENTER })
            return c
        }
        val winner = m.winnerId()
        // v1.6: winner gets a ☆ + gold + bold (same marking as Swiss cards).
        val name1 = tv(p1?.name ?: "?", 15f)
        paintWinnerName(name1, p1?.name ?: "?", winner == m.p1Id, m.played)
        val games1 = tv(if (m.played) "${m.p1Games}" else "–", 15f, C_GOLD_SOFT, true)
        val name2 = tv(p2?.name ?: "?", 15f)
        paintWinnerName(name2, p2?.name ?: "?", winner == m.p2Id, m.played)
        val games2 = tv(if (m.played) "${m.p2Games}" else "–", 15f, C_GOLD_SOFT, true)
        c.addView(bracketPlayerRow(name1, games1))
        c.addView(space(4))
        c.addView(bracketPlayerRow(name2, games2))
        c.addView(space(4))
        c.addView(tv(if (m.played) "" else store.t("not_played"), 12f, C_GREY).apply {
            visibility = if (m.played) View.GONE else View.VISIBLE
        })
        if (!t.finished) {
            c.setOnClickListener {
                showKoScoreDialog(t, roundNumber, m, byId, name1, games1, name2, games2)
            }
        }
        return c
    }

    private fun bracketPlaceholderCard(): View {
        val c = card().apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BracketLayout.CARD_H))
            background = bg(C_SURFACE2, 14)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val tbd = store.t("tbd")
        c.addView(tv("$tbd vs $tbd", 14f, C_GREY).apply { gravity = Gravity.CENTER })
        c.addView(space(8))
        c.addView(tv(store.t("not_played"), 13f, C_GREY).apply { gravity = Gravity.CENTER })
        return c
    }

    private fun championColumn(t: Tournament, byId: Map<String, Player>, colH: Int, totalRounds: Int): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(BracketLayout.COLUMN_W), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        col.addView(tv("🏆 ${store.t("champion")}", 14f, C_GOLD_SOFT, true).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BracketLayout.HEADER_H))
            gravity = Gravity.CENTER
        })
        val area = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(colH))
        }
        val top = BracketLayout.matchTop(totalRounds - 1, 0)
        if (top > 0) area.addView(space(top))
        val champName = t.knockoutChampionId?.let { byId[it]?.name } ?: store.t("tbd")
        val champ = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BracketLayout.CARD_H))
            background = plateBackground(true)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            gravity = Gravity.CENTER
        }
        champ.addView(tv("🏆", 22f, C_PLATE_TEXT, true).apply { gravity = Gravity.CENTER })
        champ.addView(tv(champName, 16f, C_PLATE_TEXT, true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        area.addView(champ)
        col.addView(area)
        return col
    }

    /** Score dialog for one knockout match: BO3, no draw. Repaints the tapped
     *  card in place (no full render, so the bracket does not jump). */
    private fun showKoScoreDialog(t: Tournament, roundNumber: Int, m: Match, byId: Map<String, Player>,
                                  name1: TextView, games1: TextView, name2: TextView, games2: TextView) {
        val p1 = byId[m.p1Id]
        val p2 = m.p2Id?.let { byId[it] }
        val title = "${p1?.name ?: "?"} vs ${p2?.name ?: "?"}"
        // v2.0: quick-score buttons, same as the Swiss match card — one row
        // per player ("2-0" / "2-1" = that player wins by that margin).
        // Knockout has no draw. Tapping a different button changes the
        // recorded score; the card repaints in place.
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        var dialog: AlertDialog? = null
        val current = if (m.played) m.p1Games to m.p2Games else null
        fun tap(q: QuickScore) {
            // v1.5: fresh tournament first (same stale-copy bug as Swiss scores).
            val cur = fresh(t)
            if (cur.finished) { dialog?.dismiss(); return }
            val err = store.setKnockoutResult(cur, roundNumber, m.id, q.p1Games, q.p2Games)
            if (err != null) { toast(store.t(err)); return }
            val updated = store.tournament(t.id)
                ?.knockoutRounds?.firstOrNull { it.number == roundNumber }
                ?.matches?.firstOrNull { it.id == m.id }
            if (updated != null) {
                games1.text = "${updated.p1Games}"
                games2.text = "${updated.p2Games}"
                // v1.6: winner gets a ☆ + gold + bold, in place.
                val w = updated.winnerId()
                paintWinnerName(name1, p1?.name ?: "?", w == updated.p1Id, true)
                paintWinnerName(name2, p2?.name ?: "?", w == updated.p2Id, true)
            }
            dialog?.dismiss()
            refreshKoAdv?.invoke()
        }
        col.addView(quickScoreRow(p1?.name ?: "?", listOf(QuickScore.P1_WIN_2_0, QuickScore.P1_WIN_2_1), current, ::tap))
        col.addView(space(8))
        col.addView(quickScoreRow(p2?.name ?: "?", listOf(QuickScore.P2_WIN_2_0, QuickScore.P2_WIN_2_1), current, ::tap))
        dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(col)
            .setNegativeButton(store.t("cancel"), null)
            .create()
        dialog.show()
    }

    private fun pairingsView(t: Tournament): View {
        refreshKoAdv = null // only set below, when a knockout is in progress
        // v1.6: remember which bottom bar this render builds, so a score tap
        // can tell whether the branch changed (e.g. Swiss just completed).
        bottomBranch = bottomBranchOf(t)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this)
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(8))
        }
        val byId = t.players.associateBy { it.id }
        // v1.5: knockout is shown as a bracket (对阵图), not a list.
        // Swiss rounds stay as the newest-first list below it.
        if (t.knockoutStarted) {
            inner.addView(tv(store.t("knockout"), 19f, C_GOLD_SOFT, true))
            inner.addView(tv(store.t("tap_match_to_score"), 13f, C_GREY))
            inner.addView(space(8))
            // v1.7: re-draw while no knockout match has been played yet.
            // Same players, new random pairing; gone once a score is in.
            if (t.knockoutOnly && t.knockoutCanRedraw) {
                val redraw = outlineButton(store.t("redraw")) {
                    val err = store.redrawKnockout(fresh(t))
                    if (err != null) toast(store.t(err)) else render()
                }
                redraw.layoutParams = lpW()
                inner.addView(redraw)
                inner.addView(space(8))
            }
            inner.addView(bracketView(t))
            inner.addView(space(8))
        }
        if (t.rounds.isEmpty()) {
            if (t.knockoutOnly && !t.knockoutStarted) {
                // v1.7: no bracket yet — explain the draw here; the draw
                // button itself lives in the pinned bottom bar below.
                inner.addView(tv(store.t("ko_only_hint"), 14f, C_GREY))
            } else {
                inner.addView(tv(store.t("not_started"), 16f, C_GREY))
            }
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
                        val err = store.advanceKnockout(fresh(t))
                        if (err != null) toast(store.t(err)) else render()
                    }
                    adv.layoutParams = lpW()
                    adv.isEnabled = allPlayed
                    bottom.addView(adv)
                    val koHint = tv(store.t("enter_results_first"), 13f, C_GREY).apply { setPadding(0, dp(8), 0, 0) }
                    koHint.visibility = if (allPlayed) View.GONE else View.VISIBLE
                    bottom.addView(koHint)
                    // v1.5: bracket scores are entered in place (dialog, no
                    // render), so refresh this button/hint from fresh state
                    // after each score tap instead of waiting for a render.
                    // v1.6: also refresh the label — once the final is
                    // generated the button must say "finish" instead of
                    // "generate next round" (same stale-bar family of bug).
                    refreshKoAdv = {
                        val cur = fresh(t)
                        val l = cur.knockoutRounds.lastOrNull()
                        val all = l != null && l.matches.all { it.played }
                        val final = l != null && l.matches.size == 1
                        adv.isEnabled = all
                        adv.text = if (final) store.t("finish_tournament") else store.t("generate_next_knockout")
                        koHint.visibility = if (all) View.GONE else View.VISIBLE
                    }
                }
                t.knockoutOnly -> {
                    // v1.7: knockout-only, no bracket drawn yet — draw it
                    // here. (knockoutStarted is the first branch, so this
                    // is only reached pre-draw.)
                    val draw = goldButton(store.t("draw_and_start")) {
                        val err = store.startKnockoutOnly(fresh(t))
                        if (err != null) toast(store.t(err)) else render()
                    }
                    draw.layoutParams = lpW()
                    draw.isEnabled = t.players.size >= 2
                    bottom.addView(draw)
                    bottom.addView(space(8))
                    bottom.addView(tv(store.t("ko_only_hint"), 13f, C_GREY))
                }
                t.swissComplete -> {
                    if (t.knockoutCut == 0) {
                        // Created with "No knockout": end with the Swiss standings, no prompt.
                        val fin = goldButton(store.t("finish_tournament")) {
                            AlertDialog.Builder(this)
                                .setTitle(store.t("finish_tournament"))
                                .setMessage(store.t("finish_confirm"))
                                .setPositiveButton(store.t("finish_tournament")) { _, _ -> store.finishTournament(fresh(t)); render() }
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
                        val sizeChips = mutableMapOf<Int, Button>()
                        validSizes.forEach { size ->
                            val b = chip(store.tf("top_n", size), koSize == size) {
                                koSize = size
                                // v1.4: repaint the chips in place, no full render().
                                sizeChips.forEach { (s2, b2) ->
                                    val sel = s2 == koSize
                                    b2.setTextColor(if (sel) C_PLATE_TEXT else C_WHITE)
                                    if (sel) b2.setShadowLayer(dp(1).toFloat(), 0f, dp(1).toFloat(), Color.parseColor("#FFF3C4")) else b2.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                                    b2.background = plateBackground(sel)
                                }
                            }
                            b.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) }
                            sizeChips[size] = b
                            sizeRow.addView(b)
                        }
                        qc.addView(sizeRow)
                        qc.addView(space(12))
                        val start = goldButton(store.t("start_knockout")) {
                            val err = store.startKnockout(fresh(t), koSize)
                            if (err != null) toast(store.t(err)) else render()
                        }
                        start.layoutParams = lpW()
                        qc.addView(start)
                        qc.addView(space(8))
                        val no = outlineButton(store.t("no_knockout")) {
                            store.declineKnockout(fresh(t)); render()
                        }
                        no.layoutParams = lpW()
                        qc.addView(no)
                        bottom.addView(qc)
                    }
                }
                else -> {
                    val gen = goldButton(store.t("generate_round")) {
                        val err = store.generateRound(fresh(t))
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
                            .setPositiveButton(store.t("finish_tournament")) { _, _ -> store.finishTournament(fresh(t)); render() }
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
        // v1.7: a knockout-only tournament has no Swiss points — show each
        // player's knockout record (wins • losses) instead of the points
        // table. The champion (if any) is already shown above.
        if (t.knockoutOnly) {
            val wins = mutableMapOf<String, Int>()
            val losses = mutableMapOf<String, Int>()
            for (round in t.knockoutRounds) for (m in round.matches) {
                // v1.8: a bye is not a win — the player just advances.
                if (m.bye || !m.played) continue
                val w = m.winnerId() ?: continue
                val loser = if (w == m.p1Id) m.p2Id else m.p1Id
                wins[w] = (wins[w] ?: 0) + 1
                if (loser != null) losses[loser] = (losses[loser] ?: 0) + 1
            }
            val ordered = t.players.sortedWith(
                compareByDescending<Player> { wins[it.id] ?: 0 }
                    .thenBy { losses[it.id] ?: 0 }
                    .thenBy { it.name }
            )
            ordered.forEachIndexed { i, p ->
                val c = card()
                val rowView = row()
                rowView.addView(tv("${i + 1}", 16f, C_GOLD, true).apply { width = dp(32) })
                val champ = koChampion?.id == p.id
                rowView.addView(tv(if (champ) "☆ ${p.name}" else p.name, 16f, if (champ) C_GOLD_SOFT else C_WHITE, champ).apply { layoutParams = lpW(1f) })
                rowView.addView(tv("${wins[p.id] ?: 0}${store.t("wins")} • ${losses[p.id] ?: 0}${store.t("losses")}", 15f, C_GREY))
                c.addView(rowView)
                col.addView(c)
                col.addView(space(6))
            }
            scroll.addView(col)
            return scroll
        }
        val header = row().apply {
            background = bg(C_SURFACE2, 8)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        header.addView(tv(store.t("rank"), 14f, C_GOLD, true).apply { width = dp(32) })
        header.addView(tv(store.t("name"), 14f, C_GOLD, true).apply { layoutParams = lpW(1f) })
        header.addView(tv(store.t("points"), 14f, C_GOLD, true).apply { width = dp(44); gravity = Gravity.CENTER })
        header.addView(tv(store.t("omw"), 14f, C_GOLD, true).apply { width = dp(64); gravity = Gravity.CENTER })
        // v2.0: game record (GW-GL, e.g. 4-2) in the main row, next to the points.
        header.addView(tv(store.t("games"), 14f, C_GOLD, true).apply { width = dp(52); gravity = Gravity.CENTER })
        col.addView(header)
        col.addView(space(6))
        standings.forEachIndexed { i, r ->
            val c = card()
            val rowView = row()
            rowView.addView(tv("${i + 1}", 16f, C_GOLD, true).apply { width = dp(32) })
            rowView.addView(tv(r.player.name, 16f, C_WHITE, true).apply { layoutParams = lpW(1f) })
            rowView.addView(tv("${r.points}", 17f, C_WHITE, true).apply { width = dp(44); gravity = Gravity.CENTER })
            rowView.addView(tv("${r.omwPct}%", 14f, C_GREY).apply { width = dp(64); gravity = Gravity.CENTER })
            rowView.addView(tv(r.gameRecord, 14f, C_GREY).apply { width = dp(52); gravity = Gravity.CENTER })
            c.addView(rowView)
            c.addView(tv("${r.wins}${store.t("wins")} • ${r.draws}${store.t("draws")} • ${r.losses}${store.t("losses")}  |  ${store.t("games")}: ${r.gameWins}-${r.gameLosses}  |  ${store.t("game_pct")}: ${(r.gameWinPct * 100).toInt()}%", 13f, C_GREY))
            col.addView(c)
            col.addView(space(6))
        }
        scroll.addView(col)
        return scroll
    }
}
