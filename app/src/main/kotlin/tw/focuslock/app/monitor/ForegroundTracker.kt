package tw.focuslock.app.monitor

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import tw.focuslock.app.data.UsageStatsRepository.Companion.EVENT_KEYGUARD_SHOWN
import tw.focuslock.app.data.UsageStatsRepository.Companion.EVENT_PAUSED
import tw.focuslock.app.data.UsageStatsRepository.Companion.EVENT_RESUMED
import tw.focuslock.app.data.UsageStatsRepository.Companion.EVENT_SCREEN_OFF

/**
 * Finds the app in front with incremental `queryEvents` calls.
 *
 * Each poll reads only the events since the previous poll (normally a second's worth), so a
 * poll costs one small binder call instead of scanning usage history. The original app instead
 * asked for the whole recent history every 500 ms, also with the screen off.
 *
 * Not thread-safe: call from one coroutine at a time.
 */
class ForegroundTracker(private val usm: UsageStatsManager) {
  private var lastTs = 0L
  private val keysAtLastTs = HashSet<String>()
  private val event = UsageEvents.Event()

  /** Package of the resumed activity, or null when unknown (e.g. right after unlocking). */
  var foreground: String? = null
    private set

  fun poll(now: Long): String? {
    val from = if (lastTs == 0L) now - INITIAL_LOOKBACK_MS else lastTs
    val events = try {
      usm.queryEvents(from, now + 1)
    } catch (_: SecurityException) {
      foreground = null
      return null
    } ?: return foreground
    while (events.hasNextEvent()) {
      events.getNextEvent(event)
      val t = event.timeStamp
      val type = event.eventType
      if (type != EVENT_RESUMED && type != EVENT_PAUSED && type != EVENT_SCREEN_OFF && type != EVENT_KEYGUARD_SHOWN) continue
      // Skip events already applied in the previous poll (same millisecond boundary).
      val key = "$type|${event.packageName}|${event.className}"
      if (t < lastTs || (t == lastTs && key in keysAtLastTs)) continue
      if (t > lastTs) {
        lastTs = t
        keysAtLastTs.clear()
      }
      keysAtLastTs += key
      when (type) {
        EVENT_RESUMED -> foreground = event.packageName
        EVENT_PAUSED -> if (event.packageName == foreground) foreground = null
        else -> foreground = null
      }
    }
    if (lastTs == 0L) lastTs = from
    return foreground
  }

  private companion object {
    const val INITIAL_LOOKBACK_MS = 15 * 60_000L
  }
}
