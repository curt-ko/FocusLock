package tw.focuslock.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import tw.focuslock.app.R
import tw.focuslock.app.app
import tw.focuslock.app.data.AppCatalog
import tw.focuslock.app.data.InstalledApp
import tw.focuslock.app.ui.MainViewModel
import tw.focuslock.app.ui.components.AppIcon
import tw.focuslock.app.ui.components.SectionHeader

data class PickerLists(val suggested: List<InstalledApp>, val others: List<InstalledApp>)

/** Scoped to the picker entry: the app list is loaded once per visit, off the main thread. */
class PickerViewModel(private val catalog: AppCatalog) : ViewModel() {
  private val all = MutableStateFlow<List<InstalledApp>?>(null)
  private val _query = MutableStateFlow("")
  val query: StateFlow<String> = _query.asStateFlow()
  private val _selected = MutableStateFlow<Set<String>>(emptySet())
  val selected: StateFlow<Set<String>> = _selected.asStateFlow()

  val lists: StateFlow<PickerLists?> = combine(all, _query) { apps, q ->
    apps ?: return@combine null
    val filtered = if (q.isBlank()) apps
    else apps.filter { it.label.contains(q.trim(), ignoreCase = true) || it.packageName.contains(q.trim(), ignoreCase = true) }
    val suggestedSet = AppCatalog.SUGGESTED.toSet()
    val (suggested, others) = filtered.partition { it.packageName in suggestedSet }
    PickerLists(suggested, others)
  }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

  init {
    viewModelScope.launch { all.value = catalog.launchableApps(forceRefresh = true) }
  }

  fun setQuery(q: String) {
    _query.value = q
  }

  fun toggle(packageName: String) = _selected.update { if (packageName in it) it - packageName else it + packageName }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPickerScreen(vm: MainViewModel, onBack: () -> Unit, onDone: (Set<String>) -> Unit) {
  val context = LocalContext.current
  val picker: PickerViewModel = viewModel { PickerViewModel(context.app.catalog) }
  val config by vm.config.collectAsStateWithLifecycle()
  val lists by picker.lists.collectAsStateWithLifecycle()
  val query by picker.query.collectAsStateWithLifecycle()
  val selected by picker.selected.collectAsStateWithLifecycle()
  val added = remember(config.apps) { config.apps.mapTo(HashSet()) { it.packageName } }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.picker_title)) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
          }
        },
      )
    },
    bottomBar = {
      Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Box(
          // Sits above the gesture bar, and above the keyboard while searching.
          Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).padding(16.dp),
          contentAlignment = Alignment.Center,
        ) {
          Button(
            onClick = { onDone(selected) },
            enabled = selected.isNotEmpty(),
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().height(52.dp),
          ) {
            Text(
              if (selected.isEmpty()) stringResource(R.string.picker_confirm_none)
              else stringResource(R.string.picker_confirm, selected.size),
            )
          }
        }
      }
    },
  ) { innerPadding ->
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      Column(
        Modifier
          .widthIn(max = 720.dp)
          .fillMaxSize()
          .padding(top = innerPadding.calculateTopPadding()),
      ) {
        OutlinedTextField(
          value = query,
          onValueChange = picker::setQuery,
          placeholder = { Text(stringResource(R.string.action_search)) },
          leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
          trailingIcon = {
            if (query.isNotEmpty()) {
              IconButton(onClick = { picker.setQuery("") }) {
                Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.action_clear))
              }
            }
          },
          singleLine = true,
          shape = MaterialTheme.shapes.extraLarge,
          modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        val current = lists
        when {
          current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              CircularProgressIndicator()
              Text(stringResource(R.string.picker_loading), modifier = Modifier.padding(top = 12.dp))
            }
          }
          current.suggested.isEmpty() && current.others.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.TopCenter) {
            Text(stringResource(R.string.picker_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          else -> LazyColumn(
            modifier = Modifier.fillMaxSize().consumeWindowInsets(PaddingValues(top = innerPadding.calculateTopPadding())),
            contentPadding = PaddingValues(bottom = innerPadding.calculateBottomPadding() + 8.dp),
          ) {
            if (current.suggested.isNotEmpty()) {
              item(key = "h-suggested", contentType = "header") { SectionHeader(stringResource(R.string.picker_suggested)) }
              items(current.suggested, key = { "s-" + it.packageName }, contentType = { "app" }) { app ->
                PickRow(app, app.packageName in added, app.packageName in selected) { picker.toggle(app.packageName) }
              }
            }
            item(key = "h-all", contentType = "header") { SectionHeader(stringResource(R.string.picker_all)) }
            items(current.others, key = { it.packageName }, contentType = { "app" }) { app ->
              PickRow(app, app.packageName in added, app.packageName in selected) { picker.toggle(app.packageName) }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PickRow(app: InstalledApp, alreadyAdded: Boolean, checked: Boolean, onToggle: () -> Unit) {
  ListItem(
    leadingContent = { AppIcon(app.packageName, size = 40.dp) },
    headlineContent = { Text(app.label, maxLines = 1) },
    supportingContent = if (alreadyAdded) ({ Text(stringResource(R.string.picker_added)) }) else null,
    trailingContent = { Checkbox(checked = checked || alreadyAdded, onCheckedChange = null, enabled = !alreadyAdded) },
    modifier = Modifier.toggleable(
      value = checked || alreadyAdded,
      enabled = !alreadyAdded,
      role = Role.Checkbox,
      onValueChange = { onToggle() },
    ),
  )
}
