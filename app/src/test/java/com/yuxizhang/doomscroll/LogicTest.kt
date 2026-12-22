package com.yuxizhang.doomscroll

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Version comparison: the update check and the "what's new" popup depend on it. */
class UpdaterTest {

    @Test
    fun comparesNumberByNumber() {
        assertTrue(Updater.isNewer("1.10", "1.9"))
        assertFalse(Updater.isNewer("1.9", "1.10"))
        assertTrue(Updater.isNewer("2.0", "1.99"))
    }

    @Test
    fun threePartVersionIsNewerThanTheTwoPartOneBeforeIt() {
        // Installed 1.28 apps have to be offered 1.29.0.
        assertTrue(Updater.isNewer("1.29.0", "1.28"))
        assertFalse(Updater.isNewer("1.28", "1.29.0"))
    }

    @Test
    fun sameVersionIsNotNewer() {
        assertFalse(Updater.isNewer("1.28", "1.28"))
        assertFalse(Updater.isNewer("1.28.0", "1.28"))
    }

    @Test
    fun differentLengthsAndGarbage() {
        assertTrue(Updater.isNewer("1.28.1", "1.28"))
        assertFalse(Updater.isNewer("1.28", "1.28.1"))
        // Unreadable parts count as 0 instead of crashing the check.
        assertFalse(Updater.isNewer("abc", "1.0"))
        assertTrue(Updater.isNewer("1.1", "x"))
    }
}

/** The settings keep listing a crashed blocker, so only a bound one counts as on. */
class ServiceStateTest {

    @Test
    fun listedButNotBoundIsStuck() {
        assertEquals(ServiceState.STUCK, ServiceState.of(listed = true, bound = false))
        assertEquals(ServiceState.ON, ServiceState.of(listed = true, bound = true))
        assertEquals(ServiceState.OFF, ServiceState.of(listed = false, bound = false))
    }
}

/** Quiet hours run past midnight; this is the part of the time logic that needs no clock. */
class QuietWindowTest {

    @Test
    fun windowWithinOneDay() {
        assertTrue(Store.inWindow(9 * 60, 8 * 60, 17 * 60))
        assertTrue(Store.inWindow(8 * 60, 8 * 60, 17 * 60))
        assertFalse(Store.inWindow(17 * 60, 8 * 60, 17 * 60))
        assertFalse(Store.inWindow(7 * 60, 8 * 60, 17 * 60))
    }

    @Test
    fun windowPastMidnight() {
        val start = 22 * 60
        val end = 7 * 60
        assertTrue(Store.inWindow(23 * 60 + 59, start, end))
        assertTrue(Store.inWindow(0, start, end))
        assertTrue(Store.inWindow(6 * 60 + 59, start, end))
        assertFalse(Store.inWindow(7 * 60, start, end))
        assertFalse(Store.inWindow(12 * 60, start, end))
        assertTrue(Store.inWindow(22 * 60, start, end))
    }

    @Test
    fun emptyWindowNeverBlocks() {
        assertFalse(Store.inWindow(0, 600, 600))
        assertFalse(Store.inWindow(600, 600, 600))
    }
}

class CleanWordTest {

    @Test
    fun trimsAndLowercases() {
        assertEquals("deepfake", Store.cleanWord("  DeepFake "))
    }

    @Test
    fun tooShortWordsAreRejected() {
        assertNull(Store.cleanWord("a"))
        assertNull(Store.cleanWord("   "))
        assertEquals("ab", Store.cleanWord("AB"))
    }
}

class AdultFilterTest {

    @Test
    fun knownSitesAndWordsAreBlocked() {
        assertTrue(AdultFilter.isPorn("https://www.pornhub.com/view_video"))
        assertTrue(AdultFilter.isPorn("Hentai Anime"))
        assertTrue(AdultFilter.isPorn("https://beeg.com/"))
        assertTrue(AdultFilter.isPorn("https://de.beeg.com/abc"))
    }

    @Test
    fun harmlessPagesStayOpen() {
        assertFalse(AdultFilter.isPorn("https://www.wikipedia.org/wiki/Sexualkunde"))
        assertFalse(AdultFilter.isPorn("https://example.com/xxxl-sale"))
        assertFalse(AdultFilter.isPorn("Milford Sound Neuseeland"))
        assertFalse(AdultFilter.isPorn("https://notbeeg.com/"))
    }

    @Test
    fun wholeWordsOnly() {
        assertTrue(AdultFilter.isPorn("best xxx site"))
        assertTrue(AdultFilter.isPorn("milf videos"))
    }

