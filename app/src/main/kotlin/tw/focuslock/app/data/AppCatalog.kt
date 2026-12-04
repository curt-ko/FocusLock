package tw.focuslock.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.text.Collator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class InstalledApp(val packageName: String, val label: String)

/**
 * Installed, launchable apps with their labels and icons.
 *
 * PackageManager calls are binder IPC and icon decoding is expensive, so everything runs on
 * [Dispatchers.IO] and is cached: labels in a map, icons in a size-bounded LRU cache.
 */
class AppCatalog(context: Context) {
  private val appContext = context.applicationContext
  private val pm: PackageManager = appContext.packageManager
  private val labels = ConcurrentHashMap<String, String>()
  private val icons = object : LruCache<String, ImageBitmap>(ICON_CACHE_BYTES) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
  }
  private val listMutex = Mutex()
  @Volatile private var cachedList: List<InstalledApp>? = null

  /** Launchable apps except this one, sorted by label in Traditional Chinese collation. */
  suspend fun launchableApps(forceRefresh: Boolean = false): List<InstalledApp> = listMutex.withLock {
    cachedList?.takeUnless { forceRefresh }?.let { return it }
    withContext(Dispatchers.IO) {
      val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
      val collator = Collator.getInstance(Locale.TRADITIONAL_CHINESE)
      pm.queryIntentActivities(intent, 0)
        .asSequence()
        .map { it.activityInfo }
        .filter { it.packageName != appContext.packageName }
        .distinctBy { it.packageName }
        .map { info ->
          val label = info.applicationInfo.loadLabel(pm).toString()
          labels[info.packageName] = label
          InstalledApp(info.packageName, label)
        }
        .sortedWith(compareBy(collator) { it.label })
        .toList()
    }.also { cachedList = it }
  }

  fun cachedLabel(packageName: String): String? = labels[packageName]

  /** Label of a package, or null if it is not installed. */
  suspend fun label(packageName: String): String? {
    labels[packageName]?.let { return it }
    return withContext(Dispatchers.IO) {
      try {
        pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString().also { labels[packageName] = it }
      } catch (_: PackageManager.NameNotFoundException) {
        null
      }
    }
  }

  fun cachedIcon(packageName: String, sizePx: Int): ImageBitmap? = icons.get(key(packageName, sizePx))

  suspend fun icon(packageName: String, sizePx: Int): ImageBitmap? {
    val key = key(packageName, sizePx)
    icons.get(key)?.let { return it }
    return withContext(Dispatchers.IO) {
      try {
        pm.getApplicationIcon(packageName).toBitmap(sizePx, sizePx).asImageBitmap().also { icons.put(key, it) }
      } catch (_: PackageManager.NameNotFoundException) {
        null
      }
    }
  }

  /** The current default launcher: switching to it ends a session. */
  fun homePackages(): Set<String> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
      .mapTo(HashSet()) { it.activityInfo.packageName }
  }

  private fun key(packageName: String, sizePx: Int) = "$packageName@$sizePx"

  companion object {
    private const val ICON_CACHE_BYTES = 8 * 1024 * 1024

    /**
     * Apps that people in Taiwan most often want to limit; shown first in the picker when
     * installed. (The original app shipped a list of mainland-China apps instead.)
     */
    val SUGGESTED = listOf(
      "com.google.android.youtube",
      "com.instagram.android",
      "com.instagram.barcelona", // Threads
      "com.facebook.katana",
      "com.zhiliaoapp.musically", // TikTok
      "com.ss.android.ugc.trill", // TikTok (Asia)
      "com.twitter.android", // X
      "com.netflix.mediaclient",
      "tv.twitch.android.app",
      "com.reddit.frontpage",
      "com.shopee.tw",
      "tw.com.dcard",
      "tv.danmaku.bili",
      "com.supercell.clashofclans",
      "com.mobile.legends",
    ) // Packages that are not installed are simply skipped.
  }
}
