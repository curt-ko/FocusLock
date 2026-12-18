package tw.focuslock.app.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Snapshot of everything the app needs, shown on the onboarding and status screens. */
data class PermissionState(
  val usageAccess: Boolean = false,
  val overlay: Boolean = false,
  val notifications: Boolean = false,
  val batteryUnrestricted: Boolean = false,
  /** Android 16+: the countdown may show as a Live Update (status bar chip, One UI Now Bar). */
  val liveUpdates: Boolean = true,
) {
  val requiredGranted: Boolean get() = usageAccess && overlay
}

object Permissions {

  fun state(context: Context) = PermissionState(
    usageAccess = hasUsageAccess(context),
    overlay = canDrawOverlays(context),
    notifications = hasNotifications(context),
    batteryUnrestricted = isIgnoringBatteryOptimizations(context),
    liveUpdates = canPostLiveUpdates(context),
  )

  fun hasUsageAccess(context: Context): Boolean {
    val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
    @Suppress("DEPRECATION") // Still the documented way to read this app-op on API 29-36.
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    } else {
      @Suppress("DEPRECATION")
      appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    }
    return if (mode == AppOpsManager.MODE_DEFAULT) {
      context.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
    } else {
      mode == AppOpsManager.MODE_ALLOWED
    }
  }

  fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

  fun hasNotifications(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

  /** Live Updates exist from Android 16; the user can turn them off per app (One UI: 即時通知). */
  val supportsLiveUpdates: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

  fun canPostLiveUpdates(context: Context): Boolean =
    !supportsLiveUpdates || context.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications() != false

  fun isIgnoringBatteryOptimizations(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

  // --- Intents to the right settings pages ------------------------------------------------

  fun usageAccessIntent(context: Context): Intent {
    // Android 10+ can open our own entry directly; One UI supports it.
    val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    return if (direct.resolveActivity(context.packageManager) != null) direct else Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
  }

  fun overlayIntent(context: Context) =
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", context.packageName, null))

  /** The system "Allow / Deny" dialog for battery optimization, for this app only. */
  @SuppressLint("BatteryLife") // Core function: the lock must survive One UI's app sleeping.
  fun batteryExemptionIntent(context: Context) =
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", context.packageName, null))

  fun appDetailsIntent(context: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

  /** One UI's battery page (with "Background usage limits"), else the generic one. */
  fun batterySettingsIntents(): List<Intent> = listOf(
    Intent().setComponent(
      ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
    ),
    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
    Intent(Settings.ACTION_SETTINGS),
  )

  fun appNotificationSettingsIntent(context: Context) =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

  /** The system page with this app's Live Update switch, else its notification settings. */
  fun liveUpdateIntents(context: Context): List<Intent> = buildList {
    if (supportsLiveUpdates) {
      add(Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
    add(appNotificationSettingsIntent(context))
  }

  /** Starts the first intent that resolves. */
  fun launchFirst(context: Context, intents: List<Intent>) {
    for (intent in intents) {
      try {
        context.startActivity(intent)
        return
      } catch (_: ActivityNotFoundException) {
      } catch (_: SecurityException) {
      }
    }
  }
}
