package tw.focuslock.app.ui

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.focuslock.app.FocusLockApp
import tw.focuslock.app.data.Config
import tw.focuslock.app.data.SessionRecord
import tw.focuslock.app.data.UsageHistory
import tw.focuslock.app.monitor.MonitorService
import tw.focuslock.app.util.PermissionState
import tw.focuslock.app.util.Permissions

/** Activity-scoped state shared by every screen. All slow work runs off the main thread. */
class MainViewModel(private val app: FocusLockApp) : ViewModel() {
  private val store = app.store

  val loaded: StateFlow<Boolean> = store.loaded
  val config: StateFlow<Config> = store.config
  val sessions: StateFlow<List<SessionRecord>> = store.sessions
  val serviceRunning: StateFlow<Boolean> = MonitorService.running

  private val _history = MutableStateFlow(UsageHistory.EMPTY)
  val history: StateFlow<UsageHistory> = _history.asStateFlow()

  private val _permissions = MutableStateFlow(PermissionState())
  val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

  private var refreshJob: Job? = null
  private var lastHistoryAt = 0L
  private var lastHistoryApps: Set<String> = emptySet()

  init {
    // A changed list needs fresh numbers right away.
    viewModelScope.launch {
      store.awaitLoaded()
      store.config.map { c -> c.apps.mapTo(HashSet()) { it.packageName } }
        .distinctUntilChanged()
        .drop(1)
        .collect { refresh(force = true) }
    }
  }

  /** Called on every resume: re-check permissions, re-read usage at most every 15 s. */
  fun refresh(force: Boolean = false) {
    if (refreshJob?.isActive == true && !force) return
    refreshJob = viewModelScope.launch {
      store.awaitLoaded()
      val permissions = withContext(Dispatchers.Default) { Permissions.state(app) }
      _permissions.value = permissions
      MonitorService.sync(app)
      val apps = store.config.value.apps.mapTo(HashSet()) { it.packageName }
      val now = SystemClock.elapsedRealtime()
      if (!permissions.usageAccess) return@launch
      if (!force && apps == lastHistoryApps && now - lastHistoryAt < HISTORY_TTL_MS) return@launch
      _history.value = app.usage.history(apps, HISTORY_DAYS)
      lastHistoryApps = apps
      lastHistoryAt = now
    }
  }

  fun setMasterEnabled(enabled: Boolean) {
    store.updateSettings { it.copy(masterEnabled = enabled) }
    MonitorService.sync(app)
  }

  fun setAppEnabled(packageName: String, enabled: Boolean) {
    store.updateApp(packageName) { it.copy(enabled = enabled) }
    MonitorService.sync(app)
  }

  fun addApps(packageNames: Collection<String>) {
    store.addApps(packageNames)
    MonitorService.sync(app)
  }

  fun removeApp(packageName: String) {
    store.removeApp(packageName)
    MonitorService.sync(app)
  }

  /** Pause every limit until [until] (epoch ms), e.g. during work. */
  fun pauseUntil(until: Long) = store.updateSettings { it.copy(pausedUntil = until) }

  fun resume() = store.updateSettings { it.copy(pausedUntil = 0L) }

  fun setVibrate(enabled: Boolean) = store.updateSettings { it.copy(vibrate = enabled) }

  fun setPresets(presets: List<Int>, defaultMinutes: Int) =
    store.updateSettings { it.copy(presets = presets.sorted(), defaultMinutes = defaultMinutes) }

  fun finishOnboarding() {
    store.updateSettings { it.copy(onboardingDone = true) }
    MonitorService.sync(app)
  }

  companion object {
    /** Today + this week + last week always fit in 14 days. */
    const val HISTORY_DAYS = 14
    private const val HISTORY_TTL_MS = 15_000L
  }
}
