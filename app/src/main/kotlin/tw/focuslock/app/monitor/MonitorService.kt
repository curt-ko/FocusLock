package tw.focuslock.app.monitor

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.PendingIntent
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tw.focuslock.app.MainActivity
import tw.focuslock.app.R
import tw.focuslock.app.FocusLockApp
import tw.focuslock.app.app
import tw.focuslock.app.overlay.OverlayActions
import tw.focuslock.app.overlay.OverlayController
import tw.focuslock.app.util.AppLanguage
import tw.focuslock.app.util.Permissions
import tw.focuslock.app.util.formatDuration

/**
 * Foreground service that enforces the time locks.
 *
 * Battery behaviour:
 * - Polls only while the screen is on and interactive: every 0.3 s in other apps, 0.1 s while
 *   the panel is up, and on the home screen every 0.04 s for the first [HOME_FAST_WINDOW_MS]
 *   (limited apps are opened from there) and every 0.08 s after that. With the screen off there
 *   are no wake-ups at all: the loop is stopped and restarted by SCREEN_ON / USER_PRESENT.
 * - Each poll reads only new usage events (see [ForegroundTracker]); the session rules run in
 *   memory ([SessionEngine]). No disk I/O except when a session ends.
 * - The countdown notification is rebuilt once a second only while an app is being timed and
 *   the screen is on; its intents are created once and reused.
 * - Stops itself when there is nothing to enforce (master switch off or no enabled apps).
 */
class MonitorService : LifecycleService(), OverlayActions {

  private val app: FocusLockApp get() = application as FocusLockApp
  private lateinit var tracker: ForegroundTracker
  private lateinit var overlay: OverlayController
  private val engine = SessionEngine()
  private var loop: Job? = null
  private var homePackages: Set<String> = emptySet()
  /** When the user arrived on the home screen (elapsed realtime), for the fast-poll window. */
  private var homeSince = 0L
  private var homeCheckedAt = 0L
  private var foreground: String? = null
  private var shownCountdown: Countdown? = null
  /** App name of the shown countdown, kept for the once-a-second title refresh. */
  private var countdownLabel: String? = null
  private var countdownLoaded = false
  private var shownSeconds = -1L
  private var shownPausedUntil = 0L
  private var notificationShown = false
  /** The user swiped the status notification away: not posted again until the service restarts. */
  private var statusDismissed = false
  /** The app whose countdown the user swiped away: not reposted for that session. */
  private var dismissedCountdown: String? = null
  /** Wakes the poll loop early, e.g. when the overlay loses focus because the user left. */
  private val wake = Channel<Unit>(Channel.CONFLATED)

