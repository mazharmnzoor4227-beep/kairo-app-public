package com.mazharansari.lumi

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Approval from the notification shade — the user does not have to open the app.
 *
 * How it joins the existing system: ToolRun.gate() (Agent22.kt) is the ONE place every
 * approval-gated tool waits. It creates a CompletableDeferred<Int> on the ToolStep
 * (1 = Allow, 2 = Always, 0 = Deny) and suspends on it; the in-chat Allow/Always/Deny
 * buttons complete that same deferred. This registry keeps a reference to that exact
 * deferred, so tapping Approve/Reject in the notification resolves the real gate —
 * the agent continues (or is declined) exactly as if the in-chat button was tapped.
 * CompletableDeferred.complete() returns false if the other surface won the race,
 * so a double-tap or an in-app tap can never double-approve.
 *
 * "Always" is deliberately NOT a notification action: a permanent grant should not be
 * one lock-screen tap. Approve here is Allow-once (1); Always stays in-app.
 *
 * Safety: the receiver is declared exported=false and only ever reached through our own
 * immutable PendingIntents (explicit component), so no other app can forge a decision.
 * If the process was killed while an approval was pending, the gate (and the agent run)
 * died with it; a stale notification tap then just clears the notification.
 */
object ApprovalNotify29 {
    const val ACTION = "com.mazharansari.lumi.APPROVAL_ACTION"
    const val EXTRA_ID = "approval_id"
    const val EXTRA_DECISION = "decision"          // 1 = Approve, 0 = Reject; -1 = swiped away
    const val EXTRA_NOTIF = "notif_id"
    private const val DECISION_DISMISSED = -1

    private class Entry(
        val id: Long,                              // = ToolStep.id (nanoTime, unique per step)
        val msgId: Long,
        val step: ToolStep,
        val gate: CompletableDeferred<Int>,
        val tool: String,
        val group: String,
        val summary: String,
        val notifId: Int,
    ) { @Volatile var posted = false; @Volatile var dismissed = false }

    private val pending = ConcurrentHashMap<Long, Entry>()
    private val nextNotifId = AtomicInteger(31_000)
    /** Messages that waited for an approval at least once — their "done" ping always posts. */
    private val hadApproval = ConcurrentHashMap.newKeySet<Long>()
    /** "Approved — working…" notification id per message, cleared when the task-done ping lands. */
    private val feedbackByMsg = ConcurrentHashMap<Long, Int>()

    /**
     * Called from ToolRun.gate() the moment the step starts waiting. Registers the gate and,
     * if the user is already outside the app, posts the Approve/Reject notification at once.
     * If they are inside, nothing posts now; Notify29.onAppBackground() posts it if they leave
     * while it is still pending. Returns the approval id (pass it back to [unregister]).
     */
    fun register(msgId: Long, step: ToolStep, tool: String, group: String, args: JSONObject): Long {
        val gate = step.gate ?: return step.id     // gate() sets step.gate before calling us
        if (hadApproval.size > 128) hadApproval.clear()
        hadApproval.add(msgId)
        val e = Entry(step.id, msgId, step, gate, tool, group, summarize(args), nextNotifId.getAndIncrement())
        pending[e.id] = e
        if (!S.foreground) post(e)
        return e.id
    }

    /**
     * Called from ToolRun.gate() in a finally, however the wait ended (in-app tap,
     * notification tap, stop/cancel, error). Removes the registry entry and takes the
     * notification down if it is still up.
     */
    fun unregister(id: Long) {
        val e = pending.remove(id) ?: return
        if (e.posted) Notify29.appCtx()?.let { Notify29.cancel(it, e.notifId) }
    }

    /** User left the app: post a notification for every approval still waiting (unless swiped away). */
    fun repostPending() {
        if (!S.flag("notifyApproval", true)) return
        pending.values.forEach { if (!it.posted && !it.dismissed) post(it) }
    }

    /** User returned: hide approval notifications (in-chat buttons are visible), keep the gates. */
    fun cancelPosted() {
        val ctx = Notify29.appCtx() ?: return
        pending.values.forEach { if (it.posted) { Notify29.cancel(ctx, it.notifId); it.posted = false; it.dismissed = false } }
    }

    fun consumeHadApproval(msgId: Long): Boolean = hadApproval.remove(msgId)

    fun clearFeedback(msgId: Long) {
        val id = feedbackByMsg.remove(msgId) ?: return
        Notify29.appCtx()?.let { Notify29.cancel(it, id) }
    }

