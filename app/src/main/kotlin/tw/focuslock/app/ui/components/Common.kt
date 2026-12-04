package tw.focuslock.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tw.focuslock.app.R
import tw.focuslock.app.app

/**
 * App icon loaded off the main thread and cached. Shows a neutral placeholder of the same
 * size while loading, so list rows never change size.
 */
@Composable
fun AppIcon(packageName: String, modifier: Modifier = Modifier, size: Dp = 44.dp) {
  val context = LocalContext.current
  val sizePx = with(LocalDensity.current) { size.roundToPx() }
  val catalog = context.app.catalog
  val icon by produceState<ImageBitmap?>(catalog.cachedIcon(packageName, sizePx), packageName, sizePx) {
    if (value == null) value = catalog.icon(packageName, sizePx)
  }
  val bitmap = icon
  if (bitmap != null) {
    Image(bitmap = bitmap, contentDescription = null, modifier = modifier.size(size))
  } else {
    Box(
      modifier
        .size(size)
        .clip(RoundedCornerShape(size / 4))
        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
  }
}

/** App label loaded off the main thread; falls back to the package name. */
@Composable
fun rememberAppLabel(packageName: String): String {
  val context = LocalContext.current
  val catalog = context.app.catalog
  val uninstalled = stringResource(R.string.app_uninstalled)
  val label by produceState(catalog.cachedLabel(packageName), packageName) {
    if (value == null) value = catalog.label(packageName) ?: "$packageName $uninstalled"
  }
  return label ?: packageName
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, supporting: String? = null) {
  Column(modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp)) {
    Text(
      text,
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.primary,
      modifier = Modifier.semantics { heading() },
    )
    if (supporting != null) {
      Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
fun LabeledValue(label: String, value: String, modifier: Modifier = Modifier, supporting: String? = null) {
  Column(modifier) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
    if (supporting != null) {
      Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
fun IconTextRow(icon: @Composable () -> Unit, text: String, modifier: Modifier = Modifier) {
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    icon()
    Spacer(Modifier.width(12.dp))
    Text(text, style = MaterialTheme.typography.bodyMedium)
  }
}
