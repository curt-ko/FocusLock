package tw.focuslock.app.ui.screens

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import java.util.Calendar
import java.util.Date
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tw.focuslock.app.R
import tw.focuslock.app.data.LimitedApp
import tw.focuslock.app.ui.MainViewModel
import tw.focuslock.app.ui.components.AppIcon
import tw.focuslock.app.ui.components.LabeledValue
import tw.focuslock.app.ui.components.SectionHeader
import tw.focuslock.app.ui.components.rememberAppLabel
import tw.focuslock.app.util.formatDuration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
  vm: MainViewModel,
  selected: String?,
  onOpenApp: (String) -> Unit,
  onAdd: () -> Unit,
  onSettings: () -> Unit,
  onGuide: () -> Unit,
) {
  val config by vm.config.collectAsStateWithLifecycle()
  val history by vm.history.collectAsStateWithLifecycle()
  val sessions by vm.sessions.collectAsStateWithLifecycle()
  val permissions by vm.permissions.collectAsStateWithLifecycle()
  val running by vm.serviceRunning.collectAsStateWithLifecycle()
  val resources = LocalResources.current

  val today = history.days - 1
  val todayStart = if (history.days > 0) history.dayStarts[today] else Long.MAX_VALUE
  // One pass for the summary; recomputed only when its inputs change.
  val summary = remember(history, sessions, config.apps) {
    var ms = 0L
    var opens = 0
    config.apps.forEach { a ->
      val d = history.sum(a.packageName, today, today + 1)
      ms += d.foregroundMs
      opens += d.opens
    }
    ms to opens
  }

  val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
  Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    topBar = {
      // One row: the app name on the left, settings on the right (no tall collapsing header).
      TopAppBar(
        title = { Text(stringResource(R.string.home_title)) },
        actions = {
          IconButton(onClick = onSettings) {
            Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.action_settings))
          }
        },
        scrollBehavior = scrollBehavior,
      )
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = onAdd,
        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
        text = { Text(stringResource(R.string.home_add_app)) },
      )
    },
  ) { innerPadding ->
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      LazyColumn(
        modifier = Modifier
          .widthIn(max = 720.dp)
          .fillMaxSize()
          .consumeWindowInsets(innerPadding),
        // Extra bottom space so the FAB never covers the last row.
        contentPadding = PaddingValues(
          top = innerPadding.calculateTopPadding(),
          bottom = innerPadding.calculateBottomPadding() + 96.dp,
        ),
      ) {
        item(key = "status", contentType = "status") {
          StatusCard(
            masterEnabled = config.settings.masterEnabled,
            pausedUntil = config.settings.pausedUntil,
            requiredOk = permissions.requiredGranted,
            batteryOk = permissions.batteryUnrestricted,
            liveOk = !permissions.notifications || permissions.liveUpdates,
            running = running || config.apps.none { it.enabled },
            onMasterChange = vm::setMasterEnabled,
            onPause = vm::pauseUntil,
            onResume = vm::resume,
            onFix = onGuide,
          )
        }
        // With no apps there is nothing to summarize: hiding the card also lifts the empty
        // state above the "新增 App" button.
        if (config.apps.isNotEmpty()) item(key = "today", contentType = "today") {
          TodayCard(
            usage = resources.formatDuration(summary.first),
            opens = stringResource(R.string.times_count, summary.second),
          )
        }
        item(key = "header", contentType = "header") {
          SectionHeader(stringResource(R.string.home_list_title), supporting = stringResource(R.string.home_list_desc))
        }
        if (config.apps.isEmpty()) {
          item(key = "empty", contentType = "empty") { EmptyState() }
        } else {
          items(config.apps, key = { it.packageName }, contentType = { "app" }) { app ->
            val d = history.sum(app.packageName, today, today + 1)
            AppRow(
              app = app,
              summary = stringResource(R.string.home_app_summary, resources.formatDuration(d.foregroundMs), d.opens),
              selected = app.packageName == selected,
              onClick = { onOpenApp(app.packageName) },
              onToggle = { vm.setAppEnabled(app.packageName, it) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun StatusCard(
  masterEnabled: Boolean,
  pausedUntil: Long,
  requiredOk: Boolean,
  batteryOk: Boolean,
  liveOk: Boolean,
  running: Boolean,
  onMasterChange: (Boolean) -> Unit,
  onPause: (Long) -> Unit,
  onResume: () -> Unit,
  onFix: () -> Unit,
) {
  val context = LocalContext.current
  // Re-evaluates exactly when the pause ends, so the card flips back without a refresh.
  val now by produceState(System.currentTimeMillis(), pausedUntil) {
    val wait = pausedUntil - value
    if (wait > 0) {
      delay(wait)
      value = System.currentTimeMillis()
    }
  }
  val paused = masterEnabled && now < pausedUntil
  var choosePause by rememberSaveable { mutableStateOf(false) }
  val scheme = MaterialTheme.colorScheme
  data class Look(val icon: ImageVector, val container: Color, val content: Color, val title: String, val body: String, val fix: Boolean)
  val look = when {
    !masterEnabled -> Look(Icons.Filled.Info, scheme.surfaceContainerHigh, scheme.onSurface, stringResource(R.string.home_status_paused), stringResource(R.string.home_status_paused_desc), false)
    paused -> Look(
      Icons.Filled.Info, scheme.secondaryContainer, scheme.onSecondaryContainer,
      stringResource(R.string.pause_active_title),
      stringResource(R.string.pause_active_desc, DateFormat.getTimeFormat(context).format(Date(pausedUntil))),
      false,
    )
    !requiredOk || !running -> Look(Icons.Filled.Warning, scheme.errorContainer, scheme.onErrorContainer, stringResource(R.string.home_status_problem), stringResource(R.string.home_status_problem_desc), true)
    !batteryOk -> Look(Icons.Filled.Warning, scheme.tertiaryContainer, scheme.onTertiaryContainer, stringResource(R.string.home_status_battery), stringResource(R.string.home_status_battery_desc), true)
    !liveOk -> Look(Icons.Filled.Info, scheme.tertiaryContainer, scheme.onTertiaryContainer, stringResource(R.string.home_status_live), stringResource(R.string.home_status_live_desc), true)
    else -> Look(Icons.Filled.CheckCircle, scheme.primaryContainer, scheme.onPrimaryContainer, stringResource(R.string.home_status_ok), stringResource(R.string.home_status_ok_desc), false)
  }
  Surface(
    color = look.container,
    contentColor = look.content,
    shape = MaterialTheme.shapes.large,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
  ) {
    Column {
      Row(
        Modifier
          .then(if (look.fix) Modifier.clickable(onClick = onFix) else Modifier)
          .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(look.icon, contentDescription = null, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
          Text(look.title, style = MaterialTheme.typography.titleMedium)
          Text(look.body, style = MaterialTheme.typography.bodyMedium)
        }
      }
      HorizontalDivider(color = look.content.copy(alpha = 0.12f))
      val itemColors = ListItemDefaults.colors(
        containerColor = Color.Transparent,
        headlineColor = look.content,
        supportingColor = look.content,
      )
      if (masterEnabled) {
        if (paused) {
          ListItem(
            headlineContent = { Text(stringResource(R.string.pause_title)) },
            trailingContent = {
              // A tonal button would vanish into the secondaryContainer card; a filled primary button stands out.
              Button(onClick = onResume) { Text(stringResource(R.string.pause_resume_now)) }
            },
            colors = itemColors,
          )
        } else {
          ListItem(
            headlineContent = { Text(stringResource(R.string.pause_title)) },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            colors = itemColors,
            modifier = Modifier.clickable { choosePause = true },
          )
        }
      }
      ListItem(
        headlineContent = { Text(stringResource(R.string.home_master_switch)) },
        trailingContent = { Switch(checked = masterEnabled, onCheckedChange = null) },
        colors = itemColors,
        modifier = Modifier.clickable(role = Role.Switch) { onMasterChange(!masterEnabled) },
      )
    }
  }

  if (choosePause) {
    PauseDialog(
      onDismiss = { choosePause = false },
      onPick = { until ->
        choosePause = false
        onPause(until)
      },
    )
  }
}

private val PAUSE_MINUTES = listOf(30, 60, 120, 240)

@Composable
private fun PauseDialog(onDismiss: () -> Unit, onPick: (Long) -> Unit) {
  val resources = LocalResources.current
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.pause_dialog_title)) },
    text = {
      Column {
        Text(stringResource(R.string.pause_dialog_desc), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        PAUSE_MINUTES.forEach { minutes ->
          val label = if (minutes < 60) resources.getString(R.string.minutes_short, minutes)
          else resources.getString(R.string.hours_only, minutes / 60)
          ListItem(
            headlineContent = { Text(label) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { onPick(System.currentTimeMillis() + minutes * 60_000L) },
          )
        }
        ListItem(
          headlineContent = { Text(stringResource(R.string.pause_until_tonight)) },
          colors = ListItemDefaults.colors(containerColor = Color.Transparent),
          modifier = Modifier.clickable { onPick(endOfToday()) },
        )
      }
    },
    confirmButton = {},
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  )
}

private fun endOfToday(): Long = Calendar.getInstance().apply {
  add(Calendar.DAY_OF_YEAR, 1)
  set(Calendar.HOUR_OF_DAY, 0)
  set(Calendar.MINUTE, 0)
  set(Calendar.SECOND, 0)
  set(Calendar.MILLISECOND, 0)
}.timeInMillis

@Composable
private fun TodayCard(usage: String, opens: String) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    shape = MaterialTheme.shapes.large,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
  ) {
    Column(Modifier.padding(20.dp)) {
      Text(stringResource(R.string.home_today), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
      Spacer(Modifier.height(12.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LabeledValue(stringResource(R.string.home_today_usage), usage, Modifier.weight(1f))
        LabeledValue(stringResource(R.string.home_today_opens), opens, Modifier.weight(1f))
      }
    }
  }
}

@Composable
private fun AppRow(
  app: LimitedApp,
  summary: String,
  selected: Boolean,
  onClick: () -> Unit,
  onToggle: (Boolean) -> Unit,
) {
  val label = rememberAppLabel(app.packageName)
  val scheme = MaterialTheme.colorScheme
  Surface(
    color = if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow,
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
    onClick = onClick,
  ) {
    ListItem(
      leadingContent = { AppIcon(app.packageName, size = 44.dp) },
      headlineContent = { Text(label, maxLines = 1) },
      supportingContent = { Text(summary) },
      trailingContent = { Switch(checked = app.enabled, onCheckedChange = onToggle) },
      colors = if (selected) {
        ListItemDefaults.colors(
          containerColor = Color.Transparent,
          headlineColor = scheme.onSecondaryContainer,
          supportingColor = scheme.onSecondaryContainer,
        )
      } else {
        ListItemDefaults.colors(containerColor = Color.Transparent)
      },
    )
  }
}

@Composable
private fun EmptyState() {
  Column(
    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(88.dp)) {
      Box(contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_glyph), contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
      }
    }
    Spacer(Modifier.height(20.dp))
    Text(stringResource(R.string.home_empty_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Text(
      stringResource(R.string.home_empty_desc),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
  }
}

/** Right-hand pane on large screens before an app is chosen. */
@Composable
fun DetailPlaceholder() {
  Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Icon(painterResource(R.drawable.ic_glyph), contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
      Spacer(Modifier.height(12.dp))
      Text(stringResource(R.string.home_detail_placeholder), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}