  private val screenReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      when (intent.action) {
        Intent.ACTION_SCREEN_OFF -> {
          stopLoop()
          apply(engine.onScreenOff(System.currentTimeMillis()))
          updateNotification()
        }
        Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> startLoopIfNeeded()
      }
    }
  }

  override fun attachBaseContext(base: Context) {
    super.attachBaseContext(AppLanguage.wrap(base))
  }

  /** The app language changed (Android 13+): rename the channel and redraw the notifications. */
  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    Notifications.createChannels(this)
    updateNotification(force = true)
  }

  override fun onCreate() {
    super.onCreate()
    tracker = ForegroundTracker(getSystemService(UsageStatsManager::class.java))
    overlay = OverlayController(this, this)
    val filter = IntentFilter().apply {
      addAction(Intent.ACTION_SCREEN_OFF)
      addAction(Intent.ACTION_SCREEN_ON)
      addAction(Intent.ACTION_USER_PRESENT)
    }
    ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    _running.value = true

    lifecycleScope.launch {
      app.store.awaitLoaded()
      // React to the list / switches changing while the service runs.
      app.store.config
        .map { it.needsMonitor to it.settings.pausedUntil }
        .distinctUntilChanged()
        .collect { (needed, _) ->
          if (!needed) {
            stopSelf()
          } else {
            // Paused or resumed: restart the loop so it sleeps / wakes at the right time.
            stopLoop()
            startLoopIfNeeded()
            updateNotification(force = true)
          }
        }
    }
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    super.onStartCommand(intent, flags, startId)
    if (!app.isMainProfile) {
      stopSelf()
      return START_NOT_STICKY
    }
    when (intent?.action) {
      ACTION_PAUSE_HOUR -> app.store.updateSettings { it.copy(pausedUntil = System.currentTimeMillis() + 60 * 60_000L) }
      ACTION_RESUME -> app.store.updateSettings { it.copy(pausedUntil = 0L) }
      ACTION_STATUS_DISMISSED -> statusDismissed = true
      ACTION_COUNTDOWN_DISMISSED -> dismissedCountdown = shownCountdown?.packageName
    }
    if (!notificationShown && !goForeground()) {
      stopSelf()
      return START_NOT_STICKY
    }
    startLoopIfNeeded()
    // If One UI kills the process anyway, ask to be restarted.
    return START_STICKY
  }

  override fun onDestroy() {
    stopLoop()
    overlay.release()
    unregisterReceiver(screenReceiver)
    _running.value = false
    Notifications.manager(this).cancel(COUNTDOWN_ID)
    super.onDestroy()
  }

  private fun goForeground(): Boolean = try {
    val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
    } else {
      0
    }
    ServiceCompat.startForeground(this, NOTIFICATION_ID, buildStatusNotification(), type)
    notificationShown = true
    true
  } catch (e: Exception) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
      false
    } else if (e is SecurityException) {
      false
    } else {
      throw e
    }
  }

  // --- Poll loop -------------------------------------------------------------------------

  private fun startLoopIfNeeded() {
    if (loop?.isActive == true) return
    if (!getSystemService(PowerManager::class.java).isInteractive) return
    if (!Permissions.hasUsageAccess(this)) return
    loop = lifecycleScope.launch {
      app.store.awaitLoaded()
      while (isActive) {
        val config = app.store.config.value
        val now = System.currentTimeMillis()
        if (config.isPaused(now)) {
          // Paused: drop any prompt, then sleep until the pause ends. No polling meanwhile.
          apply(engine.onTick(null, false, config, now))
          updateNotification()
          delay(config.settings.pausedUntil - now)
          continue
        }
        val started = SystemClock.elapsedRealtime()
        tick()
        // Each poll reads only new events (one small binder call), so polling often stays cheap.
        // Poll faster while the panel is up (so it goes the moment the user leaves) and on the
        // home screen (where limited apps are opened from), so the panel covers a just-opened
        // app before its launch animation shows it clearly.
        val onHome = foreground == null || foreground in homePackages
        if (!onHome) homeSince = 0L else if (homeSince == 0L) homeSince = started
        val interval = when {
          overlay.isShowing -> POLL_INTERVAL_FAST_MS
          // Most apps are opened soon after arriving home; a phone left on the home screen
          // doesn't need 25 checks a second.
          onHome && started - homeSince < HOME_FAST_WINDOW_MS -> POLL_INTERVAL_HOME_MS
          onHome -> POLL_INTERVAL_HOME_IDLE_MS
          else -> POLL_INTERVAL_MS
        }
        val wait = (interval - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(MIN_GAP_MS)
        withTimeoutOrNull(wait) { wake.receive() }
      }
    }
  }

  private fun stopLoop() {
    loop?.cancel()
    loop = null
  }

  private suspend fun tick() {
    val now = System.currentTimeMillis()
    val config = app.store.config.value
    if (!config.needsMonitor) return
    val fg = withContext(Dispatchers.Default) {
      if (now - homeCheckedAt > HOME_REFRESH_MS) {
        homePackages = app.catalog.homePackages()
        homeCheckedAt = now
      }
      tracker.poll(now)
    }
    foreground = fg
    // Our own screens are never limited.
    val effective = fg?.takeIf { it != packageName }
    apply(engine.onTick(effective, fg != null && fg in homePackages, config, now))
    updateNotification()
  }

  private fun apply(effects: List<Effect>) {
    for (effect in effects) {
      when (effect) {
        is Effect.ShowOverlay -> overlay.show(effect.request)
        is Effect.HideOverlay -> overlay.hide(leaving = effect.leaving)
        is Effect.OneMinuteLeft -> warnOneMinute(effect.packageName)
        is Effect.SessionEnded -> app.store.addSession(effect.record)
        Effect.GoHome -> goHome()
      }
    }
  }

  // --- OverlayActions (main thread) --------------------------------------------------------

  override fun onChoose(packageName: String, minutes: Int) {
    apply(engine.onDurationChosen(packageName, minutes, System.currentTimeMillis()))
    updateNotification()
  }

  override fun onFocusLost() {
    wake.trySend(Unit)
  }

  override fun onLeave(packageName: String) {
    apply(engine.onLeave(packageName, System.currentTimeMillis()))
    updateNotification()
  }

  private fun goHome() {
    val home = Intent(Intent.ACTION_MAIN)
      .addCategory(Intent.CATEGORY_HOME)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
      // Allowed from the background because our overlay window is visible at this moment.
      startActivity(home)
    } catch (_: RuntimeException) {
      // Nothing sensible to do: the overlay stays hidden, the next tick re-evaluates.
    }
  }

  private fun warnOneMinute(packageName: String) {
    if (app.store.config.value.settings.vibrate) vibrate()
    lifecycleScope.launch {
      val label = app.catalog.label(packageName) ?: packageName
      Toast.makeText(this@MonitorService, getString(R.string.overlay_one_minute, label), Toast.LENGTH_LONG).show()
    }
  }

  private fun vibrate() {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
      @Suppress("DEPRECATION")
      getSystemService(Vibrator::class.java)
    } ?: return
    if (!vibrator.hasVibrator()) return
    vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 180, 120, 180), -1))
  }

  // --- Notification ----------------------------------------------------------------------

  /**
   * Two notifications: the service's own one (ID 1: running or paused) and, while an app is
   * being timed, a separate Live Update with its countdown (ID 2) that can come and go.
   * Each one, once swiped away, stays away: the status one until the service starts over,
   * a countdown until that session ends (the next session gets a fresh one).
   */
  private fun updateNotification(force: Boolean = false) {
    if (!notificationShown) return
    val now = System.currentTimeMillis()
    val pausedUntil = app.store.config.value.settings.pausedUntil.takeIf { it > now } ?: 0L
    val countdown = if (pausedUntil > 0) null else engine.countdown(foreground?.takeIf { it != packageName }, now)
    val manager = Notifications.manager(this)

    if (!statusDismissed && (force || pausedUntil != shownPausedUntil)) {
      manager.notify(NOTIFICATION_ID, buildStatusNotification(pausedUntil))
    }
    shownPausedUntil = pausedUntil

    if (countdown?.packageName != dismissedCountdown) dismissedCountdown = null
    val previous = shownCountdown
    val target = countdown?.takeIf { it.packageName != dismissedCountdown }
    val changed = force ||
      previous?.packageName != target?.packageName ||
      (previous != null && target != null && kotlin.math.abs(previous.endsAt - target.endsAt) > 2_000)
    if (!changed) {
      // The remaining time is the title text, so it is redrawn once per second.
      val shown = shownCountdown ?: return
      if (countdownLoaded && secondsLeft(shown, now) != shownSeconds) postCountdown(shown, now)
      return
    }
    shownCountdown = target
    countdownLoaded = false
    if (target == null) {
      manager.cancel(COUNTDOWN_ID)
      return
    }
    lifecycleScope.launch {
      val label = app.catalog.label(target.packageName)
      // Still the countdown to show after loading the name?
      if (shownCountdown != target) return@launch
      countdownLabel = label
      countdownLoaded = true
      postCountdown(target, System.currentTimeMillis())
    }
  }

  private fun secondsLeft(countdown: Countdown, now: Long): Long =
    ((countdown.endsAt - now + 999) / 1000).coerceAtLeast(0)

  private fun postCountdown(countdown: Countdown, now: Long) {
    val seconds = secondsLeft(countdown, now)
    shownSeconds = seconds
    Notifications.manager(this).notify(
      COUNTDOWN_ID,
      buildCountdownNotification(countdown, seconds, countdownLabel),
    )
  }

  // Each PendingIntent lookup is a call into the system; the countdown is rebuilt every second,
  // so they are made once.
  private val serviceIntents = HashMap<String, PendingIntent>()

  private fun serviceIntent(action: String) = serviceIntents.getOrPut(action) {
    PendingIntent.getService(
      this,
      action.hashCode(),
      Intent(this, MonitorService::class.java).setAction(action),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
  }

  private val openApp: PendingIntent by lazy {
    PendingIntent.getActivity(
      this,
      0,
      Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
  }

  private fun baseBuilder(): NotificationCompat.Builder {
    return NotificationCompat.Builder(this, Notifications.CHANNEL_MONITOR)
      .setSmallIcon(R.drawable.ic_glyph)
      .setContentIntent(openApp)
      .setOngoing(true)
      .setSilent(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      // Never buzz or pop up again for a refreshed notification.
      .setOnlyAlertOnce(true)
  }

  /** The service's own notification: running, or paused until a time. */
  private fun buildStatusNotification(pausedUntil: Long = 0L): Notification {
    val builder = baseBuilder()
      .setCategory(NotificationCompat.CATEGORY_SERVICE)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .setDeleteIntent(serviceIntent(ACTION_STATUS_DISMISSED))
      .setShowWhen(false)
    if (pausedUntil > 0) {
      val time = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(pausedUntil))
      return builder
        .setContentTitle(getString(R.string.notif_paused_title))
        .setContentText(getString(R.string.notif_paused_text, time))
        .addAction(0, getString(R.string.notif_action_resume), serviceIntent(ACTION_RESUME))
        .build()
    }
    return builder
      .setContentTitle(getString(R.string.notif_running_title))
      .addAction(0, getString(R.string.notif_action_pause), serviceIntent(ACTION_PAUSE_HOUR))
      .build()
  }

  /**
   * Android 16 Live Update: the countdown shows in the status bar chip and, on One UI, in the
   * Now Bar. Laid out like One UI's own timer: the remaining time is the top line (the title,
   * redrawn every second; One UI ignores text size spans, so the title style is what makes it
   * stand out) and one line under it says "本次你預計使用「App」5 分鐘". No buttons and no
   * app icon on the right, so the line has room. No system chronometer either: One UI would
   * draw it beside the title as a second clock; the status bar chip gets the time as text.
   * One UI 9 adds its own bell button to every Live Update card; an app can't remove it
   * (FLAG_NO_CLEAR was tried) short of not asking for promotion.
   */
  private fun buildCountdownNotification(
    countdown: Countdown,
    secondsLeft: Long,
    label: String?,
  ): Notification {
    val name = label ?: countdown.packageName
    val plan = getString(R.string.notif_session_plan, name, resources.formatDuration(countdown.minutes * 60_000L))
    val h = secondsLeft / 3600
    val m = secondsLeft % 3600 / 60
    val sec = secondsLeft % 60
    val time = if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    return baseBuilder()
      .setCategory(NotificationCompat.CATEGORY_PROGRESS)
      .setDeleteIntent(serviceIntent(ACTION_COUNTDOWN_DISMISSED))
      .setContentTitle(time)
      .setContentText(plan)
      .setShowWhen(false)
      .setShortCriticalText(time)
      .setRequestPromotedOngoing(true)
      .build()
  }

  companion object {
    private const val NOTIFICATION_ID = 1
    private const val ACTION_PAUSE_HOUR = "tw.focuslock.app.action.PAUSE_HOUR"
    private const val ACTION_RESUME = "tw.focuslock.app.action.RESUME"
    private const val COUNTDOWN_ID = 2
    private const val ACTION_STATUS_DISMISSED = "tw.focuslock.app.action.STATUS_DISMISSED"
    private const val ACTION_COUNTDOWN_DISMISSED = "tw.focuslock.app.action.COUNTDOWN_DISMISSED"
    private const val POLL_INTERVAL_MS = 300L
    private const val POLL_INTERVAL_FAST_MS = 100L
    /** On the home screen the next app may be a limited one: notice it within ~2 frames. */
    private const val POLL_INTERVAL_HOME_MS = 40L
    /** Home screen, after [HOME_FAST_WINDOW_MS] without opening anything. */
    private const val POLL_INTERVAL_HOME_IDLE_MS = 80L
    private const val HOME_FAST_WINDOW_MS = 30_000L
    private const val MIN_GAP_MS = 20L
    private const val HOME_REFRESH_MS = 10 * 60_000L

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    /** Starts or stops the service to match the current configuration and permissions. */
    fun sync(context: Context) {
      if (!context.app.isMainProfile) return
      val config = context.app.store.config.value
      val canRun = config.needsMonitor && Permissions.hasUsageAccess(context) && Permissions.canDrawOverlays(context)
      if (canRun) {
        try {
          ContextCompat.startForegroundService(context, Intent(context, MonitorService::class.java))
        } catch (_: IllegalStateException) {
          // Background start not allowed right now (e.g. Android 12+ from background);
          // the next app launch or boot will start it.
        }
      } else if (running.value) {
        context.stopService(Intent(context, MonitorService::class.java))
      }
    }
  }
}
