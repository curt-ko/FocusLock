package tw.focuslock.app.monitor

import tw.focuslock.app.data.Config
import tw.focuslock.app.data.SessionRecord

/** What the overlay should show. */
sealed interface OverlayRequest {
  val packageName: String

  /** "How long this time?" — shown when a limited app is opened. */
  data class AskDuration(override val packageName: String) : OverlayRequest

  /** "Time is up" — the only way on is to leave; no extensions. */
  data class TimeUp(override val packageName: String, val usedMs: Long) : OverlayRequest
}

/** Side effects the service carries out after each engine call. */
sealed interface Effect {
  data class ShowOverlay(val request: OverlayRequest) : Effect
  /**
   * Remove the panel. [leaving] = the user is on the way out of the app (home, back, another
   * app): the system is about to animate the app away, so the blur should stay until it's gone.
   */
  data class HideOverlay(val leaving: Boolean = false) : Effect
  data class OneMinuteLeft(val packageName: String) : Effect
  data class SessionEnded(val record: SessionRecord) : Effect
  data object GoHome : Effect
}

/** For the ongoing notification: which app is counting down, and until when. */
data class Countdown(val packageName: String, val endsAt: Long, val minutes: Int = 0)

/**
 * The time-lock rules, free of Android APIs so they can be unit tested.
 *
 * - Opening a limited app asks for a duration. Nothing is counted until one is chosen.
 * - Time is counted only while the app is in front.
 * - Going to the home screen ends the session. Switching to another app pauses it; coming
 *   back within [pauseGraceMs] continues it, later starts a new one.
 * - One minute before the end: [Effect.OneMinuteLeft]. At the end: [OverlayRequest.TimeUp].
 */
class SessionEngine(private val pauseGraceMs: Long = 3 * 60_000L) {

  private enum class Phase { AwaitingChoice, Running, Paused, Expired }

  private class Session(val packageName: String) {
    var phase = Phase.AwaitingChoice
    var startedAt = 0L
    var limitMs = 0L
    var firstLimitMinutes = 0
    var usedMs = 0L
    var lastTickAt = 0L
    var pausedAt = 0L
    var warned = false
  }

  private val sessions = HashMap<String, Session>()
  private var overlay: OverlayRequest? = null

  // After "leave", the app stays in front for a moment until the launcher appears:
  // don't ask again during that time.
  private var leavingPackage: String? = null
  private var leavingUntil = 0L

  val currentOverlay: OverlayRequest? get() = overlay

  /**
   * Called a few times a second while the screen is on.
   * [foreground] is the app in front (null when unknown), [isHome] whether it is the launcher.
   */
  fun onTick(foreground: String?, isHome: Boolean, config: Config, now: Long): List<Effect> {
    val effects = ArrayList<Effect>(2)
    val active = config.settings.masterEnabled && !config.isPaused(now)

    // Apps that are no longer limited lose their session silently.
    val iterator = sessions.values.iterator()
    while (iterator.hasNext()) {
      val s = iterator.next()
      val app = config.app(s.packageName)
      if (!active || app == null || !app.enabled) iterator.remove()
    }

    // Everything not in front: pause, or end.
    val ended = ArrayList<Session>()
    for (s in sessions.values) {
      if (s.packageName == foreground) continue
      when (s.phase) {
        Phase.AwaitingChoice -> ended += s
        Phase.Running -> {
          s.usedMs += (now - s.lastTickAt).coerceAtLeast(0)
          s.phase = Phase.Paused
          s.pausedAt = now
          if (isHome) ended += s
        }
        Phase.Paused, Phase.Expired -> {
          if (s.phase == Phase.Expired && s.pausedAt == 0L) s.pausedAt = now
          if (isHome || now - s.pausedAt > pauseGraceMs) ended += s
        }
      }
    }
    ended.forEach { end(it, now, effects) }

    overlay?.let { shown ->
      if (shown.packageName != foreground || sessions[shown.packageName] == null) {
        overlay = null
        effects += Effect.HideOverlay(leaving = shown.packageName != foreground)
      }
    }

    if (!active || foreground == null) return effects
    if (foreground == leavingPackage && now < leavingUntil) return effects
    leavingPackage = null
    val app = config.app(foreground) ?: return effects
    if (!app.enabled) return effects

    val s = sessions.getOrPut(foreground) { Session(foreground) }
    when (s.phase) {
      Phase.AwaitingChoice -> show(OverlayRequest.AskDuration(foreground), effects)
      Phase.Paused -> {
        s.phase = Phase.Running
        s.lastTickAt = now
        s.pausedAt = 0L
      }
      Phase.Running -> {
        s.usedMs += (now - s.lastTickAt).coerceAtLeast(0)
        s.lastTickAt = now
      }
      Phase.Expired -> {
        s.pausedAt = 0L
        show(OverlayRequest.TimeUp(foreground, s.usedMs), effects)
      }
    }
    if (s.phase == Phase.Running) {
      val remaining = s.limitMs - s.usedMs
      if (remaining <= 0) {
        s.phase = Phase.Expired
        show(OverlayRequest.TimeUp(foreground, s.usedMs), effects)
      } else if (remaining <= ONE_MINUTE && !s.warned && s.limitMs > ONE_MINUTE) {
        s.warned = true
        effects += Effect.OneMinuteLeft(foreground)
      }
    }
    return effects
  }

