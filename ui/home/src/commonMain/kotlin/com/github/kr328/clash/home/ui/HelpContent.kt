package com.github.kr328.clash.home.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.copied
import com.github.kr328.clash.common.tabby
import com.github.kr328.clash.common.util.CONCORD_COMPATIBILITY
import com.github.kr328.clash.common.util.CONCORD_GITHUB
import com.github.kr328.clash.common.util.TABBY_GITHUB
import com.github.kr328.clash.home.Res
import com.github.kr328.clash.home.about
import com.github.kr328.clash.home.app_version
import com.github.kr328.clash.home.check_for_updates
import com.github.kr328.clash.home.concord
import com.github.kr328.clash.home.concord_compatibility
import com.github.kr328.clash.home.concord_version
import com.github.kr328.clash.home.document
import com.github.kr328.clash.home.help
import com.github.kr328.clash.home.ic_tabby_small
import com.github.kr328.clash.home.sources
import com.github.kr328.clash.home.vm.HelpViewModel
import com.github.kr328.clash.ui.component.TabbyScaffold
import com.github.kr328.clash.ui.icon.BaselineStack
import com.github.kr328.clash.ui.icon.BaselineUpdate
import com.github.kr328.clash.ui.icon.OutlineInfo
import com.github.kr328.clash.ui.icon.TabbyIcons
import kotlinx.coroutines.launch
import me.zhanghai.compose.preference.ProvidePreferenceLocals
import me.zhanghai.compose.preference.preference
import me.zhanghai.compose.preference.preferenceCategory
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun HelpContent(
  uiState: HelpViewModel.UiState,
  tips: AnnotatedString,
  copyVersion: suspend (String) -> Unit,
  onOpenLink: (String) -> Unit,
  onCheckForUpdates: () -> Unit,
  modifier: Modifier = Modifier,
  snackbarHostState: SnackbarHostState? = null,
) {
  val scope = rememberCoroutineScope()
  val messageCopied = stringResource(CommonRes.string.copied)

  val onCopyVersion: (String) -> Unit = { version ->
    scope.launch {
      copyVersion(version)
      snackbarHostState?.showSnackbar(message = messageCopied, withDismissAction = true)
    }
  }

  TabbyScaffold(
    title = stringResource(Res.string.help),
    modifier = modifier,
    snackbarHostState = snackbarHostState,
  ) { innerPadding ->
    ProvidePreferenceLocals {
      LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = innerPadding) {
        preference(
          key = "tips",
          title = {},
          summary = { Text(tips) },
          icon = { Icon(imageVector = TabbyIcons.OutlineInfo, contentDescription = null) },
        )
        preferenceCategory(
          key = "cat_document",
          title = { Text(stringResource(Res.string.document)) },
        )
        preference(
          key = "concord_compatibility",
          title = { Text(stringResource(Res.string.concord_compatibility)) },
          summary = { Text(CONCORD_COMPATIBILITY) },
          onClick = { onOpenLink(CONCORD_COMPATIBILITY) },
        )
        preferenceCategory(
          key = "cat_sources",
          title = { Text(stringResource(Res.string.sources)) },
        )
        preference(
          key = "concord",
          title = { Text(stringResource(Res.string.concord)) },
          summary = { Text(CONCORD_GITHUB) },
          onClick = { onOpenLink(CONCORD_GITHUB) },
        )
        preference(
          key = "tabby",
          title = { Text(stringResource(CommonRes.string.tabby)) },
          summary = { Text(TABBY_GITHUB) },
          onClick = { onOpenLink(TABBY_GITHUB) },
        )
        preferenceCategory(key = "cat_update", title = { Text(stringResource(Res.string.about)) })
        preference(
          key = "app_version",
          title = { Text(stringResource(Res.string.app_version)) },
          summary = { Text(uiState.appVersion) },
          icon = {
            Icon(
              painter = painterResource(Res.drawable.ic_tabby_small),
              contentDescription = null,
            )
          },
          modifier =
            Modifier.combinedClickable(
              onClick = {},
              onLongClick = { onCopyVersion(uiState.appVersion) },
            ),
        )
        preference(
          key = "concord_version",
          title = { Text(stringResource(Res.string.concord_version)) },
          summary = { Text(uiState.coreVersion) },
          icon = {
            Icon(
              imageVector = TabbyIcons.BaselineStack,
              contentDescription = null,
            )
          },
          modifier =
            Modifier.combinedClickable(
              onClick = {},
              onLongClick = { onCopyVersion(uiState.coreVersion) },
            ),
        )
        preference(
          key = "check_for_updates",
          title = { Text(stringResource(Res.string.check_for_updates)) },
          icon = {
            if (uiState.checkingForUpdates) {
              CircularProgressIndicator(modifier = Modifier.size(24.dp))
            } else {
              Icon(imageVector = TabbyIcons.BaselineUpdate, contentDescription = null)
            }
          },
          onClick = onCheckForUpdates,
        )
      }
    }
  }
}
