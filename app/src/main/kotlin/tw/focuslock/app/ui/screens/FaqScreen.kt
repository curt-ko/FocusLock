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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import tw.focuslock.app.R

private val FAQ = listOf(
  R.string.faq_q1 to R.string.faq_a1,
  R.string.faq_q7 to R.string.faq_a7,
  R.string.faq_q2 to R.string.faq_a2,
  R.string.faq_q3 to R.string.faq_a3,
  R.string.faq_q4 to R.string.faq_a4,
  R.string.faq_q5 to R.string.faq_a5,
  R.string.faq_q6 to R.string.faq_a6,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaqScreen(onBack: () -> Unit) {
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.faq_title)) },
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
          .padding(vertical = 8.dp),
      ) {
        FAQ.forEach { (q, a) ->
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(),
          ) {
            Column(Modifier.padding(20.dp)) {
              Text(stringResource(q), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
              Spacer(Modifier.height(6.dp))
              Text(stringResource(a), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
        }
      }
    }
  }
}
