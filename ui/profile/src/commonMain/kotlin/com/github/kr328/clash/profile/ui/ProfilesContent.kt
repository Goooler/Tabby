package com.github.kr328.clash.profile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.delete
import com.github.kr328.clash.common.external
import com.github.kr328.clash.common.file
import com.github.kr328.clash.common.more
import com.github.kr328.clash.common.new_profile
import com.github.kr328.clash.common.profiles
import com.github.kr328.clash.common.url
import com.github.kr328.clash.profile.Res
import com.github.kr328.clash.profile.duplicate
import com.github.kr328.clash.profile.edit
import com.github.kr328.clash.profile.encrypted_profile_unsupported
import com.github.kr328.clash.profile.format_type_unsaved
import com.github.kr328.clash.profile.model.Profile
import com.github.kr328.clash.profile.update
import com.github.kr328.clash.profile.update_all
import com.github.kr328.clash.profile.util.elapsedIntervalString
import com.github.kr328.clash.ui.component.Spacer
import com.github.kr328.clash.ui.component.TabbyScaffold
import com.github.kr328.clash.ui.icon.BaselineAdd
import com.github.kr328.clash.ui.icon.BaselineContentCopy
import com.github.kr328.clash.ui.icon.BaselineEdit
import com.github.kr328.clash.ui.icon.BaselineMoreVert
import com.github.kr328.clash.ui.icon.BaselineSync
import com.github.kr328.clash.ui.icon.BaselineUpdate
import com.github.kr328.clash.ui.icon.OutlineDelete
import com.github.kr328.clash.ui.icon.TabbyIcons
import com.github.kr328.clash.ui.theme.tabbyDimens
import me.saket.bytesize.binaryBytes
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ProfilesContent(
  snackbarHostState: SnackbarHostState,
  formatDate: (Long) -> String,
  profiles: List<Profile>,
  allUpdating: Boolean,
  hasUpdatableProfile: Boolean,
  currentTime: Long,
  onUpdateAll: () -> Unit,
  onCreate: () -> Unit,
  onActivate: (Profile) -> Unit,
  onUpdate: (Profile) -> Unit,
  onEdit: (Profile) -> Unit,
  onDuplicate: (Profile) -> Unit,
  onDelete: (Profile) -> Unit,
  modifier: Modifier = Modifier,
) {
  var menuProfile by remember { mutableStateOf<Profile?>(null) }

  menuProfile?.let { profile ->
    ModalBottomSheet(
      sheetState =
        rememberBottomSheetState(
          initialValue = SheetValue.Hidden,
          enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
      onDismissRequest = { menuProfile = null },
    ) {
      if (!profile.encrypted) {
        if (profile.canUpdate) {
          ProfilesMenuAction(
            icon = TabbyIcons.BaselineUpdate,
            text = stringResource(Res.string.update),
            onClick = {
              menuProfile = null
              onUpdate(profile)
            },
          )
        }
        ProfilesMenuAction(
          icon = TabbyIcons.BaselineEdit,
          text = stringResource(Res.string.edit),
          onClick = {
            menuProfile = null
            onEdit(profile)
          },
        )
        if (profile.imported) {
          ProfilesMenuAction(
            icon = TabbyIcons.BaselineContentCopy,
            text = stringResource(Res.string.duplicate),
            onClick = {
              menuProfile = null
              onDuplicate(profile)
            },
          )
        }
      }
      ProfilesMenuAction(
        icon = TabbyIcons.OutlineDelete,
        text = stringResource(CommonRes.string.delete),
        tint = MaterialTheme.colorScheme.error,
        onClick = {
          menuProfile = null
          onDelete(profile)
        },
      )
      Spacer(16.dp)
    }
  }

  TabbyScaffold(
    title = stringResource(CommonRes.string.profiles),
    modifier = modifier,
    snackbarHostState = snackbarHostState,
    actions = {
      if (hasUpdatableProfile) {
        IconButton(onClick = onUpdateAll, enabled = !allUpdating) {
          if (allUpdating) {
            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.5.dp)
          } else {
            Icon(
              imageVector = TabbyIcons.BaselineSync,
              contentDescription = stringResource(Res.string.update_all),
            )
          }
        }
      }
      IconButton(onClick = onCreate) {
        Icon(
          imageVector = TabbyIcons.BaselineAdd,
          contentDescription = stringResource(CommonRes.string.new_profile),
        )
      }
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentPadding = PaddingValues(vertical = 5.dp),
      verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
      items(items = profiles, key = Profile::uuid) { profile ->
        ProfileItem(
          formatDate = formatDate,
          profile = profile,
          currentTime = currentTime,
          onClick = { onActivate(profile) },
          onMenuClick = { menuProfile = profile },
        )
      }
    }
  }
}

