package com.yuxizhang.doomscroll

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/** Settings, today's usage, and the ways to lift a block for today. */
class MainActivity : MotionActivity() {

    private lateinit var store: Store
    private lateinit var ui: Ui

    // Draft of the limit settings, applied on "Speichern".
    private var perAppMode = false
    private var globalLimit = 0
    private val enabled = mutableMapOf<TargetApp, Boolean>()
    private val limits = mutableMapOf<TargetApp, Int>()
    private var warnMinutes = 0
    private var quietEnabled = false
    private var quietStart = 0
    private var quietEnd = 0

    /** Settings waiting for the unlock sentence because they loosen a limit. */
    private var pending: PendingSettings? = null

    /** First-start setup: 0 = not running, 1 = choose apps, 2 = choose time. */
    private var setupStep = 0

    /** Result of the update check: a newer release, or null. Checked once per screen visit. */
    private var update: Updater.Release? = null
    private var updateStatus = "Suche nach Updates …"
    private var updateChecked = false
    private var installing = false
    private var updateHolder: LinearLayout? = null

    /** A dead blocker is only reported after a moment, since the system may still be starting it. */
    private var stuckConfirmed = false
    private var statusHolder: LinearLayout? = null
    private val confirmStuck = Runnable {
        stuckConfirmed = true
        statusHolder?.apply {
            removeAllViews()
            addView(statusSection())
        }
    }

    /** Keys of the folded sections that are open. */
    private val openSections = mutableSetOf<String>()

    /** Holds the limits card so adding or removing an app redraws only that card. */
    private var limitsHolder: LinearLayout? = null

    override fun onResume() {
        super.onResume()
        store = Store.get(this)
        ui = Ui(this)
        ui.styleWindow(this)
        stuckConfirmed = false
        if (!store.setupDone) {
            if (setupStep == 0) startSetup()
            renderSetup()
            return
        }
        loadDraft()
        render()
        if (!updateChecked) checkForUpdate()
        UpdateJob.schedule(this)
        if (!showWhatsNew()) askForNotifications()
    }

    override fun onPause() {
        window.decorView.removeCallbacks(confirmStuck)
        super.onPause()
    }

    /** After an update, shows once what changed since the version you had. True if shown. */
    private fun showWhatsNew(): Boolean {
        val current = Updater.currentVersion(this)
        val seen = store.lastSeenVersion
        if (seen == current) return false
        store.lastSeenVersion = current
        if (!store.isOn(Hint.WHATS_NEW)) return false
        val news = Changelog.since(seen, current)
        if (news.isEmpty()) return false
        showChangelog("Neu in Version $current", news)
        return true
    }

