package tw.focuslock.app.util

import android.content.res.Resources
import tw.focuslock.app.R

/** "1 小時 5 分鐘", "12 分鐘", "不到 1 分鐘", "0 分鐘". */
fun Resources.formatDuration(ms: Long): String {
  val totalMinutes = (ms / 60_000L).toInt()
  val hours = totalMinutes / 60
  val minutes = totalMinutes % 60
  return when {
    ms <= 0L -> getString(R.string.minutes_short, 0)
    totalMinutes == 0 -> getString(R.string.less_than_minute)
    hours == 0 -> getString(R.string.minutes_short, minutes)
    minutes == 0 -> getString(R.string.hours_only, hours)
    else -> getString(R.string.hours_minutes, hours, minutes)
  }
}

/** Change from [previous] to [current] in percent, or null when there is nothing to compare. */
fun percentChange(current: Long, previous: Long): Int? =
  if (previous <= 0L) null else (((current - previous) * 100) / previous).toInt()