  /** The user picked how long to use the app. */
  fun onDurationChosen(packageName: String, minutes: Int, now: Long): List<Effect> {
    val s = sessions[packageName] ?: return emptyList()
    if (s.phase != Phase.AwaitingChoice) return emptyList()
    s.phase = Phase.Running
    s.startedAt = now
    s.lastTickAt = now
    s.limitMs = minutes * ONE_MINUTE
    s.firstLimitMinutes = minutes
    return hide()
  }

  /** The user tapped "leave": end the session and go to the home screen. */
  fun onLeave(packageName: String, now: Long): List<Effect> {
    val effects = ArrayList<Effect>(3)
    sessions[packageName]?.let { s ->
      if (s.phase == Phase.Running) s.usedMs += (now - s.lastTickAt).coerceAtLeast(0)
      end(s, now, effects)
    }
    leavingPackage = packageName
    leavingUntil = now + LEAVE_SUPPRESS_MS
    effects += Effect.GoHome
    effects += hide(leaving = true)
    return effects
  }

  /** Screen turned off: stop counting, forget unanswered prompts. */
  fun onScreenOff(now: Long): List<Effect> {
    val effects = ArrayList<Effect>(1)
    val iterator = sessions.values.iterator()
    while (iterator.hasNext()) {
      val s = iterator.next()
      when (s.phase) {
        Phase.AwaitingChoice -> iterator.remove()
        Phase.Running -> {
          s.usedMs += (now - s.lastTickAt).coerceAtLeast(0)
          s.phase = Phase.Paused
          s.pausedAt = now
        }
        Phase.Expired -> if (s.pausedAt == 0L) s.pausedAt = now
        Phase.Paused -> Unit
      }
    }
    if (overlay != null) effects += hide()
    return effects
  }

  /** The running session in front, for the notification's countdown. */
  fun countdown(foreground: String?, now: Long): Countdown? {
    val s = sessions[foreground ?: return null] ?: return null
    if (s.phase != Phase.Running) return null
    return Countdown(s.packageName, now + (s.limitMs - s.usedMs).coerceAtLeast(0), s.firstLimitMinutes)
  }

  /** True while any session is running or waiting for an answer. */
  val isBusy: Boolean get() = sessions.isNotEmpty()

  private fun show(request: OverlayRequest, effects: MutableList<Effect>) {
    if (overlay == request) return
    overlay = request
    effects += Effect.ShowOverlay(request)
  }

  private fun hide(leaving: Boolean = false): List<Effect> {
    if (overlay == null) return emptyList()
    overlay = null
    return listOf(Effect.HideOverlay(leaving))
  }

  private fun end(s: Session, now: Long, effects: MutableList<Effect>) {
    sessions.remove(s.packageName)
    if (s.phase == Phase.AwaitingChoice) return
    val endedAt = if (s.phase == Phase.Running) now else s.pausedAt.takeIf { it > 0 } ?: now
    effects += Effect.SessionEnded(
      SessionRecord(
        packageName = s.packageName,
        startedAt = s.startedAt,
        endedAt = endedAt,
        limitMinutes = (s.limitMs / ONE_MINUTE).toInt(),
        firstLimitMinutes = s.firstLimitMinutes,
        usedMs = s.usedMs,
        extendCount = 0,
      ),
    )
  }

  private companion object {
    const val ONE_MINUTE = 60_000L
    const val LEAVE_SUPPRESS_MS = 3_000L
  }
}
