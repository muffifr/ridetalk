package com.ridetalk.telecom

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ridetalk.MainActivity

/** The on-screen "incoming ride" card, with Answer and Decline, required for self-managed calls. */
object IncomingRideNotification {
    private const val CHANNEL = "incoming_ride"
    private const val ID = 1001
    const val ACTION_ANSWER = "com.ridetalk.ANSWER"
    const val ACTION_DECLINE = "com.ridetalk.DECLINE"

    fun show(context: Context, partnerName: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Incoming ride", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null) // the Ringer plays the sound
            },
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), flags)
        fun action(a: String, req: Int) = PendingIntent.getBroadcast(
            context, req, Intent(context, RideActionReceiver::class.java).setAction(a), flags,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Ride with $partnerName")
            .setContentText("Tap your helmet button to answer")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setFullScreenIntent(open, true)
            .addAction(0, "Decline", action(ACTION_DECLINE, 2))
            .addAction(0, "Answer", action(ACTION_ANSWER, 1))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID, n)
        } catch (_: SecurityException) {
            // notification permission not granted: the helmet still rings
        }
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(ID)
    }
}

class RideActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = RideConnectionService.current ?: return
        when (intent.action) {
            IncomingRideNotification.ACTION_ANSWER -> c.onAnswer()
            IncomingRideNotification.ACTION_DECLINE -> c.onReject()
        }
    }
}