@Composable
private fun ProfileItem(
  formatDate: (Long) -> String,
  profile: Profile,
  currentTime: Long,
  onClick: () -> Unit,
  onMenuClick: () -> Unit,
) {
  val dimens = tabbyDimens
  val itemMinHeight = dimens.itemMinHeight
  val itemHeaderMargin = dimens.itemHeaderMargin
  val itemTextMargin = dimens.itemTextMargin

  val profileTypeText =
    if (profile.encrypted) {
      stringResource(Res.string.encrypted_profile_unsupported)
    } else if (profile.pending) {
      stringResource(Res.string.format_type_unsaved, profile.type.text())
    } else {
      profile.type.text()
    }
  val showTraffic = profile.download >= 2 && profile.total > 1
  val usageText =
    if (showTraffic) {
      "${(profile.download + profile.upload).binaryBytes} / ${profile.total.binaryBytes}"
    } else {
      null
    }
  val progress =
    if (showTraffic) {
      ((profile.download + profile.upload).toDouble() / profile.total.toDouble() * 1000)
        .toInt()
        .coerceIn(0, 1000)
    } else {
      0
    }

  ElevatedCard(
    modifier = Modifier.fillMaxWidth().padding(horizontal = itemHeaderMargin, vertical = 5.dp),
    elevation = CardDefaults.elevatedCardElevation(defaultElevation = 10.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 0.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier = Modifier.size(width = 65.dp, height = itemMinHeight),
        contentAlignment = Alignment.Center,
      ) {
        RadioButton(selected = profile.active, onClick = null)
      }

      Column(modifier = Modifier.weight(1f).padding(vertical = dimens.itemPaddingVertical)) {
        Text(text = profile.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(itemTextMargin)
        Text(text = profileTypeText, style = MaterialTheme.typography.bodyMedium)
        usageText?.let {
          Spacer(4.dp)
          Text(text = it, style = MaterialTheme.typography.labelMedium)
        }
        if (profile.expire != 0L) {
          Spacer(4.dp)
          Text(text = formatDate(profile.expire), style = MaterialTheme.typography.labelMedium)
        }
        if (showTraffic) {
          Spacer(6.dp)
          LinearProgressIndicator(
            progress = { progress / 1000f },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }

      Text(
        text = (currentTime - profile.updatedAt).elapsedIntervalString(),
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(horizontal = 10.dp),
      )

      Box(
        modifier =
          Modifier.width(1.dp).height(itemMinHeight).background(MaterialTheme.colorScheme.outline),
      )

      IconButton(onClick = onMenuClick, modifier = Modifier.padding(horizontal = 4.dp)) {
        Icon(
          imageVector = TabbyIcons.BaselineMoreVert,
          contentDescription = stringResource(CommonRes.string.more),
        )
      }
    }
  }
}

@Composable
private fun ProfilesMenuAction(
  icon: ImageVector,
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  tint: Color = MaterialTheme.colorScheme.onSurface,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = tint,
      modifier = Modifier.size(24.dp),
    )
    Spacer(16.dp)
    Text(text = text, color = tint)
  }
}

@Composable
private fun Profile.Type.text(): String {
  val res =
    when (this) {
      File -> CommonRes.string.file
      Url -> CommonRes.string.url
      External -> CommonRes.string.external
    }
  return stringResource(res)
}
