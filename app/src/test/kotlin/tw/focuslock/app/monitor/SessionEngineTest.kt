package tw.focuslock.app.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tw.focuslock.app.data.AppSettings
import tw.focuslock.app.data.Config
import tw.focuslock.app.data.LimitedApp

class SessionEngineTest {
  private val yt = "com.google.android.youtube"
  private val launcher = "com.sec.android.app.launcher"
  private val config = Config(apps = listOf(LimitedApp(yt)), settings = AppSettings(onboardingDone = true))
  private val minute = 60_000L

  private fun SessionEngine.tick(fg: String?, now: Long, cfg: Config = config) =
    onTick(fg, fg == launcher, cfg, now)

  @Test fun openingLimitedAppAsksForDuration() {
    val e = SessionEngine()
    val effects = e.tick(yt, 0)
    assertEquals(listOf(Effect.ShowOverlay(OverlayRequest.AskDuration(yt))), effects)
    // Asking again on the next tick does not re-show the same overlay.
    assertTrue(e.tick(yt, 1000).isEmpty())
  }

  @Test fun countsOnlyAfterChoosingAndWarnsAtOneMinute() {
    val e = SessionEngine()
    e.tick(yt, 0)
    assertEquals(listOf(Effect.HideOverlay()), e.onDurationChosen(yt, 5, 10_000))
    assertTrue(e.tick(yt, 10_000 + 3 * minute).isEmpty())
    assertEquals(listOf(Effect.OneMinuteLeft(yt)), e.tick(yt, 10_000 + 4 * minute + 1))
    val up = e.tick(yt, 10_000 + 5 * minute)
    assertEquals(listOf(Effect.ShowOverlay(OverlayRequest.TimeUp(yt, 5 * minute))), up)
  }

  @Test fun timeInOtherAppsIsNotCounted() {
    val e = SessionEngine()
    e.tick(yt, 0)
    e.onDurationChosen(yt, 5, 0)
    e.tick(yt, 2 * minute)
    e.tick("com.android.chrome", 2 * minute) // paused
    e.tick(yt, 2 * minute + 30_000) // back within the grace period
    // 2 min used so far: 3 more minutes until time is up (warning at 1 minute left).
    assertTrue(e.tick(yt, 2 * minute + 30_000 + 90_000).isEmpty())
    assertEquals(listOf(Effect.OneMinuteLeft(yt)), e.tick(yt, 2 * minute + 30_000 + 2 * minute))
    val up = e.tick(yt, 2 * minute + 30_000 + 3 * minute)
    assertTrue(up.single() is Effect.ShowOverlay)
  }

  @Test fun goingHomeEndsTheSession() {
    val e = SessionEngine()
    e.tick(yt, 0)
    e.onDurationChosen(yt, 10, 0)
    val effects = e.tick(launcher, 3 * minute)
    val ended = effects.filterIsInstance<Effect.SessionEnded>().single().record
    assertEquals(3 * minute, ended.usedMs)
    assertEquals(10, ended.limitMinutes)
    // Next open asks again.
    assertEquals(listOf(Effect.ShowOverlay(OverlayRequest.AskDuration(yt))), e.tick(yt, 4 * minute))
  }

  @Test fun timeUpOnlyOffersLeaving() {
    val e = SessionEngine()
    e.tick(yt, 0)
    e.onDurationChosen(yt, 1, 0)
    val up = e.tick(yt, minute).single() as Effect.ShowOverlay
    assertEquals(OverlayRequest.TimeUp(yt, minute), up.request)
    val effects = e.onLeave(yt, 2 * minute)
    val record = effects.filterIsInstance<Effect.SessionEnded>().single().record
    assertEquals(0, record.extendCount)
    assertEquals(1, record.limitMinutes)
    assertTrue(Effect.GoHome in effects)
    // Right after leaving, the app may still be in front for a moment: no new prompt.
    assertTrue(e.tick(yt, 2 * minute + 500).isEmpty())
  }

  @Test fun disabledOrMasterOffIsIgnored() {
    val e = SessionEngine()
    val off = config.copy(settings = config.settings.copy(masterEnabled = false))
    assertTrue(e.tick(yt, 0, off).isEmpty())
    val disabled = config.copy(apps = listOf(LimitedApp(yt, enabled = false)))
    assertTrue(e.tick(yt, 0, disabled).isEmpty())
  }

  @Test fun screenOffPausesAndLongBreakStartsOver() {
    val e = SessionEngine()
    e.tick(yt, 0)
    e.onDurationChosen(yt, 10, 0)
    e.tick(yt, minute)
    e.onScreenOff(minute)
    // Ten minutes later, coming back to another app ends the old session.
    val effects = e.tick("com.android.chrome", 11 * minute)
    assertEquals(minute, effects.filterIsInstance<Effect.SessionEnded>().single().record.usedMs)
  }

  @Test fun pauseSkipsPromptsAndDropsOpenOnes() {
    val e = SessionEngine()
    e.tick(yt, 0) // asking
    val paused = config.copy(settings = config.settings.copy(pausedUntil = 30 * minute))
    // Pausing hides the open prompt and nothing is asked while paused.
    assertEquals(listOf(Effect.HideOverlay()), e.tick(yt, 1000, paused))
    assertTrue(e.tick(yt, 10 * minute, paused).isEmpty())
    // After the pause ends, opening the app asks again.
    assertEquals(listOf(Effect.ShowOverlay(OverlayRequest.AskDuration(yt))), e.tick(yt, 31 * minute, paused))
  }

  @Test fun leavingKeepsBlurButChoosingDoesNot() {
    val e = SessionEngine()
    e.tick(yt, 0) // asking
    // Going home while asked: the panel goes, marked as leaving (blur kept during the animation).
    assertTrue(e.tick(null, 500).contains(Effect.HideOverlay(leaving = true)))
    e.tick(yt, 10_000) // asking again
    assertTrue(e.onLeave(yt, 11_000).contains(Effect.HideOverlay(leaving = true)))
  }
}
