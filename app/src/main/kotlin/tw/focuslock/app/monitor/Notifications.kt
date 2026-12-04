package tw.focuslock.app.monitor

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import tw.focuslock.app.R

object Notifications {
  const val CHANNEL_MONITOR = "monitor"

  fun manager(context: Context): NotificationManager = context.getSystemService(NotificationManager::class.java)

  fun createChannels(context: Context) {
    val channel = NotificationChannel(
      CHANNEL_MONITOR,
      context.getString(R.string.notif_channel_monitor),
      // Low: shown in the shade without sound, vibration or a status-bar pop-up.
      NotificationManager.IMPORTANCE_LOW,
    ).apply {
      description = context.getString(R.string.notif_channel_monitor_desc)
      setShowBadge(false)
    }
    manager(context).createNotificationChannel(channel)
  }
}
