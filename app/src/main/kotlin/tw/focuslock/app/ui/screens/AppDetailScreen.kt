package tw.focuslock.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import java.text.SimpleDateFormat
import java.util.Date
import tw.focuslock.app.R
import tw.focuslock.app.data.UsageStatsRepository
import tw.focuslock.app.ui.MainViewModel
import tw.focuslock.app.ui.components.AppIcon
import tw.focuslock.app.ui.components.LabeledValue
import tw.focuslock.app.ui.components.SectionHeader
import tw.focuslock.app.ui.components.rememberAppLabel
import tw.focuslock.app.util.formatDuration
import tw.focuslock.app.util.percentChange

private data class PeriodStats(
  val usageMs: Long,
  val opens: Int,
  val usageChange: Int?,
  val opensChange: Int?,
  val avgLimitMinutes: Int?,
  val avgSessionMs: Long?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(vm: MainViewModel, packageName: String, onBack: () -> Unit) {
  val config by vm.config.collectAsStateWithLifecycle()
  val history by vm.history.collectAsStateWithLifecycle()
  val sessions by vm.sessions.collectAsStateWithLifecycle()
  val app = config.app(packageName)
  val label = rememberAppLabel(packageName)
  val resources = LocalResources.current
  var period by rememberSaveable { mutableIntStateOf(0) } // 0 = today, 1 = this week
  var confirmRemove by rememberSaveable { mutableStateOf(false) }

  val stats = remember(history, sessions, packageName, period) {
    val days = history.days
    if (days == 0) return@remember null
    val today = days - 1
    val span = if (period == 0) 1 else UsageStatsRepository.daysIntoWeek(System.currentTimeMillis())
    val compareSpan = if (period == 0) 1 else 7
    val from = today - span + 1
    val current = history.sum(packageName, from, today + 1)
    val previous = history.sum(packageName, from - compareSpan, from)
    val periodStart = history.dayStarts[from.coerceAtLeast(0)]
    val inPeriod = sessions.filter { it.packageName == packageName && it.endedAt >= periodStart }
    PeriodStats(
      usageMs = current.foregroundMs,
      opens = current.opens,
      usageChange = percentChange(current.foregroundMs, previous.foregroundMs),
      opensChange = percentChange(current.opens.toLong(), previous.opens.toLong()),
      avgLimitMinutes = inPeriod.takeIf { it.isNotEmpty() }?.map { it.firstLimitMinutes }?.average()?.toInt(),
      avgSessionMs = inPeriod.takeIf { it.isNotEmpty() }?.map { it.usedMs }?.average()?.toLong(),
    )
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(label, maxLines = 1) },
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
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          AppIcon(packageName, size = 64.dp)
          Spacer(Modifier.height(8.dp))
          Text(label, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(16.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
          listOf(R.string.detail_tab_today, R.string.detail_tab_week).forEachIndexed { index, text ->
            SegmentedButton(
              selected = period == index,
              onClick = { period = index },
              shape = SegmentedButtonDefaults.itemShape(index, 2),
            ) { Text(stringResource(text)) }
          }
        }

        if (stats != null) {
          val compareLabel = stringResource(if (period == 0) R.string.detail_vs_yesterday else R.string.detail_vs_last_week)
          Card {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
              LabeledValue(
                stringResource(R.string.detail_usage_time),
                resources.formatDuration(stats.usageMs),
                Modifier.weight(1f),
                supporting = changeText(stats.usageChange, compareLabel),
              )
              LabeledValue(
                stringResource(R.string.detail_opens),
                stringResource(R.string.times_count, stats.opens),
                Modifier.weight(1f),
                supporting = changeText(stats.opensChange, compareLabel),
              )
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
              LabeledValue(
                stringResource(R.string.detail_avg_limit),
                stats.avgLimitMinutes?.let { stringResource(R.string.minutes_short, it) } ?: "—",
                Modifier.weight(1f),
              )
              LabeledValue(
                stringResource(R.string.detail_avg_session),
                stats.avgSessionMs?.let { resources.formatDuration(it) } ?: "—",
                Modifier.weight(1f),
              )
            }
          }

          SectionHeader(stringResource(R.string.detail_week_chart))
          val week = remember(history, packageName) {
            val all = history.of(packageName)
            val from = (all.size - 7).coerceAtLeast(0)
            (from until all.size).map { i -> history.dayStarts[i] to all[i].foregroundMs }
          }
          Card { WeekChart(week) }
        }

        if (app != null) {
          SectionHeader(stringResource(R.string.detail_lock_section))
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
          ) {
            Column {
              SwitchItem(
                title = stringResource(R.string.detail_enabled),
                body = stringResource(R.string.detail_enabled_desc),
                checked = app.enabled,
                onChange = { vm.setAppEnabled(packageName, it) },
              )
            }
          }
          Spacer(Modifier.height(24.dp))
          OutlinedButton(
            onClick = { confirmRemove = true },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(52.dp),
          ) {
            Icon(Icons.Filled.Delete, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.detail_remove))
          }
        }
        Text(
          stringResource(R.string.detail_stats_note),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        )
      }
    }
  }

  if (confirmRemove) {
    AlertDialog(
      onDismissRequest = { confirmRemove = false },
      title = { Text(stringResource(R.string.detail_remove_confirm_title, label)) },
      text = { Text(stringResource(R.string.detail_remove_confirm_body)) },
      confirmButton = {
        TextButton(onClick = {
          confirmRemove = false
          vm.removeApp(packageName)
          onBack()
        }) { Text(stringResource(R.string.detail_remove_action), color = MaterialTheme.colorScheme.error) }
      },
      dismissButton = {
        TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.action_cancel)) }
      },
    )
  }
}

