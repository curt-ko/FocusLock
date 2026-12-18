package tw.focuslock.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import tw.focuslock.app.R
import tw.focuslock.app.util.PermissionState
import tw.focuslock.app.util.Permissions

/** What the app needs, each with its state and a one-tap fix. */
@Composable
fun PermissionList(state: PermissionState, onChanged: () -> Unit, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onChanged() }
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    shape = MaterialTheme.shapes.large,
    modifier = modifier.padding(horizontal = 16.dp).fillMaxWidth(),
  ) {
    Column {
      PermissionRow(
        title = stringResource(R.string.perm_usage_title),
        body = stringResource(R.string.perm_usage_desc),
        badge = stringResource(R.string.perm_required),
        granted = state.usageAccess,
        onGrant = { Permissions.launchFirst(context, listOf(Permissions.usageAccessIntent(context))) },
      )
      HorizontalDivider(Modifier.padding(horizontal = 20.dp))
      PermissionRow(
        title = stringResource(R.string.perm_overlay_title),
        body = stringResource(R.string.perm_overlay_desc),
        badge = stringResource(R.string.perm_required),
        granted = state.overlay,
        onGrant = { Permissions.launchFirst(context, listOf(Permissions.overlayIntent(context))) },
      )
      HorizontalDivider(Modifier.padding(horizontal = 20.dp))
      PermissionRow(
        title = stringResource(R.string.perm_notification_title),
        body = stringResource(R.string.perm_notification_desc),
        badge = stringResource(R.string.perm_recommended),
        granted = state.notifications,
        onGrant = {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
          } else {
            Permissions.launchFirst(context, listOf(Permissions.appNotificationSettingsIntent(context)))
          }
        },
      )
      if (Permissions.supportsLiveUpdates) {
        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
        PermissionRow(
          title = stringResource(R.string.perm_live_title),
          body = stringResource(R.string.perm_live_desc),
          badge = stringResource(R.string.perm_recommended),
          // Without the notification permission there is nothing to promote: fix that first.
          granted = state.notifications && state.liveUpdates,
          onGrant = {
            if (!state.notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
              notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
              Permissions.launchFirst(context, Permissions.liveUpdateIntents(context))
            }
          },
        )
      }
      HorizontalDivider(Modifier.padding(horizontal = 20.dp))
      PermissionRow(
        title = stringResource(R.string.perm_battery_title),
        body = stringResource(R.string.perm_battery_desc),
        badge = stringResource(R.string.perm_recommended),
        granted = state.batteryUnrestricted,
        onGrant = {
          Permissions.launchFirst(
            context,
            listOf(Permissions.batteryExemptionIntent(context), Permissions.appDetailsIntent(context)),
          )
        },
      )
    }
  }
}

@Composable
private fun PermissionRow(title: String, body: String, badge: String, granted: Boolean, onGrant: () -> Unit) {
  Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.width(8.dp))
        Text(
          badge,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.width(12.dp))
    if (granted) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(4.dp))
        Text(stringResource(R.string.perm_granted), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
      }
    } else {
      FilledTonalButton(onClick = onGrant) { Text(stringResource(R.string.perm_grant)) }
    }
  }
}
