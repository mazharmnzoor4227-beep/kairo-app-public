package com.mazharansari.lumi

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Real notifications, with the real brand logo:
 *  - small icon: R.drawable.ic_launcher_mono_img (the launcher icon's monochrome silhouette,
 *    the shape Android wants for the status bar),
 *  - large icon: R.drawable.brand_mark (the same logo the app shows in its own UI).
 *
 * Two kinds:
 *  - "approvals" channel (HIGH, heads-up): an agent tool is blocked waiting for the user.
 *    Built by ApprovalNotify29 with Approve / Reject actions that resolve the real gate.
 *  - "replies" channel (DEFAULT): a reply / task finished while the user was away.
 *    This is what the onboarding notification permission is for; the finished-task one can
 *    be turned off in Settings, Notifications ("notifyDone"). Approval notifications have
 *    their own flag ("notifyApproval", default on) so turning off reply pings never
 *    silently blocks the agent.
 */
object Notify29 {
    internal const val CHANNEL_REPLIES = "replies"
    internal const val CHANNEL_APPROVALS = "approvals"
    private const val ID_DONE = 2901

    // ---------- shared plumbing (also used by ApprovalNotify29) ----------

    internal fun appCtx(): Context? = runCatching { S.app }.getOrNull()

    internal fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    internal fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_REPLIES) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_REPLIES, "Replies", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "When a long reply or task finishes while you are away" })
        if (nm.getNotificationChannel(CHANNEL_APPROVALS) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_APPROVALS, "Approvals", NotificationManager.IMPORTANCE_HIGH)
                .apply {
                    description = "When the agent needs your approval to run a tool. Approve or reject right from the notification."
                    enableVibration(true)
                })
    }

    /** The real logo, decoded once. Null only if the resource somehow fails to decode. */
    @Volatile private var logo: Bitmap? = null
    internal fun brandLogo(ctx: Context): Bitmap? = logo ?: runCatching {
        BitmapFactory.decodeResource(ctx.resources, R.drawable.brand_mark)
    }.getOrNull()?.also { logo = it }

    /** Builder pre-filled with the real icons + brand colour; caller adds title/text/actions. */
    internal fun base(ctx: Context, channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_launcher_mono_img)
            .setLargeIcon(brandLogo(ctx))
            .setColor(Tok.DEF_ACCENT.toInt())
            .setContentIntent(openApp(ctx, channel.hashCode()))

    internal fun openApp(ctx: Context, requestCode: Int): PendingIntent = PendingIntent.getActivity(ctx, requestCode,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Returns false when the notification permission is missing, so callers can retry later. */
    internal fun post(ctx: Context, id: Int, n: android.app.Notification): Boolean {
        if (!canPost(ctx)) return false
        return runCatching { ensureChannels(ctx); NotificationManagerCompat.from(ctx).notify(id, n) }.isSuccess
    }

    internal fun cancel(ctx: Context, id: Int) =
        runCatching { NotificationManagerCompat.from(ctx).cancel(id) }.let { }

    // ---------- app foreground / background hooks (wired in MainActivity) ----------

    /** User left the app: surface every approval that is still waiting on them. */
    fun onAppBackground() = ApprovalNotify29.repostPending()

    /** User is back in the app: the in-chat Allow/Deny buttons are the surface now. */
    fun onAppForeground() = ApprovalNotify29.cancelPosted()

    // ---------- task finished ----------

    /** Called when a chat reply finishes. startedAt = when the reply began. */
    fun replyDone(chatTitle: String, startedAt: Long) = replyDone(chatTitle, startedAt, 0L)

    /**
     * Same, with the message id. If this reply had to wait for an approval, the user was
     * pulled away mid-task, so "done" is always posted (the 15s long-task rule is skipped)
     * and the earlier "Approved — working…" note is replaced by this one.
     */
    fun replyDone(chatTitle: String, startedAt: Long, msgId: Long) {
        val hadApproval = msgId != 0L && ApprovalNotify29.consumeHadApproval(msgId)
        if (msgId != 0L) ApprovalNotify29.clearFeedback(msgId)
        if (S.foreground) return                                    // user is looking at the app
        if (!S.flag("notifyDone", true)) return                     // turned off in Settings
        if (!hadApproval && System.currentTimeMillis() - startedAt < 15_000) return // only long tasks
        if (S.callMode) return                                      // live call: user is present
        taskDone(chatTitle.ifBlank { "Your reply is ready" })
    }

    /** "Kaam pura ho gaya" — posted whenever the caller knows a task finished in the background. */
    fun taskDone(detail: String) {
        if (S.foreground) return
        val ctx = appCtx() ?: return
        val n = base(ctx, CHANNEL_REPLIES)
            .setContentTitle(Brand.NAME + " — task done")
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        post(ctx, ID_DONE, n)
    }
}