    @Test
    fun firefoxDescriptionGivesTheBareAddress() {
        // A listed domain without a path only matches once the hint after it is gone.
        val address = AdultFilter.addressFromDescription(" beeg.com. Search or enter address")
        assertEquals("beeg.com", address)
        assertTrue(AdultFilter.isPorn(address))
        assertEquals("best xxx site", AdultFilter.addressFromDescription(" best xxx site. Suche oder Adresse"))
        assertEquals("example.com/?q=1", AdultFilter.addressFromDescription("example.com/?q=1"))
    }

    @Test
    fun ownWordsAreMatchedLikeKeywords() {
        assertFalse(AdultFilter.isPorn("deepfake tutorial"))
        assertTrue(AdultFilter.isPorn("Deepfake tutorial", setOf("deepfake")))
    }
}

/** Leaving a blocked page must keep the browser usable without ever leaving porn in front. */
class LeaveBlockedPageTest {

    private val chrome = "com.android.chrome"

    @Test
    fun backIsEnoughOnlyOnAHarmlessPageOfTheSameBrowser() {
        assertFalse(AdultFilter.backWasNotEnough(chrome, chrome, "en.wikipedia.org/wiki/Bird", emptySet()))
        assertTrue(AdultFilter.backWasNotEnough(chrome, chrome, "example.com/?q=porn", emptySet()))
        assertTrue(AdultFilter.backWasNotEnough(chrome, chrome, "example.com/?q=deepfake", setOf("deepfake")))
        // Back closed the browser: it has to come back, on a harmless page.
        assertTrue(AdultFilter.backWasNotEnough(chrome, "com.android.launcher", null, emptySet()))
        assertTrue(AdultFilter.backWasNotEnough(chrome, null, null, emptySet()))
    }

    @Test
    fun onlyAppsReadAsAWholeNeedTheRestartCooldown() {
        assertTrue(AdultFilter.readsWholeScreen(AdultFilter.GOOGLE_APP))
        assertTrue(AdultFilter.readsWholeScreen("com.heytap.browser"))
        assertFalse(AdultFilter.readsWholeScreen(chrome))
    }

    @Test
    fun theNeutralPageIsNeverBlockedItself() {
        assertFalse(AdultFilter.isPorn(AdultFilter.NEUTRAL_PAGE))
    }
}

class TargetAppTest {

    @Test
    fun addressesMapToTheirApp() {
        assertEquals(TargetApp.YOUTUBE, TargetApp.fromAddress("https://m.youtube.com/shorts/abc"))
        assertEquals(TargetApp.INSTAGRAM, TargetApp.fromAddress("instagram.com/reel/xyz"))
        assertEquals(TargetApp.TIKTOK, TargetApp.fromAddress("https://www.tiktok.com/@a/video/1"))
        assertEquals(TargetApp.FACEBOOK, TargetApp.fromAddress("https://facebook.com/reel/1"))
    }

    @Test
    fun normalPagesAreNotShortVideos() {
        assertNull(TargetApp.fromAddress("https://www.youtube.com/watch?v=abc"))
        assertNull(TargetApp.fromAddress("https://www.instagram.com/someone/"))
    }

    @Test
    fun packagesMapToTheirApp() {
        assertEquals(TargetApp.TIKTOK, TargetApp.fromPackage("com.ss.android.ugc.trill"))
        assertNull(TargetApp.fromPackage("com.android.chrome"))
        assertNull(TargetApp.fromPackage(null))
    }
}

class UnlockTextTest {

    @Test
    fun normalizeIgnoresCasePunctuationAndSpaces() {
        assertEquals(
            "ich entscheide mich bewusst",
            UnlockActivity.normalize("  Ich entscheide, mich   BEWUSST! "),
        )
    }

    @Test
    fun everyWordStillCounts() {
        val a = UnlockActivity.normalize("Ich schaue weiter.")
        val b = UnlockActivity.normalize("Ich schaue nicht weiter.")
        assertTrue(a != b)
    }
}

/** The version list in the app has to stay newest first, or "what's new" shows the wrong entries. */
class ChangelogTest {

    @Test
    fun entriesAreStrictlyDescending() {
        val versions = Changelog.entries.map { it.first }
        versions.zipWithNext().forEach { (newer, older) ->
            assertTrue("$newer should come before $older", Updater.isNewer(newer, older))
        }
    }

    @Test
    fun sinceReturnsEverythingBetween() {
        val shown = Changelog.since("1.26", "1.28").map { it.first }
        assertEquals(listOf("1.28", "1.27"), shown)
    }

    @Test
    fun unknownPreviousVersionShowsOnlyTheCurrentOne() {
        assertEquals(listOf("1.28"), Changelog.since(null, "1.28").map { it.first })
    }

    @Test
    fun nothingNewWhenVersionsMatch() {
        assertTrue(Changelog.since("1.28", "1.28").isEmpty())
    }
}

class BackupTest {

    @Test
    fun rejectsTextThatIsNoJson() {
        val result = Backup.read("hallo")
        assertTrue(result.isFailure)
        assertEquals("Das ist keine Sicherungsdatei.", result.exceptionOrNull()?.message)
    }

