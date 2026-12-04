package tw.focuslock.app.data

import kotlinx.serialization.Serializable

/** An app the user chose to put behind the time lock. */
@Serializable
data class LimitedApp(
  val packageName: String,
  val enabled: Boolean = true,
  /** Old setting (time up = leave only); now always the case, kept so saved data still loads. */
  val forceExit: Boolean = false,
)

@Serializable
data class AppSettings(
  /** Master switch: when off, nothing is intercepted and the service stops. */
  val masterEnabled: Boolean = true,
  /** Vibrate when one minute is left. */
  val vibrate: Boolean = true,
  /** Temporary pause: nothing is intercepted until this time (epoch ms). 0 = not paused. */
  val pausedUntil: Long = 0L,
  val onboardingDone: Boolean = false,
  /** The quick choices on the "how long?" panel, also offered as extensions. */
  val presets: List<Int> = DEFAULT_PRESETS,
  /** Which choice is selected when the panel opens. */
  val defaultMinutes: Int = DEFAULT_PRESETS.first(),
) {
  /** Presets cleaned up for display: valid, distinct, sorted, never empty. */
  val quickChoices: List<Int>
    get() = presets.filter { it in 1..MAX_LIMIT_MINUTES }.distinct().sorted().ifEmpty { DEFAULT_PRESETS }

  /** The default choice, guaranteed to be one of [quickChoices]. */
  val defaultChoice: Int
    get() = defaultMinutes.takeIf { it in quickChoices } ?: quickChoices.first()
}

val DEFAULT_PRESETS = listOf(5, 10, 20)

@Serializable
data class Config(
  val apps: List<LimitedApp> = emptyList(),
  val settings: AppSettings = AppSettings(),
) {
  fun app(packageName: String): LimitedApp? = apps.firstOrNull { it.packageName == packageName }

  fun isPaused(now: Long): Boolean = now < settings.pausedUntil

  /** True when the monitor has anything to do. */
  val needsMonitor: Boolean
    get() = settings.masterEnabled && apps.any { it.enabled }
}

/** One finished time-lock session: from choosing a duration until leaving the app. */
@Serializable
data class SessionRecord(
  val packageName: String,
  val startedAt: Long,
  val endedAt: Long,
  /** Total minutes granted, including extensions. */
  val limitMinutes: Int,
  /** First duration the user picked. */
  val firstLimitMinutes: Int,
  val usedMs: Long,
  /** Extensions used. Always 0 now that time up means leave; kept for older records. */
  val extendCount: Int = 0,
)

const val MAX_LIMIT_MINUTES = 360
