package tw.focuslock.app.util

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import tw.focuslock.app.monitor.MonitorService

/**
 * The app's own language, independent of the phone's.
 *
 * Android 13+ keeps the choice itself (it is also in system Settings › Apps › FocusLock ›
 * App language) and applies it to every activity, service and notification of the app.
 * Older versions have no such setting, so the choice is saved here and applied to each
 * component's context in `attachBaseContext` with [wrap].
 */
object AppLanguage {
  enum class Choice(val tag: String) { SYSTEM(""), ZH_TW("zh-TW"), EN("en") }

  private const val PREFS = "language"
  private const val KEY_TAG = "tag"

  fun current(context: Context): Choice {
    val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()
    } else {
      savedTag(context)
    }
    return Choice.entries.firstOrNull { it.tag.isNotEmpty() && tag.startsWith(it.tag) } ?: Choice.SYSTEM
  }

  fun set(activity: Activity, choice: Choice) {
    if (choice == current(activity)) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      // The system recreates the activity and updates the running service by itself.
      activity.getSystemService(LocaleManager::class.java).applicationLocales =
        if (choice == Choice.SYSTEM) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(choice.tag)
      return
    }
    activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY_TAG, choice.tag) }
    // The service's context was made in the old language: start it again with the new one.
    activity.stopService(Intent(activity, MonitorService::class.java))
    MonitorService.sync(activity)
    activity.recreate()
  }

  /** Below Android 13: [base] with the language chosen in the app, if any. */
  fun wrap(base: Context): Context {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
    val tag = savedTag(base)
    if (tag.isEmpty()) return base
    val config = Configuration(base.resources.configuration)
    config.setLocales(LocaleList.forLanguageTags(tag))
    return base.createConfigurationContext(config)
  }

  private fun savedTag(context: Context): String =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TAG, null).orEmpty()
}
