package tw.focuslock.app.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tw.focuslock.app.app

/** Restarts the monitor after a reboot or an app update. Both broadcasts allow an FGS start. */
class BootReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
    if (!context.app.isMainProfile) return
    val pending = goAsync()
    val app = context.app
    app.scope.launch {
      try {
        withTimeoutOrNull(5_000) { app.store.awaitLoaded() }
        MonitorService.sync(app)
      } finally {
        pending.finish()
      }
    }
  }
}
