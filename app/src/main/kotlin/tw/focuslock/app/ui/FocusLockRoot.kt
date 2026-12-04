package tw.focuslock.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.serialization.Serializable
import tw.focuslock.app.app
import tw.focuslock.app.ui.screens.AppDetailScreen
import tw.focuslock.app.ui.screens.AppPickerScreen
import tw.focuslock.app.ui.screens.DetailPlaceholder
import tw.focuslock.app.ui.screens.FaqScreen
import tw.focuslock.app.ui.screens.GuideScreen
import tw.focuslock.app.ui.screens.HomeScreen
import tw.focuslock.app.ui.screens.OnboardingScreen
import tw.focuslock.app.ui.screens.SettingsScreen
import tw.focuslock.app.ui.theme.FocusLockTheme

@Serializable data object HomeKey : NavKey
@Serializable data class DetailKey(val packageName: String) : NavKey
@Serializable data object PickerKey : NavKey
@Serializable data object SettingsKey : NavKey
@Serializable data object GuideKey : NavKey
@Serializable data object FaqKey : NavKey

@Composable
fun FocusLockRoot() {
  val app = LocalContext.current.app
  val vm: MainViewModel = viewModel { MainViewModel(app) }
  LifecycleResumeEffect(vm) {
    vm.refresh()
    onPauseOrDispose { }
  }
  val loaded by vm.loaded.collectAsStateWithLifecycle()
  val config by vm.config.collectAsStateWithLifecycle()

  FocusLockTheme {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
      // Conditional navigation: first run shows onboarding, then the main flow.
      Crossfade(
        targetState = when {
          !loaded -> RootState.Loading
          !config.settings.onboardingDone -> RootState.Onboarding
          else -> RootState.Main
        },
        label = "root",
      ) { state ->
        when (state) {
          RootState.Loading -> Box(Modifier.fillMaxSize())
          RootState.Onboarding -> OnboardingScreen(vm)
          RootState.Main -> MainNavigation(vm)
        }
      }
    }
  }
}

private enum class RootState { Loading, Onboarding, Main }

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun MainNavigation(vm: MainViewModel) {
  val backStack: NavBackStack<NavKey> = rememberNavBackStack(HomeKey)
  // List-detail: on an unfolded Galaxy Z Fold or a tablet the app list and the selected app's
  // details sit side by side; on a phone they are separate screens.
  val listDetail = rememberListDetailSceneStrategy<NavKey>()

  fun open(key: NavKey) {
    // Replace an open detail instead of stacking details on top of each other.
    if (key is DetailKey) backStack.removeAll { it is DetailKey }
    backStack.add(key)
  }

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    sceneStrategy = listDetail,
    entryDecorators = listOf(
      rememberSaveableStateHolderNavEntryDecorator(),
      rememberViewModelStoreNavEntryDecorator(),
    ),
    entryProvider = entryProvider {
      entry<HomeKey>(
        metadata = ListDetailSceneStrategy.listPane(detailPlaceholder = { DetailPlaceholder() }),
      ) {
        HomeScreen(
          vm = vm,
          selected = (backStack.lastOrNull() as? DetailKey)?.packageName,
          onOpenApp = { open(DetailKey(it)) },
          onAdd = { open(PickerKey) },
          onSettings = { open(SettingsKey) },
          onGuide = { open(GuideKey) },
        )
      }
      entry<DetailKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
        AppDetailScreen(vm = vm, packageName = key.packageName, onBack = { backStack.removeLastOrNull() })
      }
      entry<PickerKey> {
        AppPickerScreen(
          vm = vm,
          onBack = { backStack.removeLastOrNull() },
          onDone = { picked ->
            vm.addApps(picked)
            backStack.removeLastOrNull()
          },
        )
      }
      entry<SettingsKey> {
        SettingsScreen(
          vm = vm,
          onBack = { backStack.removeLastOrNull() },
          onGuide = { open(GuideKey) },
          onFaq = { open(FaqKey) },
        )
      }
      entry<GuideKey> { GuideScreen(vm = vm, onBack = { backStack.removeLastOrNull() }) }
      entry<FaqKey> { FaqScreen(onBack = { backStack.removeLastOrNull() }) }
    },
  )
}
