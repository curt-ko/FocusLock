package tw.focuslock.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.WindowManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import tw.focuslock.app.app
import tw.focuslock.app.data.AppSettings
import tw.focuslock.app.monitor.OverlayRequest

/** What the overlay UI can ask the service to do. */
interface OverlayActions {
  fun onChoose(packageName: String, minutes: Int)
  fun onLeave(packageName: String)

  /** The panel lost window focus: the user may have gone home, so check right away. */
  fun onFocusLost() {}
}

/** Everything the panel needs to draw, set by the controller before it appears. */
data class OverlayEnv(val settings: AppSettings, val blurred: Boolean)

/**
 * Shows the time-lock panels above other apps in a `TYPE_APPLICATION_OVERLAY` window.
 *
 * Speed: the window and its Compose view are built once and reused, so showing the panel
 * again is only an addView (no new composition, no class loading). Nothing is drawn while the
 * window is removed. Must be used on the main thread.
 */
class OverlayController(private val context: Context, private val actions: OverlayActions) {
  private val windowManager = context.getSystemService(WindowManager::class.java)
  private val request = mutableStateOf<OverlayRequest?>(null)
  /** Card gone, blur + scrim still up while the system animates the app away. */
  private val leaving = mutableStateOf(false)
  private val handler = Handler(Looper.getMainLooper())
  private val removeNow = Runnable { remove() }
  private var params: WindowManager.LayoutParams? = null
  private val env = mutableStateOf(OverlayEnv(AppSettings(), blurred = false))
  private var root: OverlayRoot? = null
  private var composeView: ComposeView? = null
  private var owner: OverlayOwner? = null
  private var attached = false
  private var samsungBlur = false
  private var standardBlur = false
  /** How far the backdrop (blur + scrim) has faded in: 0 = clear, 1 = fully blurred. */
  private var backdrop = 0f
  /** Scrim opacity at full strength, for the current panel. */
  private var scrimAlpha = 0f
  private var shownRequest: OverlayRequest? = null
  /** Android 12+: follows the system turning window blur off and on (e.g. battery saver). */
  private var blurListener: java.util.function.Consumer<Boolean>? = null
  private var fade: Runnable? = null
  // Own recomposer: the default one belongs to the window and is cancelled when the window is
  // removed, which would leave the reused view unable to run effects (icon/label loading).
  private var scope: CoroutineScope? = null

  val isShowing: Boolean get() = attached

  fun show(newRequest: OverlayRequest) {
    if (!Settings.canDrawOverlays(context)) return
    val view = root ?: build()
    // A removal may still be queued (leaving, or a tap that just closed the panel): keep the window.
    handler.removeCallbacks(removeNow)
    if (leaving.value) {
      // Came back before the leave finished: reuse the window, make it interactive again,
      // and blur back in from wherever the fade-out got to.
      leaving.value = false
      setInteractive(true)
      setScrimFor(newRequest)
      fadeTo(1f, BLUR_IN_MS)
    }
    if (!attached) {
      standardBlur = standardBlurAvailable()
      // One UI disables the standard blur; Samsung's own API blurs instead.
      samsungBlur = !standardBlur && SamsungBlur.apply(view, 0, 0)
      env.value = OverlayEnv(context.app.store.config.value.settings, blurred = standardBlur || samsungBlur)
      request.value = newRequest
      setScrimFor(newRequest)
      setBackdrop(0f)
      try {
        val lp = layoutParams(blur = !samsungBlur)
        windowManager.addView(view, lp)
        params = lp
        attached = true
        if (!samsungBlur) watchStandardBlur()
        // From clear to blurred, gradually. Start when the first frame is about to be drawn:
        // the first show builds the panel, and a fade started at addView would be mostly over
        // (measured: about 140 ms) before anything appeared.
        view.doOnPreDraw { if (attached && !leaving.value && backdrop == 0f) fadeTo(1f, BLUR_IN_MS, BLUR_IN_LEAD_MS) }
      } catch (_: RuntimeException) {
        // Permission revoked between the check and now, or the window token is gone.
        request.value = null
      }
    } else {
      request.value = newRequest
      // Time up is darker than the question.
      setScrimFor(newRequest)
      setBackdrop(backdrop)
    }
  }