@Composable
private fun changeText(change: Int?, compareLabel: String): String =
  if (change == null) stringResource(R.string.detail_no_compare)
  else "$compareLabel ${if (change > 0) "+" else ""}$change%"

@Composable
private fun Card(content: @Composable () -> Unit) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    shape = MaterialTheme.shapes.large,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
  ) {
    Column(Modifier.padding(20.dp)) { content() }
  }
}

@Composable
fun SwitchItem(title: String, body: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
  ListItem(
    headlineContent = { Text(title) },
    supportingContent = body?.let { { Text(it) } },
    trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier.clickable(role = Role.Switch) { onChange(!checked) },
  )
}

/** Seven bars, drawn in one Canvas (no per-bar composables). */
@Composable
private fun WeekChart(days: List<Pair<Long, Long>>) {
  val description = stringResource(R.string.detail_week_chart_desc)
  val barColor = MaterialTheme.colorScheme.primary
  val todayColor = MaterialTheme.colorScheme.tertiary
  val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
  val max = (days.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(60_000L)
  val locale = LocalConfiguration.current.locales[0]
  val labels = remember(days, locale) {
    val format = SimpleDateFormat("EEEEE", locale)
    days.map { format.format(Date(it.first)) }
  }
  Column(Modifier.semantics { contentDescription = description }) {
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
      if (days.isEmpty()) return@Canvas
      val slot = size.width / days.size
      val barWidth = slot * 0.42f
      val radius = CornerRadius(barWidth / 2, barWidth / 2)
      days.forEachIndexed { i, (_, ms) ->
        val left = i * slot + (slot - barWidth) / 2
        drawRoundRect(trackColor, Offset(left, 0f), Size(barWidth, size.height), radius)
        val h = (ms.toFloat() / max) * size.height
        if (h > 0f) {
          drawRoundRect(
            if (i == days.lastIndex) todayColor else barColor,
            Offset(left, size.height - h),
            Size(barWidth, h),
            radius,
          )
        }
      }
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth()) {
      labels.forEachIndexed { i, label ->
        // Today is marked by weight and color, never by color alone.
        val today = i == labels.lastIndex
        Text(
          label,
          style = MaterialTheme.typography.labelSmall,
          fontWeight = if (today) FontWeight.Bold else null,
          color = if (today) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}
