package com.yuxizhang.doomscroll

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * A few times a day, also while the app is closed: warns when the blocker has stopped running,
 * and looks for a new version, which is announced once.
 */
class UpdateJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        // A blocker that seems dead gets a moment: right after boot or an update the system may still be starting it.
        val grace = if (BlockerService.state(this) == ServiceState.STUCK) BIND_GRACE_MS else 0L
        Handler(Looper.getMainLooper()).postDelayed({
            if (BlockerService.state(this) == ServiceState.STUCK) notifyBlockerOff(this)
            // With the notification off the background lookup would only cost data and battery;
            // the app still checks when it is opened.
            if (!Store.get(this).isOn(Hint.UPDATE_NOTIFICATION)) {
                jobFinished(params, false)
            } else {
                Updater.check(this) { result ->
                    result.getOrNull()?.let { notifyOnce(this, it) }
                    jobFinished(params, false)
                }
            }
        }, grace)
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB_ID = 42
        private const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 1
        private const val INTERVAL_MS = 6 * 60 * 60 * 1000L
        private const val BLOCKER_CHANNEL = "blocker_off"
        private const val BLOCKER_NOTIFICATION_ID = 2
        private const val BIND_GRACE_MS = 15_000L

        private fun notifyBlockerOff(context: Context) {
            if (!Store.get(context).isOn(Hint.BLOCKER_OFF_NOTIFICATION)) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.areNotificationsEnabled()) return
            manager.createNotificationChannel(
                NotificationChannel(BLOCKER_CHANNEL, "Blocker ist aus", NotificationManager.IMPORTANCE_DEFAULT)
            )
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val text = "Schalte „Doomscroll Blocker“ in den Bedienungshilfen aus und wieder ein."
            val notification = Notification.Builder(context, BLOCKER_CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("Blocker ist aus")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                // Checked every few hours: a warning that is still showing does not ring again.
                .setOnlyAlertOnce(true)
                .build()
            manager.notify(BLOCKER_NOTIFICATION_ID, notification)
        }

        fun cancelBlockerOff(context: Context) =
            context.getSystemService(NotificationManager::class.java).cancel(BLOCKER_NOTIFICATION_ID)

        /** Safe to call often; an already scheduled job is left alone. */
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJob::class.java))
                .setPeriodic(INTERVAL_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build()
            // Never let the update check take the blocker down with it.
            runCatching { scheduler.schedule(job) }
        }

        /** Shows the notification unless this version was already announced. */
        fun notifyOnce(context: Context, release: Updater.Release) {
            val store = Store.get(context)
            if (!store.isOn(Hint.UPDATE_NOTIFICATION) || store.notifiedVersion == release.version) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.areNotificationsEnabled()) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT)
            )
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Doomscroll Blocker ${release.version} ist da")
                .setContentText("Tippe hier und installiere das Update in der App.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
            store.notifiedVersion = release.version
        }
    }
}
