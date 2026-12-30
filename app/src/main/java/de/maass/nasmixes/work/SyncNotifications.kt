package de.maass.nasmixes.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import de.maass.nasmixes.MainActivity
import de.maass.nasmixes.R

/**
 * Sync/download notifications as Android 16+ **Live Updates**:
 * a promoted ongoing notification with [Notification.ProgressStyle] that the system shows as a
 * status-bar chip (with [Notification.Builder.setShortCriticalText]) and prominently on the lock screen.
 * On Android 17 the progress segments use the new semantic colours.
 */
object SyncNotifications {
    const val CHANNEL = "sync"
    const val ID = 4711
    const val DONE_ID = 4712

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Mixe synchronisieren", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Fortschritt beim Scannen und Herunterladen deiner Mixe"
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
    }

    private fun contentIntent(context: Context) = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * @param segments relative sizes of the progress segments (e.g. tracks per mix); empty = single segment
     * @param progress progress in the same units as the sum of [segments], or -1 for indeterminate
     */
    fun progress(
        context: Context,
        title: String,
        text: String,
        chip: String?,
        segments: List<Int>,
        progress: Int,
    ): Notification {
        ensureChannel(context)
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)

        if (Build.VERSION.SDK_INT >= 36) {
            val segs = segments.filter { it > 0 }.ifEmpty { listOf(100) }
            val style = Notification.ProgressStyle()
                .setStyledByProgress(true)
                .setProgressSegments(segs.map { len ->
                    Notification.ProgressStyle.Segment(len).also { seg ->
                        if (Build.VERSION.SDK_INT >= 37) seg.setSemanticStyle(Notification.SEMANTIC_STYLE_INFO)
                    }
                })
            // Mark the boundary between mixes with points.
            if (segs.size > 1) {
                var acc = 0
                style.setProgressPoints(segs.dropLast(1).map { len ->
                    acc += len
                    Notification.ProgressStyle.Point(acc)
                })
            }
            if (progress < 0) style.setProgressIndeterminate(true) else style.setProgress(progress)
            builder.setStyle(style)
            requestPromoted(builder)
            chip?.let(builder::setShortCriticalText)
        } else {
            val max = segments.sum().coerceAtLeast(1)
            builder.setProgress(max, progress.coerceAtLeast(0), progress < 0)
        }
        return builder.build()
    }

    /** Live Update opt-in: a builder method since Android 16 QPR2 (36.1), an extra on 36.0. */
    private fun requestPromoted(builder: Notification.Builder) {
        if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            builder.setRequestPromotedOngoing(true)
        } else {
            builder.addExtras(Bundle().apply { putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true) })
        }
    }

    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

    fun finished(context: Context, title: String, text: String, success: Boolean): Notification {
        ensureChannel(context)
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(if (success) R.drawable.ic_stat_music else R.drawable.ic_stat_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent(context))
            .setAutoCancel(true)
            .setTimeoutAfter(10 * 60_000L)
        if (Build.VERSION.SDK_INT >= 37) {
            builder.setStyle(
                Notification.ProgressStyle()
                    .setProgressSegments(listOf(Notification.ProgressStyle.Segment(1).setSemanticStyle(
                        if (success) Notification.SEMANTIC_STYLE_SAFE else Notification.SEMANTIC_STYLE_DANGER
                    )))
                    .setProgress(1)
            )
        }
        return builder.build()
    }
}