    /**
     * The actual decision, from the notification. Removes the entry first (atomic), then
     * completes the real gate. Returns true only if this tap is what resolved the gate.
     */
    fun resolve(ctx: Context, id: Long, decision: Int, notifId: Int): Boolean {
        val e = pending[id]
        if (e == null) {                           // already decided in-app, or process was killed
            if (notifId != 0) Notify29.cancel(ctx, notifId)
            return false
        }
        if (decision == DECISION_DISMISSED) {      // swiped away: respect it, gate keeps waiting in-app
            e.posted = false; e.dismissed = true; return false
        }
        if (!pending.remove(id, e)) return false   // another surface resolved it first
        val won = e.gate.complete(decision)
        if (won) e.step.status = if (decision > 0) "running" else "denied"
        // Replace the approval notification with a quiet confirmation so the user, still
        // outside the app, can see the tap landed. The task-done ping replaces this later.
        val text = if (!won) "Already decided in the app — " + e.tool
            else if (decision > 0) "Approved — " + Brand.NAME + " is working on " + e.tool + "…"
            else "Rejected — " + e.tool + " will not run."
        val n = Notify29.base(ctx, Notify29.CHANNEL_REPLIES)
            .setContentTitle(if (decision > 0 && won) Brand.NAME + " approved" else Brand.NAME + " approval")
            .setContentText(text)
            .setAutoCancel(true)
            .setSilent(true)
            .setTimeoutAfter(10 * 60_000)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        feedbackByMsg[e.msgId] = e.notifId
        Notify29.post(ctx, e.notifId, n)
        return won
    }

    // ---------- notification construction ----------

    private fun post(e: Entry) {
        if (!S.flag("notifyApproval", true)) return
        val ctx = Notify29.appCtx() ?: return
        val head = e.group + " · " + e.tool
        val body = if (e.summary.isBlank()) head else head + "\n" + e.summary
        // Lock-screen (public) version: tool name only, never the arguments.
        val publicVersion = Notify29.base(ctx, Notify29.CHANNEL_APPROVALS)
            .setContentTitle(Brand.NAME + " needs your approval")
            .setContentText(head)
            .build()
        val n = Notify29.base(ctx, Notify29.CHANNEL_APPROVALS)
            .setContentTitle(Brand.NAME + " needs your approval")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                body + "\n\nTap Approve to let it run, or Reject to stop it. You don't need to open the app."))
            .setAutoCancel(false)
            .setOngoing(false)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setDeleteIntent(actionIntent(ctx, e, DECISION_DISMISSED))
            .addAction(NotificationCompat.Action.Builder(
                R.drawable.ic_launcher_mono_img, "Approve", actionIntent(ctx, e, 1)).build())
            .addAction(NotificationCompat.Action.Builder(
                R.drawable.ic_launcher_mono_img, "Reject", actionIntent(ctx, e, 0)).build())
            .build()
        e.posted = Notify29.post(ctx, e.notifId, n)
    }

    private fun actionIntent(ctx: Context, e: Entry, decision: Int): PendingIntent {
        // Unique data URI per approval+decision: PendingIntent equality ignores extras,
        // so without this, concurrent approvals would overwrite each other's intents.
        val intent = Intent(ctx, ApprovalActionReceiver::class.java)
            .setAction(ACTION)
            .setData(Uri.parse("kairo://approval/" + e.id + "/" + decision))
            .putExtra(EXTRA_ID, e.id)
            .putExtra(EXTRA_DECISION, decision)
            .putExtra(EXTRA_NOTIF, e.notifId)
        return PendingIntent.getBroadcast(ctx, e.notifId * 4 + (decision + 1), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * One short, safe line describing what will run. Sensitive-looking keys and nested
     * payloads (file contents, bodies) are never shown; values are truncated. This text
     * can sit on a lock screen, so it errs on showing less.
     */
    private fun summarize(args: JSONObject): String {
        val sensitive = Regex("(?i)token|key|secret|pass|auth|credential|cookie|body|content|files")
        val parts = ArrayList<String>()
        runCatching {
            val keys = args.keys()
            while (keys.hasNext() && parts.size < 3) {
                val k = keys.next()
                if (sensitive.containsMatchIn(k)) continue
                val v = args.opt(k) ?: continue
                val s = when (v) {
                    is JSONArray -> "[" + v.length() + " items]"
                    is JSONObject -> "[details]"
                    else -> v.toString().replace(Regex("\\s+"), " ").trim().take(70)
                }
                if (s.isNotBlank() && s != "null") parts.add(k + ": " + s)
            }
        }
        return parts.joinToString("  ·  ").take(180)
    }
}

/**
 * Receives Approve / Reject / swipe-away taps from the approval notification.
 * Declared in the manifest with exported=false; only our own PendingIntents reach it.
 * Uses the Context it is handed, never S.app, so it cannot crash if the process was
 * restarted just to deliver this broadcast (registry is empty then; tap is a no-op
 * that clears the stale notification).
 */
class ApprovalActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApprovalNotify29.ACTION) return
        val id = intent.getLongExtra(ApprovalNotify29.EXTRA_ID, 0L)
        if (id == 0L) return
        val decision = intent.getIntExtra(ApprovalNotify29.EXTRA_DECISION, 0)
        val notifId = intent.getIntExtra(ApprovalNotify29.EXTRA_NOTIF, 0)
        runCatching { ApprovalNotify29.resolve(context.applicationContext, id, decision, notifId) }
    }
}
