package tw.focuslock.app.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Foreground time and number of opens of one app on one day. */
data class DayUsage(val foregroundMs: Long = 0, val opens: Int = 0)

/**
 * Per-app daily usage for the last [days] days, oldest first; index `days - 1` is today.
 * [dayStarts] holds the start of each day (local time).
 */
class UsageHistory(
  val dayStarts: LongArray,
  private val perApp: Map<String, Array<DayUsage>>,
) {
  val days: Int get() = dayStarts.size

  fun of(packageName: String): Array<DayUsage> = perApp[packageName] ?: Array(days) { DayUsage() }

  fun sum(packageName: String, from: Int, toExclusive: Int): DayUsage {
    val days = of(packageName)
    var ms = 0L
    var opens = 0
    for (i in from.coerceAtLeast(0) until toExclusive.coerceAtMost(days.size)) {
      ms += days[i].foregroundMs
      opens += days[i].opens
    }
    return DayUsage(ms, opens)
  }

  companion object {
    val EMPTY = UsageHistory(LongArray(0), emptyMap())
  }
}

/**
 * Reads usage from [UsageStatsManager].
 *
 * Foreground time is the time between an app's activity being resumed and paused, split at
 * midnight. An "open" is counted when an app comes to the front after a different app or
 * after the screen was off.
 *
 * Past days never change, so the first read covers all the days and later reads only today
 * (from a little before midnight, to know what was already open), reusing the rest.
 */
class UsageStatsRepository(context: Context) {
  private val usm = context.getSystemService(UsageStatsManager::class.java)

  /** The last full read: valid while the first day and the package set stay the same. */
  private class Cached(val firstDay: Long, val packages: Set<String>, val perApp: Map<String, Array<DayUsage>>)
  @Volatile private var cached: Cached? = null

  suspend fun history(packages: Set<String>, days: Int, now: Long = System.currentTimeMillis()): UsageHistory =
    withContext(Dispatchers.Default) {
      val dayStarts = dayStarts(days, now)
      if (packages.isEmpty() || usm == null) return@withContext UsageHistory(dayStarts, emptyMap())
      val today = days - 1
      val previous = cached?.takeIf { it.firstDay == dayStarts[0] && it.packages == packages }
      if (previous != null) {
        val fresh = scan(packages, dayStarts, dayStarts[today] - TODAY_LOOKBACK_MS, dayStarts[today], now)
          ?: return@withContext UsageHistory(dayStarts, previous.perApp)
        val merged = HashMap<String, Array<DayUsage>>()
        for (pkg in packages) {
          val past = previous.perApp[pkg]
          val todayRow = fresh[pkg]
          if (past == null && todayRow == null) continue
          val row = past?.copyOf() ?: Array(days) { DayUsage() }
          row[today] = todayRow?.get(today) ?: DayUsage()
          merged[pkg] = row
        }
        return@withContext UsageHistory(dayStarts, merged)
      }
      val result = scan(packages, dayStarts, dayStarts[0], dayStarts[0], now)
        ?: return@withContext UsageHistory(dayStarts, emptyMap())
      cached = Cached(dayStarts[0], packages, result)
      UsageHistory(dayStarts, result)
    }

  /**
   * One `queryEvents` pass from [queryFrom]; only time and opens from [countFrom] on are
   * counted (earlier events just tell which app was already open). Null without access.
   */
  private fun scan(
    packages: Set<String>,
    dayStarts: LongArray,
    queryFrom: Long,
    countFrom: Long,
    now: Long,
  ): Map<String, Array<DayUsage>>? {
    val days = dayStarts.size
    val result = HashMap<String, Array<DayUsage>>()
    fun bucket(pkg: String) = result.getOrPut(pkg) { Array(days) { DayUsage() } }

    fun addTime(pkg: String, start: Long, end: Long) {
      if (pkg !in packages || end <= start) return
      val buckets = bucket(pkg)
      var s = maxOf(start, countFrom)
      while (s < end) {
        val index = dayIndex(dayStarts, s)
        val dayEnd = if (index + 1 < days) dayStarts[index + 1] else Long.MAX_VALUE
        val e = minOf(end, dayEnd)
        buckets[index] = buckets[index].copy(foregroundMs = buckets[index].foregroundMs + (e - s))
        s = e
      }
    }

    val events = try {
      usm?.queryEvents(queryFrom, now) ?: return null
    } catch (_: SecurityException) {
      return null
    }
    val event = UsageEvents.Event()
    var currentPkg: String? = null
    var currentStart = 0L
    var lastPkg: String? = null
    while (events.hasNextEvent()) {
      events.getNextEvent(event)
      val t = event.timeStamp
      when (event.eventType) {
        EVENT_RESUMED -> {
          val pkg = event.packageName
          if (currentPkg != pkg) {
            currentPkg?.let { addTime(it, currentStart, t) }
            currentPkg = pkg
            currentStart = t
          }
          if (lastPkg != pkg && t >= countFrom && pkg in packages) {
            val buckets = bucket(pkg)
            val index = dayIndex(dayStarts, t)
            buckets[index] = buckets[index].copy(opens = buckets[index].opens + 1)
          }
          lastPkg = pkg
        }
        EVENT_PAUSED -> if (event.packageName == currentPkg) {
          addTime(event.packageName, currentStart, t)
          currentPkg = null
        }
        EVENT_SCREEN_OFF, EVENT_KEYGUARD_SHOWN, EVENT_SHUTDOWN -> {
          currentPkg?.let { addTime(it, currentStart, t) }
          currentPkg = null
          lastPkg = null
        }
      }
    }
    currentPkg?.let { addTime(it, currentStart, now) }
    return result
  }

  companion object {
    /** Today's read starts this long before midnight, to see an app that was already open. */
    private const val TODAY_LOOKBACK_MS = 3 * 60 * 60 * 1000L

    // Numeric values keep these working on API 26-28, where some names differ.
    const val EVENT_RESUMED = 1 // ACTIVITY_RESUMED / MOVE_TO_FOREGROUND
    const val EVENT_PAUSED = 2 // ACTIVITY_PAUSED / MOVE_TO_BACKGROUND
    const val EVENT_SCREEN_OFF = 16 // SCREEN_NON_INTERACTIVE
    const val EVENT_KEYGUARD_SHOWN = 17
    const val EVENT_SHUTDOWN = 26 // DEVICE_SHUTDOWN

    fun dayStarts(days: Int, now: Long): LongArray {
      val cal = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -(days - 1))
      }
      return LongArray(days) { i ->
        if (i > 0) cal.add(Calendar.DAY_OF_YEAR, 1)
        cal.timeInMillis
      }
    }

    private fun dayIndex(dayStarts: LongArray, t: Long): Int {
      var i = dayStarts.size - 1
      while (i > 0 && t < dayStarts[i]) i--
      return i
    }

    /** Number of days from the start of this week (locale's first day) to today, inclusive. */
    fun daysIntoWeek(now: Long): Int {
      val cal = Calendar.getInstance().apply { timeInMillis = now }
      val diff = (cal.get(Calendar.DAY_OF_WEEK) - cal.firstDayOfWeek + 7) % 7
      return diff + 1
    }
  }
}