  private fun setScrimFor(request: OverlayRequest) {
    shownRequest = request
    scrimAlpha = scrimAlpha(env.value.blurred, request)
  }

  /**
   * Other Android 12+ phones turn window blur off in battery saver (and some by default). If
   * that happens while the panel is up, the light scrim meant for a blurred app would leave the
   * app readable: switch to the dark scrim, and back when blur returns.
   */
  private fun watchStandardBlur() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || blurListener != null) return
    val listener = java.util.function.Consumer<Boolean> { enabled ->
      if (!attached || enabled == standardBlur) return@Consumer
      standardBlur = enabled
      env.value = env.value.copy(blurred = enabled)
      shownRequest?.let { scrimAlpha = scrimAlpha(enabled, it) }
      if (!enabled) params?.let { lp ->
        lp.blurBehindRadius = 0
        update(lp)
      }
      setBackdrop(backdrop)
    }
    windowManager.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
    blurListener = listener
  }

  /**
   * Removes the panel. With [leaving] (home, back, another app) the card goes at once but the
   * blurred backdrop stays for the length of the system's close animation, so the app is never
   * seen unblurred on its way out. The backdrop ignores touches meanwhile.
   */
  fun hide(leaving: Boolean = false) {
    if (!attached) return
    if (this.leaving.value) return
    request.value = null
    if (leaving) {
      startFadeOut()
    } else {
      // Usually called from a tap on the panel ("start"): changing the window in the middle of
      // Compose's touch handling leaves the reused view unable to draw the next time it's shown.
      // Clear the card now, fade the backdrop out right after this event.
      handler.post { if (attached && request.value == null) startFadeOut() }
    }
  }

  /** Card gone; the backdrop ignores touches and fades from blurred to clear, then the window goes. */
  private fun startFadeOut() {
    if (leaving.value) return
    leaving.value = true
    setInteractive(false)
    fadeTo(0f, LEAVE_BLUR_MS)
    handler.postDelayed(removeNow, LEAVE_BLUR_MS)
  }

  /**
   * Animates blur radius and scrim together to [target] (0 = clear, 1 = fully blurred). The
   * blur is set on the window (standard) or the view (Samsung) every frame.
   */
  private fun fadeTo(target: Float, duration: Long, lead: Long = 0L) {
    fade?.let { handler.removeCallbacks(it) }
    val start = backdrop
    val length = (duration * kotlin.math.abs(target - start)).toLong().coerceAtLeast(1)
    // Blurring in eases out (quick start, gentle finish); clearing eases in.
    val easing = if (target > start) DecelerateInterpolator() else AccelerateInterpolator()
    // With a lead the fade starts part-way along its curve, so the first frame is already blurred a little.
    val begin = SystemClock.uptimeMillis() - lead
    // Stepped by the main thread's own timer, not by ValueAnimator or frame callbacks. Measured
    // on One UI 9: once the panel has been removed the process has no visible window, and when
    // it comes back both its animators and its frame callbacks stay frozen for seconds, so the
    // fade never ran on any panel after the first.
    val step = object : Runnable {
      override fun run() {
        if (fade !== this) return
        val t = ((SystemClock.uptimeMillis() - begin).toFloat() / length).coerceIn(0f, 1f)
        setBackdrop(start + (target - start) * easing.getInterpolation(t))
        if (t < 1f) handler.postDelayed(this, FRAME_MS) else fade = null
      }
    }
    fade = step
    step.run()
  }



  /**
   * Sets blur and scrim for [level]. Both live on the root view itself (Samsung's blur on the
   * view, the scrim as its background color), not in Compose, so each animator frame redraws
   * them directly.
   */
  private fun setBackdrop(level: Float) {
    backdrop = level
    val view = root ?: return
    view.setBackgroundColor(Color.argb((255 * scrimAlpha * level).toInt(), 0, 0, 0))
    if (!attached) return
    // Blur looks strong long before the radius is at its maximum, so the radius follows the
    // square of the level: a slow start, then the rest. The scrim follows the level itself.
    val blur = level * level
    if (samsungBlur) {
      SamsungBlur.apply(view, (SAMSUNG_BLUR_RADIUS * blur).toInt(), 0)
      // Samsung's blur takes a new radius only when the view draws again.
      view.invalidate()
    } else if (standardBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val lp = params ?: return
      val radius = (BLUR_RADIUS_PX * blur).toInt()
      if (lp.blurBehindRadius != radius) {
        lp.blurBehindRadius = radius
        update(lp)
      }
    }
  }

  private fun remove() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      blurListener?.let { windowManager.removeCrossWindowBlurEnabledListener(it) }
    }
    blurListener = null
    handler.removeCallbacks(removeNow)
    if (!attached) return
    fade?.let { handler.removeCallbacks(it) }
    fade = null
    attached = false
    leaving.value = false
    request.value = null
    backdrop = 0f
    try {
      windowManager.removeViewImmediate(root)
    } catch (_: IllegalArgumentException) {
      // Already removed by the system.
    }
    // A composition left idle while its view is out of the window doesn't pick up the next
    // request (seen on device: the panel came back blurred but empty). Start a fresh one on the
    // next show; it is created when the view is attached again.
    composeView?.disposeComposition()
  }

  /** Touchable again (back to the normal, unfocused panel), or a pass-through backdrop. */
  private fun setInteractive(interactive: Boolean) {
    val lp = params ?: return
    lp.flags = if (interactive) {
      lp.flags and (WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).inv()
    } else {
      lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    }
    update(lp)
  }

  private fun update(lp: WindowManager.LayoutParams) {
    try {
      windowManager.updateViewLayout(root, lp)
    } catch (_: IllegalArgumentException) {
      // Window already gone.
    }
  }

  /** Frees the reusable view; called when the service stops. */
  fun release() {
    remove()
    owner?.destroy()
    owner = null
    scope?.cancel()
    scope = null
    root = null
    composeView = null
    samsungBlur = false
  }

  private fun build(): OverlayRoot {
    val lifecycleOwner = OverlayOwner().also { it.start() }
    val view = OverlayRoot(
      context,
      onBack = { request.value?.let { actions.onLeave(it.packageName) } },
      onFocusLost = actions::onFocusLost,
    )
    val composeScope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob())
    val recomposer = Recomposer(composeScope.coroutineContext)
    composeScope.launch { recomposer.runRecomposeAndApplyChanges() }
    scope = composeScope
    val compose = ComposeView(context).also { composeView = it }.apply {
      setParentCompositionContext(recomposer)
      // The view is kept; its composition is disposed on each removal (see remove()).
      setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(lifecycleOwner))
      setContent {
        val current = request.value
        // While leaving only the backdrop (the root view's blur and scrim) is left.
        if (current != null) OverlayContent(current, env.value, actions)
      }
    }
    view.addView(compose)
    view.setViewTreeLifecycleOwner(lifecycleOwner)
    view.setViewTreeSavedStateRegistryOwner(lifecycleOwner)
    root = view
    owner = lifecycleOwner
    return view
  }

  /** Standard blur of the app behind: Android 12+, off in power saving mode and on One UI. */
  private fun standardBlurAvailable(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && windowManager.isCrossWindowBlurEnabled

  private fun layoutParams(blur: Boolean) = WindowManager.LayoutParams(
    WindowManager.LayoutParams.MATCH_PARENT,
    WindowManager.LayoutParams.MATCH_PARENT,
    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
    // Focusable, so the minutes field can open the keyboard and losing focus (home) is noticed
    // at once. Note: One UI plays the home gesture only after the finger lifts while any overlay
    // is shown (measured: even an untouchable, unfocusable one); nothing to do about that here.
    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
      WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
    PixelFormat.TRANSLUCENT,
  ).apply {
    // Before Android 11 the window resizes for the keyboard; later, Compose pads for the IME.
    @Suppress("DEPRECATION")
    softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      // Edge to edge: draw behind the status and gesture bars, Compose pads with insets.
      fitInsetsTypes = 0
    }
    if (blur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      // The compositor blurs the app underneath, so it can't be read before choosing a time.
      // Starts clear; fadeTo() raises the radius.
      flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
      blurBehindRadius = 0
    }
    // Appear and disappear at once: no window open/close animation.
    windowAnimations = 0
    title = "FocusLockOverlay"
  }

  /**
   * The app below must not be usable or readable while deciding. With window blur a light scrim
   * is enough; without it the scrim alone has to hide the content.
   */
  private fun scrimAlpha(blurred: Boolean, request: OverlayRequest): Float {
    val timeUp = request is OverlayRequest.TimeUp
    return when {
      blurred -> if (timeUp) 0.6f else 0.4f
      timeUp -> 0.88f
      else -> 0.72f
    }
  }

  private companion object {
    const val BLUR_RADIUS_PX = 60
    const val SAMSUNG_BLUR_RADIUS = 90
    /** From clear to fully blurred when the panel appears. */
    const val BLUR_IN_MS = 350L
    /** The fade-in begins this far along its curve: blur shows from the panel's first frame. */
    const val BLUR_IN_LEAD_MS = 100L
    /** Step of the blur fade: about one frame at 60 Hz. */
    const val FRAME_MS = 16L
    /**
     * Measured on One UI 9 (screen recording): the close-to-home animation ends about 210 ms
     * after the panel is told to go. Longer than this leaves a blurred home screen hanging.
     * The blur fades out over this time, so the home screen clears as the app shrinks away.
     */
    const val LEAVE_BLUR_MS = 200L
  }
}

