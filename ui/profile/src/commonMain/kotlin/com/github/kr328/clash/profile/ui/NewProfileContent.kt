package com.github.kr328.clash.profile.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.new_profile
import com.github.kr328.clash.profile.model.ProfileProvider
import com.github.kr328.clash.ui.component.SizeSpacer
import com.github.kr328.clash.ui.component.Spacer
import com.github.kr328.clash.ui.component.TabbyScaffold
import com.github.kr328.clash.ui.theme.tabbyDimens
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NewProfileContent(
  snackbarHostState: SnackbarHostState,
  providers: List<ProfileProvider>,
  onCreate: (ProfileProvider) -> Unit,
  onDetail: (ProfileProvider.External) -> Unit,
  modifier: Modifier = Modifier,
) {
  TabbyScaffold(
    title = stringResource(CommonRes.string.new_profile),
    modifier = modifier,
    snackbarHostState = snackbarHostState,
  ) { innerPadding ->
    LazyColumn(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      items(items = providers) { provider ->
        ProfileProviderItem(
          provider = provider,
          onClick = { onCreate(provider) },
          onLongClick = { if (provider is ProfileProvider.External) onDetail(provider) },
        )
      }
    }
  }
}

@Composable
private fun ProfileProviderItem(
  provider: ProfileProvider,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
) {

  val dimens = tabbyDimens
  val itemPaddingVertical = dimens.itemPaddingVertical
  val headerSize = dimens.itemHeaderComponentSize
  val headerMargin = dimens.itemHeaderMargin
  val textMargin = dimens.itemTextMargin
  val iconPainter =
    when (provider) {
      is ProfileProvider.BuiltIn -> rememberVectorPainter(provider.icon)
      is ProfileProvider.External -> provider.icon?.let { remember(it) { BitmapPainter(it) } }
    }
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .padding(vertical = itemPaddingVertical),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Spacer(headerMargin)
    if (iconPainter != null) {
      Icon(painter = iconPainter, contentDescription = null, modifier = Modifier.size(headerSize))
    } else {
      SizeSpacer(headerSize)
    }
    Spacer(headerMargin)
    Column {
      val nameText =
        when (provider) {
          is ProfileProvider.BuiltIn -> stringResource(provider.name)
          is ProfileProvider.External -> provider.name
        }
      val summaryText =
        when (provider) {
          is ProfileProvider.BuiltIn -> stringResource(provider.summary)
          is ProfileProvider.External -> provider.summary
        }
      Text(text = nameText, style = MaterialTheme.typography.bodyLarge)
      Text(
        text = summaryText,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = textMargin),
      )
    }
  }
}
