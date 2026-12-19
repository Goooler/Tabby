package com.github.kr328.clash.log.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.logs
import com.github.kr328.clash.common.tap_to_start
import com.github.kr328.clash.log.Res
import com.github.kr328.clash.log.delete_all_logs
import com.github.kr328.clash.log.history
import com.github.kr328.clash.log.model.LogFile
import com.github.kr328.clash.log.tabby_logcat
import com.github.kr328.clash.ui.component.SizeSpacer
import com.github.kr328.clash.ui.component.TabbyScaffold
import com.github.kr328.clash.ui.icon.BaselineAdb
import com.github.kr328.clash.ui.icon.BaselineClearAll
import com.github.kr328.clash.ui.icon.TabbyIcons
import com.github.kr328.clash.ui.theme.tabbyDimens
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LogsContent(
  logs: List<LogFile>,
  formatDate: (Long) -> String,
  onDeleteAllConfirm: () -> Unit,
  onStartLogcat: () -> Unit,
  onOpenFile: (LogFile) -> Unit,
  modifier: Modifier = Modifier,
) {
  TabbyScaffold(
    modifier = modifier,
    title = stringResource(CommonRes.string.logs),
    actions = {
      IconButton(onClick = onDeleteAllConfirm) {
        Icon(
          imageVector = TabbyIcons.BaselineClearAll,
          contentDescription = stringResource(Res.string.delete_all_logs),
        )
      }
    },
  ) { innerPadding ->
    val dimens = tabbyDimens

    LazyColumn(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      item {
        LogsActionItem(
          title = stringResource(Res.string.tabby_logcat),
          summary = stringResource(CommonRes.string.tap_to_start),
          icon = TabbyIcons.BaselineAdb,
          onClick = onStartLogcat,
        )
      }
      item { HorizontalDivider() }
      item {
        Text(
          text = stringResource(Res.string.history),
          color = MaterialTheme.colorScheme.primary,
          modifier =
            Modifier.fillMaxWidth()
              .padding(
                start = dimens.itemHeaderComponentSize + dimens.itemHeaderMargin * 2,
                end = dimens.settingsItemEndPadding,
                top = dimens.itemPaddingVertical,
                bottom = dimens.itemPaddingVertical,
              ),
        )
      }
      items(items = logs, key = LogFile::fileName) { file ->
        LogsActionItem(
          title = file.fileName,
          summary = formatDate(file.created),
          onClick = { onOpenFile(file) },
        )
      }
    }
  }
}

@Composable
private fun LogsActionItem(
  title: String,
  summary: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
) {
  val dimens = tabbyDimens
  val headerLayoutWidth = dimens.itemHeaderComponentSize + dimens.itemHeaderMargin * 2
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .padding(end = dimens.settingsItemEndPadding),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier.size(width = headerLayoutWidth, height = dimens.itemMinHeight),
      contentAlignment = Alignment.Center,
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          modifier = Modifier.size(dimens.itemHeaderComponentSize),
        )
      }
    }

    Column(
      modifier = Modifier.heightIn(min = dimens.itemMinHeight),
      verticalArrangement = Arrangement.Center,
    ) {
      Text(text = title)
      SizeSpacer(dimens.itemTextMargin)
      Text(text = summary, style = MaterialTheme.typography.bodyMedium)
    }
  }
}