    @Test
    fun rejectsOtherApps() {
        val result = Backup.read("""{"app":"de.andere","schema":1,"values":{}}""")
        assertEquals("Das ist keine Sicherung von Doomscroll Blocker.", result.exceptionOrNull()?.message)
    }

    @Test
    fun rejectsNewerSchema() {
        val result = Backup.read("""{"app":"com.yuxizhang.doomscroll","schema":${Store.SCHEMA + 1},"values":{}}""")
        assertTrue(result.isFailure)
    }

    @Test
    fun readsOlderAndCurrentSchema() {
        val old = Backup.read("""{"app":"com.yuxizhang.doomscroll","values":{"global_limit":20}}""")
        assertEquals(20, old.getOrThrow().getInt("global_limit"))
        val current = Backup.read("""{"app":"com.yuxizhang.doomscroll","schema":${Store.SCHEMA},"values":{}}""")
        assertEquals(0, current.getOrThrow().length())
    }

    @Test
    fun missingValuesGiveAnEmptyBackup() {
        assertEquals(0, Backup.read("""{"app":"com.yuxizhang.doomscroll","schema":1}""").getOrThrow().length())
    }
}

/** Animation setting: which mode results from the switch, "Bewegung reduzieren" and the phone's animation scale. */
class MotionTest {

    @Test
    fun switchOffAlwaysWins() {
        for (reduce in Motion.REDUCE_VALUES) {
            for (scale in listOf(0f, 1f, 2f)) {
                assertEquals(MotionMode.OFF, Motion.mode(false, reduce, scale))
            }
        }
    }

    @Test
    fun followingThePhoneUsesItsAnimationScale() {
        assertEquals(MotionMode.FULL, Motion.mode(true, Motion.REDUCE_SYSTEM, 1f))
        assertEquals(MotionMode.FULL, Motion.mode(true, Motion.REDUCE_SYSTEM, 0.5f))
        // "Animationen entfernen" starts calm motion, not "off".
        assertEquals(MotionMode.REDUCED, Motion.mode(true, Motion.REDUCE_SYSTEM, 0f))
    }

    @Test
    fun ownChoiceOverridesThePhone() {
        assertEquals(MotionMode.REDUCED, Motion.mode(true, Motion.REDUCE_ON, 1f))
        assertEquals(MotionMode.FULL, Motion.mode(true, Motion.REDUCE_OFF, 0f))
    }

    @Test
    fun unknownReduceValueCountsAsFollowingThePhone() {
        assertEquals(Motion.REDUCE_SYSTEM, Motion.cleanReduce(null))
        assertEquals(Motion.REDUCE_SYSTEM, Motion.cleanReduce(""))
        assertEquals(Motion.REDUCE_SYSTEM, Motion.cleanReduce("ja"))
        for (value in Motion.REDUCE_VALUES) assertEquals(value, Motion.cleanReduce(value))
    }

    @Test
    fun fadesJumpWhenOffAndAreShortWhenCalm() {
        assertEquals(0L, Motion.fadeInMs(MotionMode.OFF))
        assertEquals(0L, Motion.fadeOutMs(MotionMode.OFF))
        assertEquals(Motion.REDUCED_MS, Motion.fadeInMs(MotionMode.REDUCED))
        assertEquals(0L, Motion.fadeOutMs(MotionMode.REDUCED))
        assertTrue(Motion.fadeInMs(MotionMode.FULL) > Motion.REDUCED_MS)
        assertTrue(Motion.fadeOutMs(MotionMode.FULL) in 1 until Motion.fadeInMs(MotionMode.FULL))
    }

    @Test
    fun backupsKeepTheMotionSettingsAndOldOnesStillRead() {
        assertTrue(Store.isSafeKey(Store.KEY_MOTION_ON))
        assertTrue(Store.isSafeKey(Store.KEY_MOTION_REDUCE))
        val withMotion = Backup.read(
            """{"app":"com.yuxizhang.doomscroll","schema":${Store.SCHEMA},"values":{"motion_on":false,"motion_reduce":"on"}}""",
        ).getOrThrow()
        assertFalse(withMotion.getBoolean(Store.KEY_MOTION_ON))
        assertEquals("on", withMotion.getString(Store.KEY_MOTION_REDUCE))
        // A backup from before the switch has no motion keys; the app then keeps its defaults.
        val old = Backup.read("""{"app":"com.yuxizhang.doomscroll","schema":1,"values":{"global_limit":20}}""").getOrThrow()
        assertTrue(old.optBoolean(Store.KEY_MOTION_ON, true))
        assertEquals(Motion.REDUCE_SYSTEM, Motion.cleanReduce(old.optString(Store.KEY_MOTION_REDUCE)))
    }
}
