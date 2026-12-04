package tw.focuslock.app.ui.screens

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tw.focuslock.app.BuildConfig
import tw.focuslock.app.R
import tw.focuslock.app.data.DEFAULT_PRESETS
import tw.focuslock.app.data.MAX_LIMIT_MINUTES
import tw.focuslock.app.ui.MainViewModel
import tw.focuslock.app.ui.components.SectionHeader
import tw.focuslock.app.util.AppLanguage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit, onGuide: () -> Unit, onFaq: () -> Unit) {
  val config by vm.config.collectAsStateWithLifecycle()
  val settings = config.settings
  var showPrivacy by rememberSaveable { mutableStateOf(false) }
  var editPresets by rememberSaveable { mutableStateOf(false) }
  var pickLanguage by rememberSaveable { mutableStateOf(false) }
  val context = LocalContext.current
  val language = remember { AppLanguage.current(context) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.settings_title)) },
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
        SectionHeader(stringResource(R.string.settings_section_general))
        Group {
          NavItem(stringResource(R.string.settings_language), languageName(language)) { pickLanguage = true }
        }

        SectionHeader(stringResource(R.string.settings_section_time))
        Group {
          NavItem(
            stringResource(R.string.settings_presets),
            stringResource(R.string.settings_presets_desc, settings.quickChoices.joinToString(stringResource(R.string.list_separator)), settings.defaultChoice),
          ) { editPresets = true }
        }

        SectionHeader(stringResource(R.string.settings_section_personal))
        Group {
          SwitchItem(
            title = stringResource(R.string.settings_vibrate),
            body = stringResource(R.string.settings_vibrate_desc),
            checked = settings.vibrate,
            onChange = vm::setVibrate,
          )
        }

        SectionHeader(stringResource(R.string.settings_section_system))
        Group {
          NavItem(stringResource(R.string.settings_permissions), stringResource(R.string.settings_permissions_desc), onGuide)
          NavItem(stringResource(R.string.settings_samsung_guide), stringResource(R.string.settings_samsung_guide_desc), onGuide)
        }

        SectionHeader(stringResource(R.string.settings_section_about))
        Group {
          NavItem(stringResource(R.string.settings_privacy), null) { showPrivacy = true }
          NavItem(stringResource(R.string.settings_faq), null, onFaq)
          ListItem(
            headlineContent = { Text(stringResource(R.string.settings_version)) },
            supportingContent = { Text(stringResource(R.string.app_slogan)) },
            trailingContent = { Text(BuildConfig.VERSION_NAME) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
          )
          ListItem(
            headlineContent = { Text(stringResource(R.string.settings_credit)) },
            supportingContent = { Text(stringResource(R.string.settings_credit_body)) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
          )
        }
      }
    }
  }

  if (editPresets) {
    PresetsDialog(
      initial = settings.quickChoices,
      initialDefault = settings.defaultChoice,
      onDismiss = { editPresets = false },
      onSave = { presets, default ->
        vm.setPresets(presets, default)
        editPresets = false
      },
    )
  }

  if (pickLanguage) {
    val activity = LocalActivity.current
    LanguageDialog(
      selected = language,
      onDismiss = { pickLanguage = false },
      onPick = { choice ->
        pickLanguage = false
        activity?.let { AppLanguage.set(it, choice) }
      },
    )
  }

  if (showPrivacy) {
    AlertDialog(
      onDismissRequest = { showPrivacy = false },
      title = { Text(stringResource(R.string.settings_privacy)) },
      text = { Text(stringResource(R.string.settings_privacy_body)) },
      confirmButton = { TextButton(onClick = { showPrivacy = false }) { Text(stringResource(R.string.action_ok)) } },
    )
  }
}

@Composable
private fun Group(content: @Composable () -> Unit) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    shape = MaterialTheme.shapes.large,
    modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
  ) {
    Column { content() }
  }
}

@Composable
private fun NavItem(title: String, body: String?, onClick: () -> Unit) {
  ListItem(
    headlineContent = { Text(title) },
    supportingContent = body?.let { { Text(it) } },
    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier.clickable(onClick = onClick),
  )
}

@Composable
private fun languageName(choice: AppLanguage.Choice): String = stringResource(
  when (choice) {
    AppLanguage.Choice.SYSTEM -> R.string.language_system
    AppLanguage.Choice.ZH_TW -> R.string.language_zh_tw
    AppLanguage.Choice.EN -> R.string.language_en
  },
)

/** Follow the phone, or always use Traditional Chinese or English. */
@Composable
private fun LanguageDialog(
  selected: AppLanguage.Choice,
  onDismiss: () -> Unit,
  onPick: (AppLanguage.Choice) -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.settings_language)) },
    text = {
      Column(Modifier.selectableGroup()) {
        AppLanguage.Choice.entries.forEach { choice ->
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
              .fillMaxWidth()
              .selectable(selected = choice == selected, role = Role.RadioButton) { onPick(choice) }
              .padding(vertical = 4.dp),
          ) {
            RadioButton(selected = choice == selected, onClick = null)
            Text(languageName(choice), Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp))
          }
        }
      }
    },
    confirmButton = {},
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  )
}

/** Edit the three quick choices of the "how long?" panel and pick which one is preselected. */
@Composable
private fun PresetsDialog(
  initial: List<Int>,
  initialDefault: Int,
  onDismiss: () -> Unit,
  onSave: (List<Int>, Int) -> Unit,
) {
  val start = (initial + DEFAULT_PRESETS).distinct().take(PRESET_COUNT)
  val values = rememberSaveable(saver = listSaver(save = { it.toList() }, restore = { it.toMutableStateList() })) {
    start.map(Int::toString).toMutableStateList()
  }
  var defaultIndex by rememberSaveable { mutableIntStateOf(start.indexOf(initialDefault).coerceAtLeast(0)) }
  val parsed = values.map { it.toIntOrNull() }
  val valid = parsed.all { it != null && it in 1..MAX_LIMIT_MINUTES } && parsed.distinct().size == parsed.size

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.settings_presets)) },
    text = {
      Column {
        Text(stringResource(R.string.settings_presets_dialog_desc), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        values.forEachIndexed { i, value ->
          val defaultLabel = stringResource(R.string.settings_presets_default_a11y)
          Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
              selected = defaultIndex == i,
              onClick = { defaultIndex = i },
              modifier = Modifier.semantics { contentDescription = defaultLabel },
            )
            OutlinedTextField(
              value = value,
              onValueChange = { v -> values[i] = v.filter(Char::isDigit).take(3) },
              singleLine = true,
              suffix = { Text(stringResource(R.string.overlay_custom_suffix)) },
              isError = parsed[i].let { it == null || it !in 1..MAX_LIMIT_MINUTES },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
              modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            )
          }
        }
        if (!valid) {
          Text(
            stringResource(R.string.settings_presets_error),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 4.dp),
          )
        }
        TextButton(onClick = {
          DEFAULT_PRESETS.forEachIndexed { i, m -> values[i] = m.toString() }
          defaultIndex = 0
        }) { Text(stringResource(R.string.settings_presets_reset)) }
      }
    },
    confirmButton = {
      TextButton(
        enabled = valid,
        onClick = { onSave(parsed.map { it!! }, parsed[defaultIndex]!!) },
      ) { Text(stringResource(R.string.action_save)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  )
}

private const val PRESET_COUNT = 3
