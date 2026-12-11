package com.yuxizhang.doomscroll

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Browser
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView

/** STUCK: switched on in the settings, but the system does not run it (crashed or killed). */
enum class ServiceState {
    ON, OFF, STUCK;

    companion object {
        /** [bound] wins: the setting alone keeps listing a service that is dead. */
        fun of(listed: Boolean, bound: Boolean): ServiceState = when {
            bound -> ON
            listed -> STUCK
            else -> OFF
        }
    }
}

/**
 * Watches the short-video apps through the accessibility API, the address bar of common
 * browsers for pornographic sites and short videos, and the system screens that could switch it off.
 *
 * Efficiency: the system only wakes this service for events from the watched apps
 * (see accessibility_config.xml). While a short video screen is open it glances at which app
 * is in front every second and re-checks the screen every few seconds to notice when you
 * leave, and a single timer fires exactly when the daily limit runs out. Outside those apps
 * nothing runs at all.
 */
class BlockerService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var store: Store

    private var activeApp: TargetApp? = null
    private var sessionStart = 0L
    private var lastBlockAt = 0L
    private var lastStartPageAt = 0L
    private var lastApp: TargetApp? = null
    private var lastSessionEnd = 0L
    private var overlay: View? = null

    private var lastScreenCheck = 0L
    private val checkScreen = Runnable {
        lastScreenCheck = SystemClock.elapsedRealtime()
        onScreenMaybeChanged()
    }
    private var browserCheckPending = false
    /** True while a blocked page is being left, so its remaining events don't press Back again. */
    private var leavingPorn = false
    private var lateCloseCheck: Runnable? = null
    private var lastPornBlockAt = 0L
    /** The current block follows another one so closely that restarting the app could loop. */
    private var repeatedBlock = false
    private val checkBrowser = Runnable {
        browserCheckPending = false
        onBrowserMaybeChanged()
    }
    private val checkGuard = Runnable { onSettingsMaybeChanged() }
    private val hideOverlay = Runnable { fadeOutOverlay() }

    private var pollTicks = 0
    private val poll = object : Runnable {
        override fun run() {
            // The home screen and other apps send no events (only the watched apps do), so
            // a cheap look at which app is in front is what notices you left within a second.
            when {
                !isActiveAppInFront() -> endSession(leftApp = true)
                ++pollTicks % FULL_CHECK_TICKS == 0 -> onScreenMaybeChanged()
            }
            if (activeApp != null) handler.postDelayed(this, POLL_MS)
        }
    }

    private val limitReached = Runnable {
        val app = activeApp ?: return@Runnable
        endSession()
        // The timer was set with the time left when counting began. If midnight passed since, the
        // counters were reset and time is left again, so the session starts over and only blocks
        // when nothing is left.
        if (detectShortForm() == app) startSession(app)
    }

    private val warn = Runnable {
        val app = activeApp ?: return@Runnable
        flushUsage()
        val left = store.remainingMs(app) ?: return@Runnable
        if (left <= 0) return@Runnable
        store.markWarned(app)
        val minutes = (left + Store.MINUTE - 1) / Store.MINUTE
        showOverlay(if (minutes == 1L) "Noch 1 Minute" else "Noch $minutes Minuten")
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = endSession(leftApp = true)
    }

    override fun onServiceConnected() {
        store = Store.get(this)
        UpdateJob.schedule(this)
        UpdateJob.cancelBlockerOff(this)
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenOff, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(screenOff, filter)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event != null && AdultFilter.isBrowser(event.packageName)) {
            // Throttled, not debounced: a loading page fires events nonstop and would push a
            // debounced check back forever.
            if (isAddressChange(event) && !browserCheckPending) {
                browserCheckPending = true
                handler.postDelayed(checkBrowser, BROWSER_CHECK_MS)
            }
            return
        }
        if (event != null && Guard.isWatched(event.packageName)) {
            handler.removeCallbacks(checkGuard)
            handler.postDelayed(checkGuard, DEBOUNCE_MS)
            return
        }
        // Events arrive in bursts while videos play; look at the screen once they settle,
        // but at least every SCREEN_MAX_WAIT_MS, since a playing video may never let them settle
        // and a quick hop out of a reel and into the next would otherwise go unnoticed.
        // Opening an app or screen is looked at right away, so the time left shows without delay.
        handler.removeCallbacks(checkScreen)
        val waited = SystemClock.elapsedRealtime() - lastScreenCheck
        val opened = event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        handler.postDelayed(checkScreen, if (opened || waited > SCREEN_MAX_WAIT_MS) 0 else DEBOUNCE_MS)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        endSession()
        runCatching { unregisterReceiver(screenOff) }
        removeOverlay()
        handler.removeCallbacksAndMessages(null)
        browserCheckPending = false
        super.onDestroy()
    }

    /**
     * Scrolling never changes the address, so it is dropped without a lookup. Typing and
     * content changes all count: Compose toolbars (Firefox) report a new address as a subtree change, not a text change.
     */
    private fun isAddressChange(event: AccessibilityEvent): Boolean =
        event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED

    /** Porn first; otherwise the browser may be showing short videos (youtube.com/shorts and so on). */
    private fun onBrowserMaybeChanged() {
        val root = rootInActiveWindow ?: return
        if (!AdultFilter.isBrowser(root.packageName)) return
        // Read once: on browsers without known ids this walks the toolbar.
        val address = AdultFilter.currentAddress(root)
        if (blockPorn(root, address)) return
        onScreenMaybeChanged(address?.let(TargetApp::fromAddress))
    }

    /** Returns true when it stepped in. */
    private fun blockPorn(root: AccessibilityNodeInfo, address: String?): Boolean {
        if (leavingPorn) return true
        val pkg = root.packageName?.toString() ?: return false
        // Typing a porn word or site is stopped right away: the field is emptied and the
        // browser is moved to a harmless page before anything loads.
        val words = store.adultWords
        val field = AdultFilter.typingField(root)
        if (field != null && AdultFilter.isPorn(field.text?.toString().orEmpty(), words)) {
            val empty = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
            }
            field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, empty)
            showOverlay("Diese Suche ist gesperrt")
            noteBlock(pkg)
            leaveBlocked(pkg, words)
            return true
        }
        if (address == null || !AdultFilter.isPorn(address, words)) return false
        showOverlay("Diese Seite ist gesperrt")
        noteBlock(pkg)
        leavingPorn = true
        performGlobalAction(GLOBAL_ACTION_BACK)
        handler.postDelayed({
            val now = rootInActiveWindow
            val shown = now?.let(AdultFilter::currentAddress)
            if (AdultFilter.backWasNotEnough(pkg, now?.packageName, shown, words)) {
                leaveBlocked(pkg, words)
            } else {
                leavingPorn = false
            }
        }, RETRY_MS)
        // Back on a tab another app opened shows the tab below first and only then closes the browser.
        dropLateCloseCheck()
        lateCloseCheck = Runnable {
            if (rootInActiveWindow?.packageName?.toString() != pkg) leaveBlocked(pkg, words)
        }.also { handler.postDelayed(it, LATE_CLOSE_MS) }
        return true
    }

    // Where the whole screen is read, the start page itself can match (a news headline), and
    // restarting it would then repeat on its own.
    private fun noteBlock(pkg: String) {
        val now = SystemClock.elapsedRealtime()
        repeatedBlock = AdultFilter.readsWholeScreen(pkg) && now - lastPornBlockAt < START_PAGE_COOLDOWN_MS
        lastPornBlockAt = now
    }

    /**
     * Keeps [pkg] usable after a block: a browser gets a harmless page on top, the Google app
     * restarts on its start screen. If that fails, or the blocked content is still in front
     * afterwards, you are sent to the home screen.
     */
    private fun leaveBlocked(pkg: String, words: Set<String>) {
        leavingPorn = true
        val intent = if (repeatedBlock) {
            null
        } else if (pkg == AdultFilter.GOOGLE_APP) {
            // Its start screen lacks CATEGORY_DEFAULT, so the implicit intent of openStartPage finds nothing.
            packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        } else {
            // The application id lets browsers reuse this tab for the next block.
            Intent(Intent.ACTION_VIEW, Uri.parse(AdultFilter.NEUTRAL_PAGE)).setPackage(pkg)
                .putExtra(Browser.EXTRA_APPLICATION_ID, packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent == null || runCatching { startActivity(intent) }.isFailure) {
            giveUpToHome()
            leavingPorn = false
            return
        }
        handler.postDelayed({
            leavingPorn = false
            val now = rootInActiveWindow
            if (now != null && now.packageName?.toString() == pkg && showsPorn(now, words)) {
                giveUpToHome()
            }
        }, LEAVE_MS)
    }

    /** Home on purpose: the late check must not bring the browser back after this. */
    private fun giveUpToHome() {
        dropLateCloseCheck()
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun dropLateCloseCheck() {
        lateCloseCheck?.let(handler::removeCallbacks)
        lateCloseCheck = null
    }

    private fun showsPorn(root: AccessibilityNodeInfo, words: Set<String>): Boolean {
        val typed = AdultFilter.typingField(root)?.text?.toString()
        return listOfNotNull(typed, AdultFilter.currentAddress(root)).any { AdultFilter.isPorn(it, words) }
    }

    private fun onSettingsMaybeChanged() {
        if (!store.isProtectionActive()) return
        val root = rootInActiveWindow ?: return
        if (!Guard.isWatched(root.packageName) || !Guard.isTamperScreen(root)) return
        showOverlay("Geschützt\nErst in Doomscroll Blocker mit 20 Zeichen freischalten")
        performGlobalAction(GLOBAL_ACTION_BACK)
        handler.postDelayed({
            val now = rootInActiveWindow
            if (now != null && Guard.isWatched(now.packageName) && Guard.isTamperScreen(now)) {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }, RETRY_MS)
    }

    private fun onScreenMaybeChanged(detected: TargetApp? = detectShortForm()) {
        // Apps you did not choose are neither counted nor blocked.
        val app = detected?.takeIf(store::isEnabled)
        when {
            app == null -> endSession()
            app != activeApp -> startSession(app)
            else -> flushUsage()
        }
    }

    /** Only reads the package of the front window, much cheaper than [detectShortForm]. */
    private fun isActiveAppInFront(): Boolean {
        val pkg = rootInActiveWindow?.packageName ?: return true
        return TargetApp.fromPackage(pkg) == activeApp || AdultFilter.isBrowser(pkg)
    }

    private fun detectShortForm(): TargetApp? {
        val root = rootInActiveWindow ?: return null
        TargetApp.fromPackage(root.packageName)?.let { app ->
            return if (app.isShortFormOnScreen(root)) app else null
        }
        if (!AdultFilter.isBrowser(root.packageName)) return null
        return AdultFilter.currentAddress(root)?.let(TargetApp::fromAddress)
    }

    private fun startSession(app: TargetApp) {
        endSession()
        val remaining = store.remainingMs(app)
        if (remaining != null && remaining <= 0) {
            block(app)
            return
        }
        val now = SystemClock.elapsedRealtime()
        // Show the time left every time counting starts again; only a split-second gap
        // inside the app (the screen briefly not recognised while scrolling) doesn't count.
        if (remaining != null && store.isOn(Hint.REMAINING) && (app != lastApp || now - lastSessionEnd > REMINDER_GAP_MS)) {
            val minutes = (remaining + Store.MINUTE - 1) / Store.MINUTE
            showOverlay(if (minutes == 1L) "Noch 1 Minute" else "Noch $minutes Minuten", small = true)
        }
        activeApp = app
        sessionStart = now
        pollTicks = 0
        handler.postDelayed(poll, POLL_MS)
        if (remaining != null) {
            handler.postDelayed(limitReached, remaining)
            // A warning only makes sense when the limit is longer than the warning time.
            val warnMinutes = store.warnMinutes
            if (warnMinutes > 0 && store.limitFor(app) > warnMinutes && !store.wasWarnedToday(app)) {
                handler.postDelayed(warn, (remaining - warnMinutes * Store.MINUTE).coerceAtLeast(0))
            }
        }
    }

    /** With [leftApp] the next visit always shows the time left, however soon it comes. */
    private fun endSession(leftApp: Boolean = false) {
        if (activeApp != null) {
            lastApp = if (leftApp) null else activeApp
            lastSessionEnd = SystemClock.elapsedRealtime()
        }
        flushUsage()
        activeApp = null
        handler.removeCallbacks(poll)
        handler.removeCallbacks(limitReached)
        handler.removeCallbacks(warn)
    }

    /** Writes the time since the last flush, so nothing is lost if the process dies. */
    private fun flushUsage() {
        val app = activeApp ?: return
        val now = SystemClock.elapsedRealtime()
        store.addUsage(app, now - sessionStart)
        sessionStart = now
    }

    private fun block(app: TargetApp) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBlockAt > OVERLAY_COOLDOWN_MS) {
            showOverlay(if (store.isQuietNow()) "Ruhezeit" else "Genug für heute!")
        }
        lastBlockAt = now

        if (app.wholeAppIsShortForm) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            return
        }
        // Back leaves Reels/Shorts and keeps the rest of the app usable.
        // If that is not enough, try once more and then fall back to the app's start page,
        // or to the home screen in a browser. Back also closes an app that opened straight
        // into a reel; then the app is opened again on its start page.
        val pkg = rootInActiveWindow?.packageName?.toString()?.takeIf { it in app.packages }
        val closed = { pkg != null && rootInActiveWindow?.packageName?.toString() != pkg }
        val fallback = { if (pkg == null || !openStartPage(pkg)) performGlobalAction(GLOBAL_ACTION_HOME) }
        performGlobalAction(GLOBAL_ACTION_BACK)
        handler.postDelayed({
            when {
                closed() -> fallback()
                detectShortForm() == app -> {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    handler.postDelayed({
                        if (closed() || detectShortForm() == app) fallback()
                    }, RETRY_MS)
                }
            }
        }, RETRY_MS)
    }

    /**
     * Restarts [pkg] fresh, which lands on its start page. Returns false if that fails or was
     * just tried, so an app that keeps reopening a reel can't trap you in a loop.
     */
    private fun openStartPage(pkg: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastStartPageAt < START_PAGE_COOLDOWN_MS) return false
        lastStartPageAt = now
        // An implicit intent needs no <queries> entry in the manifest.
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return runCatching { startActivity(intent) }.isSuccess
    }

    /** A big message in the middle, or with [small] a short hint near the top. */
    private fun showOverlay(message: String, small: Boolean = false) {
        removeOverlay()
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dp = { v: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics) }
        val view = TextView(this).apply {
            text = message
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, (if (small) 16f else 22f) * store.textScale)
            gravity = Gravity.CENTER
            val pad = dp(if (small) 14f else 24f).toInt()
            setPadding(pad * 3 / 2, pad, pad * 3 / 2, pad)
            background = GradientDrawable().apply {
                cornerRadius = dp(20f)
                setColor(0xEE222222.toInt())
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            if (small) {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(72f).toInt()
            } else {
                gravity = Gravity.CENTER
            }
        }
        val mode = Motion.mode(this, store)
        val fadeIn = Motion.fadeInMs(mode)
        if (fadeIn > 0) view.alpha = 0f
        runCatching {
            wm.addView(view, params)
            overlay = view
            if (fadeIn > 0) view.animate().alpha(1f).setDuration(fadeIn).start()
            handler.postDelayed(hideOverlay, OVERLAY_MS)
        }
    }

    /** Ends the hint on its own timer: a short fade, or at once when motion is calm or off. */
    private fun fadeOutOverlay() {
        val view = overlay ?: return
        val fadeOut = Motion.fadeOutMs(Motion.mode(this, store))
        if (fadeOut == 0L) return removeOverlay()
        view.animate().alpha(0f).setDuration(fadeOut).withEndAction { if (overlay === view) removeOverlay() }.start()
    }

    private fun removeOverlay() {
        handler.removeCallbacks(hideOverlay)
        val view = overlay ?: return
        overlay = null
        view.animate().cancel()
        runCatching { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(view) }
    }

    companion object {
        /** Whether the system really runs the blocker. Right after a start it may still be STUCK for a moment. */
        fun state(context: Context): ServiceState {
            val me = ComponentName(context, BlockerService::class.java)
            val listed = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')?.any { ComponentName.unflattenFromString(it) == me } == true
            // This list holds only bound services, so a crashed one is missing from it.
            val bound = context.getSystemService(AccessibilityManager::class.java)
                .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { ComponentName.unflattenFromString(it.id) == me }
            return ServiceState.of(listed, bound)
        }

        private const val DEBOUNCE_MS = 150L
        private const val SCREEN_MAX_WAIT_MS = 300L
        private const val BROWSER_CHECK_MS = 500L
        private const val POLL_MS = 1_000L
        private const val FULL_CHECK_TICKS = 5
        private const val RETRY_MS = 600L
        // Long enough for the browser to come up with the harmless page.
        private const val LEAVE_MS = 1_500L
        // After RETRY_MS + LEAVE_MS, so it also catches a browser that closes after the harmless page was asked for.
        private const val LATE_CLOSE_MS = 2_500L
        private const val OVERLAY_MS = 2_500L
        // Longer than one missed check while swiping between reels, shorter than leaving and tapping another.
        private const val REMINDER_GAP_MS = 400L
        private const val OVERLAY_COOLDOWN_MS = 4_000L
        private const val START_PAGE_COOLDOWN_MS = 10_000L
    }
}