    private fun showChangelog(title: String, entries: List<Pair<String, List<String>>>) {
        val text = entries.joinToString("\n\n") { (version, items) ->
            val lines = items.joinToString("\n") { "• $it" }
            if (entries.size == 1) lines else "Version $version\n$lines"
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton("Super", null)
            .create()
            .showFollowing(ui.motion)
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || askedForNotifications) return
        askedForNotifications = true
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    private fun checkForUpdate() {
        updateChecked = true
        updateStatus = "Suche nach Updates …"
        Updater.check(this) { result ->
            update = result.getOrNull()
            updateStatus = result.fold(
                onSuccess = { if (it == null) "Du hast die neueste Version." else "Version ${it.version} ist da." },
                onFailure = { "Konnte nicht nachsehen: ${it.message}" },
            )
            if (!isFinishing) {
                refreshUpdateCard()
                update?.let(::offerUpdate)
            }
        }
    }

    /** Pops up once per app start when a newer version is waiting. */
    private fun offerUpdate(release: Updater.Release) {
        if (offeredVersion == release.version || !store.setupDone || !store.isOn(Hint.UPDATE_POPUP)) return
        offeredVersion = release.version
        AlertDialog.Builder(this)
            .setTitle("Update verfügbar")
            .setMessage("Version ${release.version} ist da. Jetzt installieren?")
            .setPositiveButton("Installieren") { _, _ -> installUpdate() }
            .setNegativeButton("Später", null)
            .create()
            .showFollowing(ui.motion)
    }

    private fun startSetup() {
        loadDraft()
        // Nothing is chosen yet; you pick your apps yourself.
        TargetApp.entries.forEach { enabled[it] = false }
        setupStep = 1
    }

    private fun renderSetup() {
        val chosen = TargetApp.entries.filter { enabled.getValue(it) }
        val content = if (setupStep == 1) {
            val card = ui.card(
                ui.cardTitle("Welche Apps nutzt du?"),
                ui.body("Nur diese werden gezählt und gesperrt. Die anderen blende ich aus, du kannst sie später in den Einstellungen ergänzen."),
                ui.spacer(4f),
            )
            for (app in TargetApp.entries) {
                val toggle = ui.switch(enabled.getValue(app), app.label).apply {
                    setOnCheckedChangeListener { _, on -> enabled[app] = on }
                }
                card.addView(ui.row(ui.label(app.label, 16f, ui.textColor, bold = true), toggle).apply {
                    setPadding(0, ui.dp(8f), 0, ui.dp(8f))
                })
            }
            card.addView(ui.spacer(8f))
            card.addView(ui.primaryButton("Weiter") {
                if (TargetApp.entries.none { enabled.getValue(it) }) {
                    Toast.makeText(this, "Wähle mindestens eine App", Toast.LENGTH_SHORT).show()
                } else {
                    setupStep = 2
                    renderSetup()
                }
            })
            card
        } else {
            val globalRow = stepper("Für alle zusammen", globalLimit) { globalLimit = it }
            val appSteppers = chosen.associateWith { app ->
                stepper(app.label, limits.getValue(app)) { limits[app] = it }
            }
            fun showMode() {
                globalRow.visibility = if (perAppMode) View.GONE else View.VISIBLE
                appSteppers.values.forEach { it.visibility = if (perAppMode) View.VISIBLE else View.GONE }
            }
            val card = ui.card(
                ui.cardTitle("Wie viel Zeit pro Tag?"),
                ui.body("Ein Limit für alle Apps zusammen oder für jede App ein eigenes. Später mehr Zeit geben braucht den langen Satz."),
                ui.spacer(8f),
                ui.segmented(listOf("Gemeinsam", "Pro App"), if (perAppMode) 1 else 0) {
                    perAppMode = it == 1
                    showMode()
                },
                ui.spacer(8f),
                globalRow,
            )
            appSteppers.values.forEach(card::addView)
            card.addView(ui.spacer(8f))
            card.addView(ui.primaryButton("Fertig") { finishSetup() })
            card.addView(ui.secondaryButton("Zurück") {
                setupStep = 1
                renderSetup()
            })
            showMode()
            card
        }
        setContentView(
            ui.page(
                ui.title("Willkommen"),
                ui.subtitle("Schritt $setupStep von 2 · Lass uns den Blocker einrichten."),
                content,
            )
        )
    }

    private fun finishSetup() {
        apply(PendingSettings(perAppMode, globalLimit, enabled.toMap(), limits.toMap(), warnMinutes, quietEnabled, quietStart, quietEnd))
        store.setupDone = true
        // A fresh start needs no "what's new".
        store.lastSeenVersion = Updater.currentVersion(this)
        setupStep = 0
        loadDraft()
        render()
    }

    // The old result API is fine here; the app avoids AndroidX on purpose.
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // Android may have restarted the app while the file picker was open.
        store = Store.get(this)
        if (!::ui.isInitialized) ui = Ui(this)
        val uri = data?.data
        if (requestCode == REQUEST_EXPORT || requestCode == REQUEST_IMPORT) {
            if (resultCode == RESULT_OK && uri != null) {
                if (requestCode == REQUEST_EXPORT) exportBackup(uri) else importBackup(uri)
            }
            return
        }
        if (resultCode == RESULT_OK) {
            when (requestCode) {
                REQUEST_SETTINGS -> pending?.let { apply(it) }
                REQUEST_APP_SETTINGS -> openAppSettings()
                // onResume, which runs next, starts the setup again.
                REQUEST_SETUP -> store.setupDone = false
            }
        }
        pending = null
    }

    private fun exportBackup(uri: Uri) {
        val ok = runCatching {
            contentResolver.openOutputStream(uri, "wt")!!.use {
                it.write(Backup.write(store, Updater.currentVersion(this)).toByteArray())
            }
        }.isSuccess
        Toast.makeText(this, if (ok) "Gesichert" else "Konnte die Datei nicht schreiben", Toast.LENGTH_SHORT).show()
    }

