package com.yuxizhang.doomscroll

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

/** How much the app moves: not at all, calmly (short cross-fades only), or fully. */
enum class MotionMode { OFF, REDUCED, FULL }

/**
 * One place for the animation setting (DESIGN.md, Abschnitt 4 und 6f): the switch "Animationen"
 * and "Bewegung reduzieren" (follow the phone / on / off), read together with the phone's own
 * animation scale. Every animation in the app asks [mode] and then only uses the values here.
 */
object Motion {
    const val REDUCE_SYSTEM = "system"
    const val REDUCE_ON = "on"
    const val REDUCE_OFF = "off"
    val REDUCE_VALUES = listOf(REDUCE_SYSTEM, REDUCE_ON, REDUCE_OFF)

    /** Calm version of a movement: a short cross-fade. */
    const val REDUCED_MS = 160L
    private const val FADE_IN_MS = 300L

    /** The exit is about 65 % of the entrance (DESIGN.md 6f). */
    private const val FADE_OUT_MS = 200L

    /** Unknown or missing values count as the default, so old or damaged backups stay readable. */
    fun cleanReduce(raw: String?): String = raw?.takeIf { it in REDUCE_VALUES } ?: REDUCE_SYSTEM

    /**
     * [on] is the "Animationen" switch. With "Wie System" the phone decides: an animation scale
     * of 0 ("Animationen entfernen") gives calm motion, not "off".
     */
    fun mode(on: Boolean, reduce: String, systemScale: Float): MotionMode = when {
        !on -> MotionMode.OFF
        reduce == REDUCE_ON -> MotionMode.REDUCED
        reduce == REDUCE_OFF -> MotionMode.FULL
        systemScale <= 0f -> MotionMode.REDUCED
        else -> MotionMode.FULL
    }

    fun fadeInMs(mode: MotionMode): Long = when (mode) {
        MotionMode.OFF -> 0L
        MotionMode.REDUCED -> REDUCED_MS
        MotionMode.FULL -> FADE_IN_MS
    }

    fun fadeOutMs(mode: MotionMode): Long = when (mode) {
        MotionMode.FULL -> FADE_OUT_MS
        else -> 0L
    }

    /** Current mode from the stored setting and the phone's animation scale. */
    fun mode(context: Context, store: Store = Store.get(context)): MotionMode {
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        return mode(store.motionOn, store.motionReduce, scale)
    }
}

/** Dialog windows animate by themselves; outside full motion they appear and vanish at once. */
fun Dialog.showFollowing(mode: MotionMode) {
    if (mode != MotionMode.FULL) window?.setWindowAnimations(0)
    show()
}

/** Screen changes follow the motion setting: none when off, a cross-fade when calm. */
open class MotionActivity : Activity() {

    override fun startActivity(intent: Intent?, options: Bundle?) {
        super.startActivity(intent, options)
        applyTransition()
    }

    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        super.startActivityForResult(intent, requestCode, options)
        applyTransition()
    }

    override fun finish() {
        super.finish()
        applyTransition()
    }

    @Suppress("DEPRECATION")
    private fun applyTransition() {
        when (Motion.mode(this)) {
            MotionMode.OFF -> overridePendingTransition(0, 0)
            MotionMode.REDUCED -> overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            MotionMode.FULL -> Unit
        }
    }
}
