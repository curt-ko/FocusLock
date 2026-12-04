package tw.focuslock.app.data

import android.util.Log
import androidx.core.util.AtomicFile
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The app's only persistent state: two small JSON files in private storage.
 *
 * Everything is held in memory as [StateFlow]s, so the UI and the monitor service read it
 * without I/O. Loading and (debounced) saving happen on [Dispatchers.IO], never on the main
 * thread.
 */
class FocusLockStore(dir: File, private val scope: CoroutineScope) {

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
  }
  private val configFile = AtomicFile(File(dir, "config.json"))
  private val sessionsFile = AtomicFile(File(dir, "sessions.json"))
  private val sessionsSerializer = ListSerializer(SessionRecord.serializer())

  private val _loaded = MutableStateFlow(false)
  val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

  private val _config = MutableStateFlow(Config())
  val config: StateFlow<Config> = _config.asStateFlow()

  private val _sessions = MutableStateFlow<List<SessionRecord>>(emptyList())
  val sessions: StateFlow<List<SessionRecord>> = _sessions.asStateFlow()

  init {
    scope.launch(Dispatchers.IO) {
      _config.value = read(configFile, Config.serializer()) ?: Config()
      _sessions.value = read(sessionsFile, sessionsSerializer).orEmpty()
      _loaded.value = true
      launch { persist(_config, configFile, Config.serializer()) }
      launch { persist(_sessions, sessionsFile, sessionsSerializer) }
    }
  }

  suspend fun awaitLoaded() {
    loaded.first { it }
  }

  fun updateConfig(transform: (Config) -> Config) = _config.update(transform)

  fun updateSettings(transform: (AppSettings) -> AppSettings) =
    _config.update { it.copy(settings = transform(it.settings)) }

  fun addApps(packageNames: Collection<String>) = _config.update { config ->
    val existing = config.apps.mapTo(HashSet()) { it.packageName }
    config.copy(apps = config.apps + packageNames.filterNot { it in existing }.map { LimitedApp(it) })
  }

  fun removeApp(packageName: String) =
    _config.update { c -> c.copy(apps = c.apps.filterNot { it.packageName == packageName }) }

  fun updateApp(packageName: String, transform: (LimitedApp) -> LimitedApp) = _config.update { c ->
    c.copy(apps = c.apps.map { if (it.packageName == packageName) transform(it) else it })
  }

  fun addSession(record: SessionRecord) = _sessions.update { list ->
    // Keep 35 days: enough for "this week vs last week" with room to spare.
    val cutoff = record.endedAt - RETENTION_MS
    (list.filter { it.endedAt >= cutoff } + record)
  }

  @OptIn(FlowPreview::class)
  private suspend fun <T> persist(flow: StateFlow<T>, file: AtomicFile, serializer: KSerializer<T>) {
    // drop(1): the value just loaded is already on disk.
    flow.drop(1).debounce(SAVE_DEBOUNCE_MS).collect { value -> write(file, serializer, value) }
  }

  private fun <T> read(file: AtomicFile, serializer: KSerializer<T>): T? = try {
    if (!file.baseFile.exists()) null
    else json.decodeFromString(serializer, file.readFully().decodeToString())
  } catch (e: Exception) {
    Log.w(TAG, "Could not read ${file.baseFile.name}", e)
    null
  }

  private fun <T> write(file: AtomicFile, serializer: KSerializer<T>, value: T) {
    val stream = try {
      file.startWrite()
    } catch (e: IOException) {
      Log.w(TAG, "Could not open ${file.baseFile.name}", e)
      return
    }
    try {
      stream.write(json.encodeToString(serializer, value).encodeToByteArray())
      file.finishWrite(stream)
    } catch (e: IOException) {
      file.failWrite(stream)
      Log.w(TAG, "Could not write ${file.baseFile.name}", e)
    }
  }

  private companion object {
    const val TAG = "FocusLockStore"
    const val SAVE_DEBOUNCE_MS = 400L
    const val RETENTION_MS = 35L * 24 * 60 * 60 * 1000
  }
}
