package tw.focuslock.app

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import tw.focuslock.app.ui.FocusLockRoot
import tw.focuslock.app.util.AppLanguage

class MainActivity : ComponentActivity() {
  override fun attachBaseContext(base: Context) {
    super.attachBaseContext(AppLanguage.wrap(base))
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    // Edge to edge on every Android version, including One UI's gesture bar and
    // three-button navigation: Compose pads content with window insets.
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    if (!app.isMainProfile) {
      // Opened from a Dual Messenger / Secure Folder copy: that copy can't see or limit the
      // apps of the main profile, so point the user to the real one.
      Toast.makeText(this, R.string.profile_not_supported, Toast.LENGTH_LONG).show()
      finish()
      return
    }
    setContent { FocusLockRoot() }
  }
}
