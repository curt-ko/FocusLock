package tw.focuslock.app.overlay

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import tw.focuslock.app.R
import tw.focuslock.app.data.MAX_LIMIT_MINUTES
import tw.focuslock.app.monitor.OverlayRequest
import tw.focuslock.app.ui.components.AppIcon
import tw.focuslock.app.ui.components.rememberAppLabel
import tw.focuslock.app.ui.theme.FocusLockTheme
import tw.focuslock.app.util.formatDuration

@Composable
fun OverlayContent(request: OverlayRequest, env: OverlayEnv, actions: OverlayActions) {
  FocusLockTheme {
    val scheme = MaterialTheme.colorScheme
    // The scrim behind the card is the window's own background (see OverlayController), so it
    // can fade with the blur frame by frame.
    // Make room for the keyboard only while our own minutes field is being typed in. The
    // keyboard of the app underneath (still closing, or reported to this window by One UI)
    // would otherwise push the card up although no keyboard is shown over it.
    var typing by remember { mutableStateOf(false) }
    Box(
      Modifier
        .fillMaxSize()
        .windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime))
        .then(if (typing) Modifier.imePadding() else Modifier)
        .verticalScroll(rememberScrollState()),
      contentAlignment = Alignment.Center,
    ) {
      Surface(
        // Compact card: about 20% smaller than full width so the blurred app stays visible around it.
        modifier = Modifier
          .padding(horizontal = 40.dp, vertical = 24.dp)
          .widthIn(max = 400.dp)
          .fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
      ) {
        AnimatedContent(
          targetState = request,
          transitionSpec = { (fadeIn(tween(180)) + scaleIn(initialScale = 0.96f)) togetherWith fadeOut(tween(120)) },
          contentKey = { it::class },
          label = "overlay",
        ) { target ->
          when (target) {
            is OverlayRequest.AskDuration -> AskDuration(target.packageName, env, actions) { typing = it }
            is OverlayRequest.TimeUp -> TimeUp(target, actions)
          }
        }
      }
    }
  }
}

@Composable
private fun Header(packageName: String, title: String, body: String? = null) {
  Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
    AppIcon(packageName, size = 56.dp)
    Spacer(Modifier.height(16.dp))
    Text(
      title,
      style = MaterialTheme.typography.titleLarge,
      textAlign = TextAlign.Center,
      modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
    )
    if (body != null) {
      Spacer(Modifier.height(8.dp))
      Text(
        body,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
    }
  }
}

@Composable
private fun AskDuration(
  packageName: String,
  env: OverlayEnv,
  actions: OverlayActions,
  onTyping: (Boolean) -> Unit,
) {
  DisposableEffect(Unit) { onDispose { onTyping(false) } }
  val choices = env.settings.quickChoices
  var selected by rememberSaveable(packageName) { mutableIntStateOf(env.settings.defaultChoice) }
  var custom by rememberSaveable(packageName) { mutableStateOf("") }
  var error by rememberSaveable(packageName) { mutableStateOf<Int?>(null) }

  fun submit() {
    val minutes = if (custom.isNotBlank()) custom.toIntOrNull() ?: -1 else selected
    error = when {
      minutes < 0 -> R.string.overlay_error_empty
      minutes == 0 -> R.string.overlay_error_zero
      minutes > MAX_LIMIT_MINUTES -> R.string.overlay_error_max
      else -> null
    }
    if (error == null) actions.onChoose(packageName, minutes)
  }

  Column(Modifier.padding(24.dp)) {
    // The icon already says which app this is.
    Header(packageName, stringResource(R.string.overlay_pick_title))
    Spacer(Modifier.height(20.dp))
    // Large, equal-width choices: easy to hit with a thumb.
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
      choices.forEach { minutes ->
        ChoiceButton(
          text = stringResource(R.string.minutes_short, minutes),
          selected = custom.isBlank() && selected == minutes,
          onClick = {
            selected = minutes
            custom = ""
            error = null
          },
          modifier = Modifier.weight(1f).height(60.dp),
        )
      }
    }
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
      value = custom,
      onValueChange = { value ->
        custom = value.filter(Char::isDigit).take(3)
        error = null
      },
      label = { Text(stringResource(R.string.overlay_custom_label)) },
      suffix = { Text(stringResource(R.string.overlay_custom_suffix)) },
      singleLine = true,
      isError = error != null,
      supportingText = error?.let { { Text(stringResource(it)) } },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
      keyboardActions = KeyboardActions(onDone = { submit() }),
      modifier = Modifier.fillMaxWidth().onFocusChanged { onTyping(it.isFocused) },
    )
    Spacer(Modifier.height(20.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
      OutlinedButton(onClick = { actions.onLeave(packageName) }, modifier = Modifier.weight(1f).height(52.dp)) {
        Text(stringResource(R.string.overlay_leave))
      }
      Button(onClick = ::submit, modifier = Modifier.weight(1f).height(52.dp)) {
        Text(stringResource(R.string.overlay_start))
      }
    }
  }
}

/**
 * A big one-line choice. Like a filter chip (same color roles), but without the chip's fixed
 * side padding, so "20 分鐘" fits on one line in the compact card.
 */
@Composable
private fun ChoiceButton(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
  val scheme = MaterialTheme.colorScheme
  Surface(
    selected = selected,
    onClick = onClick,
    shape = MaterialTheme.shapes.medium,
    color = if (selected) scheme.secondaryContainer else Color.Transparent,
    contentColor = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
    border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant),
    modifier = modifier.semantics { role = Role.RadioButton },
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
    }
  }
}

@Composable
private fun TimeUp(request: OverlayRequest.TimeUp, actions: OverlayActions) {
  val label = rememberAppLabel(request.packageName)
  val used = LocalResources.current.formatDuration(request.usedMs)
  Column(Modifier.padding(24.dp)) {
    Header(
      request.packageName,
      stringResource(R.string.overlay_timeup_title),
      stringResource(R.string.overlay_timeup_desc, label, used),
    )
    Spacer(Modifier.height(24.dp))
    // Time up means leave: no extensions.
    Button(onClick = { actions.onLeave(request.packageName) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
      Text(stringResource(R.string.overlay_go_home))
    }
  }
}
