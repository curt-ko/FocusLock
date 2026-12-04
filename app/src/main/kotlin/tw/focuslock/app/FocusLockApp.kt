package tw.focuslock.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import tw.focuslock.app.data.AppCatalog
import tw.focuslock.app.data.FocusLockStore
import tw.focuslock.app.data.UsageStatsRepository
import tw.focuslock.app.monitor.BootReceiver
import tw.focuslock.app.monitor.Notifications
import tw.focuslock.app.util.AppLanguage

/** Holds the app-wide singletons (manual DI: three objects do not need a framework). */
class FocusLockApp : Application() {
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  val store: FocusLockStore by lazy { FocusLockStore(filesDir, scope) }
  val catalog: AppCatalog by lazy { AppCatalog(this) }
  val usage: UsageStatsRepository by lazy { UsageStatsRepository(this) }

  /**
   * False in a profile of another user, e.g. Samsung Dual Messenger (a clone profile), Secure
   * Folder or a work profile. `adb install` (and some installers) put the app into every
   * profile; a second copy there would show a second icon and run a second monitor, so that
   * copy retires itself. A separate full user (a tablet shared by two people, a guest) is not a
   * profile and gets a working app of its own.
   */
  val isMainProfile: Boolean by lazy {
    val users = getSystemService(UserManager::class.java)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) !users.isProfile else users.isSystemUser
  }

  override fun attachBaseContext(base: Context) {
    super.attachBaseContext(AppLanguage.wrap(base))
  }

  override fun onCreate() {
    super.onCreate()
    if (!isMainProfile) {
      retireFromProfile()
      return
    }
    store // start loading from disk right away, off the main thread
    Notifications.createChannels(this)
  }

  /** Hides the launcher icon and the boot receiver in this profile only (per-user state). */
  private fun retireFromProfile() {
    for (component in listOf(MainActivity::class.java, BootReceiver::class.java)) {
      packageManager.setComponentEnabledSetting(
        ComponentName(this, component),
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
      )
    }
  }
}

val Context.app: FocusLockApp get() = applicationContext as FocusLockApp