    /** Restores a backup; limits that loosen go through the sentence like any other change. */
    private fun importBackup(uri: Uri) {
        val values = runCatching {
            // A backup is a few KB; a big file picked by mistake is not read into memory.
            contentResolver.openInputStream(uri)!!.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (out.size() < MAX_BACKUP_BYTES) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray().decodeToString()
            }
        }.fold({ Backup.read(it) }, { Result.failure(IllegalStateException("Konnte die Datei nicht lesen.")) })
            .getOrElse {
                Toast.makeText(this, it.message, Toast.LENGTH_LONG).show()
                return
            }
        store.restoreSafe(values)
        loadDraft()
        perAppMode = values.optBoolean("per_app_mode", perAppMode)
        globalLimit = values.optInt("global_limit", globalLimit).coerceIn(0, MAX_MINUTES)
        for (app in TargetApp.entries) {
            enabled[app] = values.optBoolean("enabled_${app.name}", enabled.getValue(app))
            limits[app] = values.optInt("limit_${app.name}", limits.getValue(app)).coerceIn(0, MAX_MINUTES)
        }
        // A backup without any app chosen would leave nothing to block.
        if (TargetApp.entries.none { enabled.getValue(it) }) loadDraft()
        warnMinutes = values.optInt("warning_minutes", warnMinutes).coerceIn(0, MAX_MINUTES)
        quietEnabled = values.optBoolean("quiet", quietEnabled)
        quietStart = values.optInt("quiet_start", quietStart).coerceIn(0, 24 * 60 - 1)
        quietEnd = values.optInt("quiet_end", quietEnd).coerceIn(0, 24 * 60 - 1)
        save()
    }

    private fun loadDraft() {
        perAppMode = store.perAppMode
        globalLimit = store.globalLimitMinutes
        for (app in TargetApp.entries) {
            enabled[app] = store.isEnabled(app)
            limits[app] = store.limitMinutes(app)
        }
        warnMinutes = store.warnMinutes
        quietEnabled = store.quietEnabled
        quietStart = store.quietStart
        quietEnd = store.quietEnd
    }

    private fun render() {
        setContentView(
            ui.page(
                *listOfNotNull(
                    ui.column(statusSection()).also { statusHolder = it },
                    todayCard(),
                    section("week", weekCard()),
                    ui.column(limitsSection()).also { limitsHolder = it },
                    section("quiet", quietCard(), if (store.quietEnabled) "${clock(store.quietStart)}–${clock(store.quietEnd)}" else null),
                    section("adult", adultCard()),
                    section("protection", protectionCard()),
                    section("unlock", unlockCard()),
                    section("hints", hintsCard(), "${Hint.entries.count(store::isOn)} von ${Hint.entries.size} an"),
                    section("backup", backupCard()),
                    section("display", displayCard(), TEXT_SIZES.firstOrNull { it.second == store.textScalePercent }?.first),
                    ui.column(updateSection()).also { updateHolder = it },
                ).toTypedArray()
            )
        )
    }

    /**
     * Folds [card] to its first line (title, plus [summary] if given); tapping the line opens it.
     * Which sections are open survives redraws while the screen is open.
     */
    private fun section(key: String, card: LinearLayout, summary: String? = null): View {
        val header = card.getChildAt(0)
        card.removeViewAt(0)
        val headRow = (header as? LinearLayout)?.takeIf { it.orientation == LinearLayout.HORIZONTAL } ?: ui.row(header)
        val chevron = ui.label("", 18f, ui.muted).apply { setPadding(ui.dp(10f), 0, 0, 0) }
        summary?.let { headRow.addView(ui.label(it, 13f, ui.muted).apply { setPadding(ui.dp(8f), 0, 0, 0) }, headRow.childCount) }
        headRow.addView(chevron)
        fun show() {
            val isOpen = key in openSections
            chevron.text = if (isOpen) "▴" else "▾"
            for (i in 1 until card.childCount) card.getChildAt(i).visibility = if (isOpen) View.VISIBLE else View.GONE
        }
        headRow.minimumHeight = ui.dp(48f)
        headRow.isClickable = true
        headRow.isFocusable = true
        headRow.setOnClickListener {
            if (!openSections.remove(key)) openSections.add(key)
            show()
        }
        card.addView(headRow, 0)
        show()
        return card
    }

    private fun limitsSection(): View = section(
        "limits", limitsCard(),
        if (store.perAppMode) "pro App" else "${store.globalLimitMinutes} min",
    )

    private fun updateSection(): View {
        // A waiting update opens its section by itself.
        if (update != null) openSections.add("updates")
        return section("updates", updateCard(), update?.let { "neu: ${it.version}" } ?: "v${Updater.currentVersion(this)}")
    }

    /** The header with the blocker's state, and below it what to do so that it runs and keeps running. */
    private fun statusSection(): View {
        val state = BlockerService.state(this)
        val checking = state == ServiceState.STUCK && !stuckConfirmed
        val stuck = state == ServiceState.STUCK && !checking
        if (checking) {
            window.decorView.removeCallbacks(confirmStuck)
            window.decorView.postDelayed(confirmStuck, BIND_GRACE_MS)
        }
        val exempt = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val pill = when {
            state == ServiceState.ON -> ui.pill("AN", ui.successSoft, ui.success)
            checking -> ui.pill("PRÜFE …", ui.surface, ui.muted)
            else -> ui.pill("AUS", ui.surface, ui.danger)
        }
        // The margin a pill has inside cards would push it out of the header and cut it off.
        (pill.layoutParams as LinearLayout.LayoutParams).topMargin = 0
        return ui.column(
            *listOfNotNull(
                ui.row(ui.label("Doomscroll Blocker", 24f, ui.textColor, bold = true), pill)
                    .apply { setPadding(0, 0, 0, ui.dp(14f)) },
                if (state == ServiceState.OFF) statusCard() else null,
                if (stuck) stuckCard() else null,
                if (stuck || !exempt) backgroundCard(exempt) else null,
            ).toTypedArray()
        )
    }

    private fun accessibilityButton() = ui.primaryButton("Bedienungshilfen öffnen") {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun stuckCard(): View = ui.card(
        ui.cardTitle("Blocker ist aus"),
        ui.body("Er ist in den Bedienungshilfen eingeschaltet, läuft aber nicht. Schalte „Doomscroll Blocker“ dort aus und wieder ein.", ui.textColor),
        accessibilityButton(),
        color = ui.dangerSoft,
    )

    /** Phones that stop background apps stop the blocker too, so ask to be left alone. */
    private fun backgroundCard(exempt: Boolean): View {
        val card = ui.card(
            ui.cardTitle("Im Hintergrund laufen lassen"),
            ui.body("Sonst kann das Handy den Blocker beenden. Auf OnePlus, Oppo und Xiaomi zusätzlich in den App-Einstellungen „Hintergrundaktivität“ und „Automatischer Start“ erlauben (je nach Handy unter Akku oder Autostart).", ui.textColor),
        )
        if (!exempt) card.addView(ui.secondaryButton("Akku-Optimierung ausschalten") { requestBatteryExemption() })
        card.addView(appSettingsButton())
        return card
    }

    // The blocker has to survive in the background, and the app does not come from the Play Store.
    @SuppressLint("BatteryLife")
    private fun requestBatteryExemption() {
        val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        // Where the phone has no such dialog, its list of exceptions is the next best thing.
        runCatching { startActivity(request) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }
    }

    /** Only shown while the blocker is switched off; when it runs, the header pill says so. */
    private fun statusCard(): View {
        return ui.card(
            ui.cardTitle("Blocker ist aus"),
            ui.body("Schalte „Doomscroll Blocker“ in den Bedienungshilfen ein, damit gezählt und gesperrt wird.", ui.textColor),
            accessibilityButton(),
            ui.body("Ist der Schalter ausgegraut, erlaube in den App-Einstellungen über ⋮ zuerst „Eingeschränkte Einstellungen zulassen“."),
            appSettingsButton(),
            color = ui.dangerSoft,
        )
    }

    private fun todayCard(): View {
        val card = ui.card(ui.cardTitle("Heute"))
        if (store.isQuietNow() && !store.isUnlockedToday(null)) {
            card.addView(ui.pill("Ruhezeit bis ${clock(store.quietEnd)} · alles gesperrt", ui.accentSoft, ui.accent))
            card.addView(ui.spacer(8f))
        }
        if (!store.perAppMode) {
            val total = minutes(store.totalUsageMs())
            card.addView(ui.row(ui.body("Zusammen", ui.textColor), ui.body("$total / ${store.globalLimitMinutes} min", ui.textColor)))
            card.addView(ui.progress(fraction(total, store.globalLimitMinutes)))
        }
        for (app in TargetApp.entries) {
            if (!store.isEnabled(app)) continue
            val used = minutes(store.usageMs(app))
            val unlocked = store.isUnlockedToday(app) || store.isUnlockedToday(null)
            val right = when {
                unlocked -> "$used min · frei"
                store.perAppMode -> "$used / ${store.limitMinutes(app)} min"
                else -> "$used min"
            }
            card.addView(ui.row(ui.body(app.label, ui.textColor), ui.body(right)))
            val limit = if (store.perAppMode) store.limitMinutes(app) else store.globalLimitMinutes
            card.addView(ui.progress(if (unlocked) 0f else fraction(used, limit)))
        }
        return card
    }

    /** Short-video minutes for the last seven days, today on the right. */
    private fun weekCard(): LinearLayout {
        val today = LocalDate.now()
        val days = (6L downTo 0L).map { today.minusDays(it) }
        val values = days.map { minutes(store.dayTotalMs(it)).toInt() }
        val labels = days.map { it.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.GERMAN).removeSuffix(".") }
        val total = values.sum()
        return ui.card(
            ui.cardTitle("Letzte 7 Tage"),
            ui.body("Zusammen $total min · Schnitt ${total / days.size} min pro Tag"),
            ui.barChart(labels, values, highlight = days.lastIndex),
        )
    }

    private fun quietCard(): LinearLayout {
        fun timeButton(prefix: String, minute: () -> Int, set: (Int) -> Unit): View {
            lateinit var button: android.widget.TextView
            button = ui.secondaryButton("$prefix ${clock(minute())}") {
                TimePickerDialog(this, { _, h, m ->
                    set(h * 60 + m)
                    button.text = "$prefix ${clock(minute())}"
                }, minute() / 60, minute() % 60, true).showFollowing(ui.motion)
            }
            return button
        }
        val toggle = ui.switch(quietEnabled, "Ruhezeiten").apply {
            setOnCheckedChangeListener { _, on -> quietEnabled = on }
        }
        return ui.card(
            ui.row(ui.cardTitle("Ruhezeiten"), toggle),
            ui.body("In dieser Zeit sind alle Kurzvideos gesperrt, egal wie viel vom Limit übrig ist. Kürzer machen oder ausschalten braucht den langen Satz."),
            timeButton("Von", { quietStart }) { quietStart = it },
            timeButton("Bis", { quietEnd }) { quietEnd = it },
            ui.primaryButton("Speichern") { save() },
        )
    }

    private fun limitsCard(): LinearLayout {
        val globalRow = stepper("Limit für alle zusammen", globalLimit) { globalLimit = it }
        val mine = TargetApp.entries.filter { enabled.getValue(it) }
        val appSteppers = mine.associateWith { app ->
            stepper("Tageslimit", limits.getValue(app), "Tageslimit ${app.label}") { limits[app] = it }
        }
        fun showMode() {
            globalRow.visibility = if (perAppMode) View.GONE else View.VISIBLE
            appSteppers.values.forEach { it.visibility = if (perAppMode) View.VISIBLE else View.GONE }
        }

        val card = ui.card(
            ui.cardTitle("Limits"),
            ui.body("Lockern (mehr Zeit, App entfernen, Modus wechseln) braucht den langen Satz."),
            ui.spacer(8f),
            ui.segmented(listOf("Gemeinsam", "Pro App"), if (perAppMode) 1 else 0) {
                perAppMode = it == 1
                showMode()
            },
            ui.spacer(8f),
            globalRow,
        )
        for (app in mine) {
            card.addView(View(this).apply {
                setBackgroundColor(ui.muted and 0x33FFFFFF)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                    .apply { topMargin = ui.dp(12f); bottomMargin = ui.dp(10f) }
            })
            // The ✕ sits right behind the name; 36 dp is smaller but still easy to hit.
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.label(app.label, 16f, ui.textColor, bold = true))
                addView(ui.roundButton("✕", "${app.label} entfernen") { setAppChosen(app, false) }.apply {
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(ui.dp(36f), ui.dp(36f)).apply { marginStart = ui.dp(8f) }
                })
            })
            card.addView(appSteppers.getValue(app))
        }
        if (enabled.getValue(TargetApp.TIKTOK)) {
            card.addView(ui.body("TikTok zählt komplett, weil es fast nur aus dem Video-Feed besteht."))
        }
        val hidden = TargetApp.entries - mine.toSet()
        if (hidden.isNotEmpty()) {
            card.addView(ui.spacer(10f))
            card.addView(ui.label("Weitere Apps", 16f, ui.textColor, bold = true))
            card.addView(ui.body("Ausgeblendet, also nicht gezählt. Hinzufügen gilt nach „Speichern“."))
            for (app in hidden) {
                card.addView(ui.secondaryButton("+ ${app.label} hinzufügen") { setAppChosen(app, true) })
            }
        }
        card.addView(ui.spacer(10f))
        card.addView(ui.label("Vorwarnung", 16f, ui.textColor, bold = true))
        card.addView(stepper("Minuten vor Ablauf", warnMinutes) { warnMinutes = it })
        card.addView(ui.body("0 schaltet sie aus. Ist das Limit nicht länger als die Vorwarnung, kommt keine."))
        card.addView(ui.primaryButton("Speichern") { save() })
        card.addView(ui.secondaryButton("Einführung wiederholen") {
            // Starting over can loosen everything at once, so it needs the sentence.
            @Suppress("DEPRECATION")
            startActivityForResult(UnlockActivity.intent(this, UnlockActivity.SCOPE_SETTINGS), REQUEST_SETUP)
        })
        showMode()
        return card
    }

    /** Adds or removes an app in the draft; it takes effect on "Speichern". */
    private fun setAppChosen(app: TargetApp, chosen: Boolean) {
        enabled[app] = chosen
        limitsHolder?.apply {
            removeAllViews()
            addView(limitsSection())
        }
    }

    /** "Label   −  [15] min  +": type any number of minutes, or step by 5 with the buttons. */
    private fun stepper(label: String, initial: Int, spoken: String = label, onChange: (Int) -> Unit): View {
        val field = ui.input("0").apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(3))
            setText(initial.toString())
            gravity = Gravity.CENTER
            setPadding(ui.dp(6f), ui.dp(8f), ui.dp(6f), ui.dp(8f))
            minWidth = ui.dp(56f)
            setSelectAllOnFocus(true)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    onChange((s?.toString()?.toIntOrNull() ?: 0).coerceIn(0, MAX_MINUTES))
                }
            })
        }
        fun change(delta: Int) {
            val now = field.text.toString().toIntOrNull() ?: 0
            field.setText((now + delta).coerceIn(0, MAX_MINUTES).toString())
        }
        return ui.row(
            ui.body(label),
            ui.roundButton("−", "$spoken: $STEP_MINUTES Minuten weniger") { change(-STEP_MINUTES) },
            ui.spacer(0f).apply { layoutParams = android.widget.LinearLayout.LayoutParams(ui.dp(8f), 1) },
            field,
            ui.label(" min", 16f, ui.textColor),
            ui.spacer(0f).apply { layoutParams = android.widget.LinearLayout.LayoutParams(ui.dp(8f), 1) },
            ui.roundButton("+", "$spoken: $STEP_MINUTES Minuten mehr") { change(STEP_MINUTES) },
        ).apply { setPadding(0, ui.dp(6f), 0, ui.dp(6f)) }
    }

    private fun backupCard(): LinearLayout = ui.card(
        ui.cardTitle("Datensicherung"),
        ui.body("Speichert Limits, Ruhezeiten, Hinweise, Schriftgröße und den Verlauf der letzten 30 Tage in einer Datei, z. B. für ein neues Handy. Lockert der Import ein Limit, musst du den Satz abtippen. Eigene Wörter des Porno-Blockers fügt ein Import nur hinzu, nie entfernt er welche."),
        ui.secondaryButton("Exportieren") {
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json")
                    .putExtra(Intent.EXTRA_TITLE, "doomscroll-sicherung-${LocalDate.now()}.json"),
                REQUEST_EXPORT,
            )
        },
        ui.secondaryButton("Importieren") {
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream")),
                REQUEST_IMPORT,
            )
        },
    )

    /** One switch per hint or notification. */
    private fun hintsCard(): LinearLayout {
        val card = ui.card(ui.cardTitle("Hinweise"))
        for (hint in Hint.entries) {
            val toggle = ui.switch(store.isOn(hint), hint.label).apply {
                setOnCheckedChangeListener { _, checked -> store.setOn(hint, checked) }
            }
            card.addView(ui.row(ui.label(hint.label, 16f, ui.textColor, bold = true), toggle).apply {
                minimumHeight = ui.dp(48f)
            })
            card.addView(ui.body(hint.detail))
        }
        card.addView(ui.body("Die Vorwarnung stellst du unter Limits ein. „Genug für heute!“ gehört zur Sperre und bleibt immer an."))
        return card
    }

    /** Text size inside this app and its popups, on top of the phone's own font size. */
    private fun displayCard(): LinearLayout {
        val selected = TEXT_SIZES.indexOfFirst { it.second == store.textScalePercent }.coerceAtLeast(0)
        val animations = ui.switch(store.motionOn, "Animationen").apply {
            setOnCheckedChangeListener { _, on ->
                store.motionOn = on
                ui = Ui(this@MainActivity)
                render()
            }
        }
        return ui.card(
            ui.cardTitle("Darstellung"),
            ui.body("Schriftgröße in dieser App und in den Hinweisen. Die Schriftgröße des Handys gilt zusätzlich."),
            ui.segmented(TEXT_SIZES.map { it.first }, selected) { i ->
                store.textScalePercent = TEXT_SIZES[i].second
                ui = Ui(this)
                render()
            },
            ui.spacer(12f),
            ui.label("Bewegung", 16f, ui.textColor, bold = true),
            ui.row(ui.label("Animationen", 15f, ui.textColor), animations).apply { minimumHeight = ui.dp(48f) },
            ui.body("Aus: alles springt sofort, auch Hinweise und Seitenwechsel."),
            ui.label("Bewegung reduzieren", 15f, ui.textColor).apply { setPadding(0, ui.dp(8f), 0, ui.dp(6f)) },
            ui.segmented(REDUCE_LABELS, Motion.REDUCE_VALUES.indexOf(store.motionReduce)) { i ->
                store.motionReduce = Motion.REDUCE_VALUES[i]
                ui = Ui(this)
                render()
            },
            ui.body("„Wie Handy“ folgt der Animationsskala des Handys (bei „Animationen entfernen“ bleibt nur kurzes Überblenden). „An“ und „Aus“ gelten unabhängig vom Handy."),
        )
    }

    private fun adultCard(): LinearLayout {
        // Permanently on until the app is uninstalled: the switch is shown but cannot be flipped.
        val toggle = ui.switch(true, "Porno-Blocker, immer an").apply { isEnabled = false }
        val card = ui.card(
            ui.row(ui.cardTitle("Porno-Blocker"), toggle),
            ui.body("Sperrt pornografische Seiten in Chrome, Firefox, Samsung Internet, Brave, Edge, Opera und weiteren Browsern. Alle anderen Seiten bleiben offen. Immer an, bis die App deinstalliert wird."),
        )
        card.addView(adultWordsSection())
        return card
    }

    /** Own blocked words; they can be added but never removed. */
    private fun adultWordsSection(): View {
        val box = ui.column(ui.spacer(12f), ui.label("Eigene Wörter", 15f, ui.textColor, bold = true),
            ui.body("Werden im Browser wie „porn“ gesperrt."))
        for (word in store.adultWords.sorted()) box.addView(ui.label(word, 15f, ui.textColor))
        val field = ui.input("Neues Wort")
        box.addView(field)
        box.addView(ui.secondaryButton("Wort hinzufügen") {
            if (Store.cleanWord(field.text.toString()) == null) {
                Toast.makeText(this, "Mindestens 2 Zeichen.", Toast.LENGTH_SHORT).show()
            } else {
                store.addAdultWord(field.text.toString())
                render()
            }
        })
        return box
    }

    /**
     * Opens this app's page in the system settings. While the blocker guards that page,
     * the protection has to be lifted first, or the page would close right away.
     */
    private fun appSettingsButton(): View = ui.secondaryButton("App-Einstellungen öffnen") {
        if (BlockerService.state(this) == ServiceState.ON && store.isProtectionActive()) {
            startActivityForResult(UnlockActivity.intent(this, UnlockActivity.SCOPE_APP_SETTINGS), REQUEST_APP_SETTINGS)
        } else {
            openAppSettings()
        }
    }

    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private fun protectionCard(): LinearLayout {
        val card = ui.card(
            ui.cardTitle("Schutz vor Abschalten"),
            ui.body("Sperrt die Seiten in den Einstellungen, über die man den Blocker deinstallieren oder in den Bedienungshilfen ausschalten könnte. Aufheben geht nur hier mit 20 Zeichen, dann hast du ${UnlockActivity.PROTECTION_MINUTES} Minuten Zeit."),
        )
        val until = store.protectionUnlockedUntil
        if (System.currentTimeMillis() < until) {
            val time = DateFormat.getTimeFormat(this).format(Date(until))
            card.addView(ui.pill("Aufgehoben bis $time", ui.accentSoft, ui.accent))
        } else {
            card.addView(ui.secondaryButton("${UnlockActivity.PROTECTION_MINUTES} Minuten aufheben (20 Zeichen abtippen)") {
                startActivity(UnlockActivity.intent(this, UnlockActivity.SCOPE_PROTECTION))
            })
        }
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(this, AdminReceiver::class.java)
        if (dpm.isAdminActive(admin)) {
            card.addView(ui.pill("Deinstallieren gesperrt", ui.successSoft, ui.success))
        } else {
            card.addView(ui.body("Zusätzlich kannst du die App als Geräteadministrator eintragen. Dann lässt Android sie gar nicht erst deinstallieren."))
            card.addView(ui.primaryButton("Deinstallieren sperren") {
                // The activation screen mentions "uninstall", so let it through for a moment.
                store.adminSetupUntil = System.currentTimeMillis() + Store.MINUTE * 2
                startActivity(
                    Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                        .putExtra(
                            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Damit Doomscroll Blocker nicht einfach deinstalliert werden kann. Die App bekommt dadurch keine weiteren Rechte.",
                        )
                )
            })
        }
        card.addView(appSettingsButton())
        return card
    }

    private fun updateCard(): LinearLayout {
        val card = ui.card(
            ui.cardTitle("Updates"),
            ui.body("Installiert: Version ${Updater.currentVersion(this)}. $updateStatus"),
        )
        val release = update
        when {
            installing -> card.addView(ui.pill("Suche und lade die neueste Version …", ui.accentSoft, ui.accent))
            release != null -> card.addView(ui.primaryButton("Version ${release.version} installieren") { installUpdate() })
            else -> card.addView(ui.secondaryButton("Nach Updates suchen") {
                checkForUpdate()
                refreshUpdateCard()
            })
        }
        card.addView(ui.secondaryButton("Alle Änderungen") { showChangelog("Changelog", Changelog.entries) })
        return card
    }

    private fun installUpdate() {
        // Android lets an app install updates only after you allow it once.
        if (!packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Erlaube „Apps aus dieser Quelle“, dann tippe nochmal", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        installing = true
        refreshUpdateCard()
        Updater.install(this) { error ->
            installing = false
            if (error != null) updateStatus = "Update fehlgeschlagen: $error"
            if (!isFinishing) refreshUpdateCard()
        }
    }

    /** Redraws only the update card, so the page doesn't jump while you scroll. */
    private fun refreshUpdateCard() {
        updateHolder?.apply {
            removeAllViews()
            addView(updateSection())
        }
    }

    private fun unlockCard(): LinearLayout {
        val card = ui.card(
            ui.cardTitle("Sperre für heute aufheben"),
            ui.body("Dafür tippst du einen langen Satz ab. Morgen gilt die Sperre wieder."),
        )
        if (store.isUnlockedToday(null)) {
            card.addView(ui.pill("Heute für alle Apps aufgehoben", ui.accentSoft, ui.accent))
            return card
        }
        card.addView(ui.secondaryButton("Für alle Apps") {
            startActivity(UnlockActivity.intent(this, UnlockActivity.SCOPE_ALL))
        })
        for (app in TargetApp.entries) {
            if (!store.isEnabled(app) || store.isUnlockedToday(app)) continue
            card.addView(ui.secondaryButton("Nur ${app.label}") {
                startActivity(UnlockActivity.intent(this, app.name))
            })
        }
        return card
    }

    private fun save() {
        val next = PendingSettings(perAppMode, globalLimit, enabled.toMap(), limits.toMap(), warnMinutes, quietEnabled, quietStart, quietEnd)
        if (loosens(next)) {
            pending = next
            @Suppress("DEPRECATION")
            startActivityForResult(UnlockActivity.intent(this, UnlockActivity.SCOPE_SETTINGS), REQUEST_SETTINGS)
        } else {
            apply(next)
            render()
        }
    }

    /** Anything that gives you more time than before needs the sentence, like an unlock. */
    private fun loosens(next: PendingSettings): Boolean =
        next.perAppMode != store.perAppMode ||
            next.globalLimit > store.globalLimitMinutes ||
            TargetApp.entries.any { app ->
                (store.isEnabled(app) && !next.enabled.getValue(app)) ||
                    next.limits.getValue(app) > store.limitMinutes(app)
            } ||
            quietShrinks(next)

    /** True when some minute that was quiet before would no longer be quiet. */
    private fun quietShrinks(next: PendingSettings): Boolean {
        if (!store.quietEnabled) return false
        return (0 until 24 * 60).any { m ->
            Store.inWindow(m, store.quietStart, store.quietEnd) &&
                !(next.quietEnabled && Store.inWindow(m, next.quietStart, next.quietEnd))
        }
    }

    private fun apply(settings: PendingSettings) {
        store.perAppMode = settings.perAppMode
        store.globalLimitMinutes = settings.globalLimit
        for (app in TargetApp.entries) {
            store.setEnabled(app, settings.enabled.getValue(app))
            store.setLimitMinutes(app, settings.limits.getValue(app))
        }
        store.warnMinutes = settings.warnMinutes
        store.quietEnabled = settings.quietEnabled
        store.quietStart = settings.quietStart
        store.quietEnd = settings.quietEnd
        Toast.makeText(this, "Gespeichert", Toast.LENGTH_SHORT).show()
    }

    private fun minutes(ms: Long): Long = ms / Store.MINUTE

    private fun clock(minuteOfDay: Int) = String.format(Locale.GERMAN, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60)

    private fun fraction(used: Long, limitMinutes: Int): Float =
        if (limitMinutes <= 0) 1f else used.toFloat() / limitMinutes

    private data class PendingSettings(
        val perAppMode: Boolean,
        val globalLimit: Int,
        val enabled: Map<TargetApp, Boolean>,
        val limits: Map<TargetApp, Int>,
        val warnMinutes: Int,
        val quietEnabled: Boolean,
        val quietStart: Int,
        val quietEnd: Int,
    )

    companion object {
        private const val REQUEST_SETTINGS = 1
        private const val REQUEST_APP_SETTINGS = 3
        private const val REQUEST_SETUP = 4
        private const val REQUEST_NOTIFICATIONS = 5
        private const val REQUEST_EXPORT = 6
        private const val REQUEST_IMPORT = 7
        private const val MAX_BACKUP_BYTES = 1 shl 20
        private const val BIND_GRACE_MS = 5_000L

        /** The version the update popup was shown for in this app start. */
        private var offeredVersion: String? = null

        /** Ask for the notification permission once per app start, not on every return. */
        private var askedForNotifications = false
        private const val STEP_MINUTES = 5
        private const val MAX_MINUTES = 600
        private val TEXT_SIZES = listOf("Normal" to 100, "Groß" to 115, "Sehr groß" to 130)
        private val REDUCE_LABELS = listOf("Wie Handy", "An", "Aus")
    }
}