/** Root view that turns Back (key or gesture) into "leave". */
@SuppressLint("ViewConstructor")
private class OverlayRoot(
  context: Context,
  private val onBack: () -> Unit,
  private val onFocusLost: () -> Unit,
) : FrameLayout(context) {

  // Typed as Any so this class loads on API < 33, where these types don't exist.
  private var backDispatcher: Any? = null
  private var backCallback: Any? = null

  override fun dispatchKeyEvent(event: KeyEvent): Boolean {
    if (event.keyCode == KeyEvent.KEYCODE_BACK) {
      if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBack()
      return true
    }
    return super.dispatchKeyEvent(event)
  }

  override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
    super.onWindowFocusChanged(hasWindowFocus)
    if (!hasWindowFocus) onFocusLost()
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val dispatcher = findOnBackInvokedDispatcher() ?: return
      val callback = OnBackInvokedCallback { onBack() }
      dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
      backDispatcher = dispatcher
      backCallback = callback
    }
  }

  override fun onDetachedFromWindow() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val dispatcher = backDispatcher as? OnBackInvokedDispatcher
      val callback = backCallback as? OnBackInvokedCallback
      if (dispatcher != null && callback != null) dispatcher.unregisterOnBackInvokedCallback(callback)
    }
    backDispatcher = null
    backCallback = null
    super.onDetachedFromWindow()
  }
}

/** Minimal lifecycle + saved-state owner so Compose can run outside an Activity. */
private class OverlayOwner : SavedStateRegistryOwner {
  private val registry = LifecycleRegistry(this)
  private val savedState = SavedStateRegistryController.create(this)

  override val lifecycle: Lifecycle get() = registry
  override val savedStateRegistry get() = savedState.savedStateRegistry

  fun start() {
    savedState.performAttach()
    savedState.performRestore(null)
    registry.currentState = Lifecycle.State.RESUMED
  }

  fun destroy() {
    if (registry.currentState != Lifecycle.State.INITIALIZED) {
      registry.currentState = Lifecycle.State.DESTROYED
    }
  }
}
