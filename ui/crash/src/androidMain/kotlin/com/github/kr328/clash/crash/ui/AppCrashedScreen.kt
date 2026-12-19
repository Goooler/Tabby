package com.github.kr328.clash.crash.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.kr328.clash.crash.vm.AppCrashedViewModel
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun AppCrashedScreen(
  modifier: Modifier = Modifier,
  viewModel: AppCrashedViewModel = koinViewModel(),
) {
  val logs by viewModel.logs.collectAsStateWithLifecycle()

  AppCrashedContent(modifier = modifier, logs = logs)
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun AppCrashedScreenPreview() {
  AppCrashedContent(
    logs =
      "04-20 10:10:10.000 I/App( 1234): App version: 2.0.0\n" +
        "04-20 10:10:10.100 E/App( 1234): java.lang.IllegalStateException: Example crash\n" +
        "    at com.example.app.MainActivity.onCreate(MainActivity.kt:42)\n" +
        "    at android.app.Activity.performCreate(Activity.java:9000)",
  )
}
