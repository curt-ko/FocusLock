package tw.focuslock.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tw.focuslock.app.R
import tw.focuslock.app.ui.MainViewModel
import tw.focuslock.app.ui.components.SectionHeader
import tw.focuslock.app.util.Permissions

/** Permission status plus the One UI steps that keep the monitor alive. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideScreen(vm: MainViewModel, onBack: () -> Unit) {
  val context = LocalContext.current
  val permissions by vm.permissions.collectAsStateWithLifecycle()
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.guide_title)) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
          }
        },
      )
    },
  ) { innerPadding ->
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      Column(
        Modifier
          .widthIn(max = 720.dp)
          .fillMaxSize()
          .consumeWindowInsets(innerPadding)
          .verticalScroll(rememberScrollState())
          .padding(innerPadding)
          .padding(bottom = 24.dp),
      ) {
        SectionHeader(stringResource(R.string.settings_permissions))
        PermissionList(permissions, onChanged = { vm.refresh(force = true) })

        SectionHeader(stringResource(R.string.settings_samsung_guide), supporting = stringResource(R.string.guide_intro))
        Step(
          title = stringResource(R.string.guide_step1_title),
          body = stringResource(R.string.guide_step1_body),
          done = permissions.batteryUnrestricted,
          action = stringResource(R.string.perm_grant),
          onAction = {
            Permissions.launchFirst(context, listOf(Permissions.batteryExemptionIntent(context), Permissions.appDetailsIntent(context)))
          },
        )
        Step(
          title = stringResource(R.string.guide_step2_title),
          body = stringResource(R.string.guide_step2_body),
          action = stringResource(R.string.guide_step2_action),
          onAction = { Permissions.launchFirst(context, listOf(Permissions.appDetailsIntent(context))) },
        )
        Step(
          title = stringResource(R.string.guide_step3_title),
          body = stringResource(R.string.guide_step3_body),
          action = stringResource(R.string.guide_step3_action),
          onAction = { Permissions.launchFirst(context, Permissions.batterySettingsIntents()) },
        )
        Step(title = stringResource(R.string.guide_step4_title), body = stringResource(R.string.guide_step4_body))
      }
    }
  }
}

@Composable
private fun Step(title: String, body: String, done: Boolean = false, action: String? = null, onAction: () -> Unit = {}) {
  Surface(
    color = if (done) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
    shape = MaterialTheme.shapes.large,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(),
  ) {
    Column(Modifier.padding(20.dp)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Spacer(Modifier.height(6.dp))
      // Text on a container uses that container's on-color, so contrast holds in every theme.
      val supporting = if (done) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
      Text(body, style = MaterialTheme.typography.bodyMedium, color = supporting)
      if (done) {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.guide_done), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
      } else if (action != null) {
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onAction) { Text(action) }
      }
    }
  }
}
