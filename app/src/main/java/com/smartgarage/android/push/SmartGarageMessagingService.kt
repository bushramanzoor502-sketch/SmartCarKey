package com.smartgarage.android.push

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.smartgarage.android.MainActivity
import com.smartgarage.android.R
import com.smartgarage.android.SmartGarageApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

private const val CHANNEL = "vehicle_updates"

fun createNotificationChannel(context: Context) =
    NotificationManagerCompat.from(context).createNotificationChannel(
        NotificationChannel(CHANNEL, "Vehicle updates", NotificationManager.IMPORTANCE_DEFAULT),
    )

/** Pushes say only that a car changed. The open app reads the new state itself; otherwise a notification appears. */
class SmartGarageMessagingService : FirebaseMessagingService() {

    private val container get() = (application as SmartGarageApp).container

    override fun onNewToken(token: String) = container.registerPush()

    // Runs on a background thread that may be busy for some seconds, so waiting for the stored settings is fine.
    override fun onMessageReceived(message: RemoteMessage) {
        val id = message.data["vehicleId"] ?: return
        if (message.data["type"] != "vehicle_state" || container.accounts.account.value == null) return
        container.repository.notifyChanged(id)
        if (!inForeground() && runBlocking { container.localStore.state.first() }.vehicleAlerts) notifyUser(id)
    }

    private fun inForeground(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    /** One notification per car, updated in place. */
    private fun notifyUser(vehicleId: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Your car has an update").setContentText("Open SmartGarage to see its latest status.")
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build()
        NotificationManagerCompat.from(this).notify(vehicleId.hashCode(), n)
    }
}
