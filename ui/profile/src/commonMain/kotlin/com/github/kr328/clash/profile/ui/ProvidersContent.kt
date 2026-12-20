package com.github.kr328.clash.profile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.compatible
import com.github.kr328.clash.common.file
import com.github.kr328.clash.common.format_provider_type
import com.github.kr328.clash.common.http
import com.github.kr328.clash.common.inline
import com.github.kr328.clash.common.providers
import com.github.kr328.clash.common.proxy
import com.github.kr328.clash.common.rule
import com.github.kr328.clash.profile.Res
import com.github.kr328.clash.profile.model.Provider
import com.github.kr328.clash.profile.update
import com.github.kr328.clash.profile.update_all
import com.github.kr328.clash.profile.util.elapsedIntervalString
import com.github.kr328.clash.profile.vm.ProvidersViewModel.UiState.ProviderItemState
import com.github.kr328.clash.ui.component.Spacer
import com.github.kr328.clash.ui.component.TabbyScaffold
import com.github.kr328.clash.ui.icon.BaselineSwapVert
import com.github.kr328.clash.ui.icon.BaselineSync
import com.github.kr328.clash.ui.icon.TabbyIcons
import com.github.kr328.clash.ui.theme.tabbyDimens
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ProvidersContent(
  snackbarHostState: SnackbarHostState,
  providers: List<ProviderItemState>,
  currentTime: Long,
  onUpdateAll: () -> Unit,
  onUpdate: (Int, Provider) -> Unit,
  modifier: Modifier = Modifier,
) {
  TabbyScaffold(
    title = stringResource(CommonRes.string.providers),
    modifier = modifier,
    snackbarHostState = snackbarHostState,
    actions = {
      IconButton(onClick = onUpdateAll) {
        Icon(
          imageVector = TabbyIcons.BaselineSync,
          contentDescription = stringResource(Res.string.update_all),
        )
      }
    },
  ) { innerPadding ->
    LazyColumn(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      itemsIndexed(
        items = providers,
        key = { _, state -> "${state.provider.type}-${state.provider.name}" },
      ) { index, state ->
        ProviderItem(
          state = state,
          currentTime = currentTime,
          onUpdate = { onUpdate(index, state.provider) },
        )
      }
    }
  }
}

@Composable
private fun ProviderItem(state: ProviderItemState, currentTime: Long, onUpdate: () -> Unit) {
  val dimens = tabbyDimens
  val itemMinHeight = dimens.itemMinHeight
  val itemHeaderMargin = dimens.itemHeaderMargin
  val itemTextMargin = dimens.itemTextMargin

  val canUpdate = state.provider.vehicleType != Inline

  Row(
    modifier =
      Modifier.fillMaxWidth().heightIn(min = itemMinHeight).padding(start = itemHeaderMargin),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(text = state.provider.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Spacer(itemTextMargin)
      Text(text = state.provider.text(), style = MaterialTheme.typography.bodyMedium)
    }

    if (canUpdate) {
      Text(
        text = (currentTime - state.updatedAt).elapsedIntervalString(),
        modifier = Modifier.padding(end = 10.dp),
      )
      Box(
        modifier =
          Modifier.size(width = 1.dp, height = itemMinHeight)
            .background(MaterialTheme.colorScheme.outline),
      )
      IconButton(
        onClick = onUpdate,
        enabled = !state.updating,
        modifier = Modifier.padding(horizontal = 4.dp),
      ) {
        if (state.updating) {
          CircularProgressIndicator(modifier = Modifier.size(30.dp), strokeWidth = 2.dp)
        } else {
          Icon(
            imageVector = TabbyIcons.BaselineSwapVert,
            contentDescription = stringResource(Res.string.update),
          )
        }
      }
    }
  }
}

@Composable
private fun Provider.text(): String {
  val type =
    when (type) {
      Proxy -> stringResource(CommonRes.string.proxy)
      Rule -> stringResource(CommonRes.string.rule)
    }

  val vehicle =
    when (vehicleType) {
      HTTP -> stringResource(CommonRes.string.http)
      File -> stringResource(CommonRes.string.file)
      Inline -> stringResource(CommonRes.string.inline)
      Compatible -> stringResource(CommonRes.string.compatible)
    }

  return stringResource(CommonRes.string.format_provider_type, type, vehicle)
}
