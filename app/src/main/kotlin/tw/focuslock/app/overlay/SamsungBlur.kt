package tw.focuslock.app.overlay

import android.annotation.SuppressLint
import android.os.Build
import android.view.View

/**
 * Real-time blur of whatever is behind a view, using Samsung's own blur API
 * (`View.semSetBlurInfo` + `SemBlurInfo`), the same one One UI uses for its blurred panels.
 *
 * One UI turns off Android's standard cross-window blur (`FLAG_BLUR_BEHIND`), so on Samsung
 * phones this is the only way to blur the app under the overlay. The API is not in the SDK,
 * so it is reached by reflection; any failure simply means "no blur" and the caller falls back
 * to a darker scrim. Lookups are done once and cached.
 */
@SuppressLint("PrivateApi") // Deliberate: Samsung-only API, guarded, with a scrim fallback.
internal object SamsungBlur {
  private const val BLUR_MODE_WINDOW = 0

  private class Api(
    val builderCtor: java.lang.reflect.Constructor<*>,
    val setRadius: java.lang.reflect.Method,
    val setBackgroundColor: java.lang.reflect.Method,
    val build: java.lang.reflect.Method,
    val apply: java.lang.reflect.Method,
  )

  private val api: Api? by lazy(LazyThreadSafetyMode.NONE) {
    if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true)) return@lazy null
    try {
      val info = Class.forName("android.view.SemBlurInfo")
      val builder = Class.forName("android.view.SemBlurInfo\$Builder")
      Api(
        builderCtor = builder.getConstructor(Int::class.javaPrimitiveType),
        setRadius = builder.getMethod("setRadius", Int::class.javaPrimitiveType),
        setBackgroundColor = builder.getMethod("setBackgroundColor", Int::class.javaPrimitiveType),
        build = builder.getMethod("build"),
        apply = View::class.java.getMethod("semSetBlurInfo", info),
      )
    } catch (_: Throwable) {
      null
    }
  }

  /** Blurs what is behind [view]; returns false when the phone can't. */
  fun apply(view: View, radius: Int, tint: Int): Boolean {
    val api = api ?: return false
    return try {
      val builder = api.builderCtor.newInstance(BLUR_MODE_WINDOW)
      api.setRadius.invoke(builder, radius)
      api.setBackgroundColor.invoke(builder, tint)
      api.apply.invoke(view, api.build.invoke(builder))
      true
    } catch (_: Throwable) {
      false
    }
  }
}
