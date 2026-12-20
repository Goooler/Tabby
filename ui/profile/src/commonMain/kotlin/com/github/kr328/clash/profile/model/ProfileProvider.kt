package com.github.kr328.clash.profile.model

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.file
import com.github.kr328.clash.common.url
import com.github.kr328.clash.profile.Res
import com.github.kr328.clash.profile.import_from_file
import com.github.kr328.clash.profile.import_from_qr
import com.github.kr328.clash.profile.import_from_url
import com.github.kr328.clash.profile.qr
import com.github.kr328.clash.ui.icon.BaselineAttachFile
import com.github.kr328.clash.ui.icon.BaselineCloudDownload
import com.github.kr328.clash.ui.icon.BaselineQrCodeScanner
import com.github.kr328.clash.ui.icon.TabbyIcons
import org.jetbrains.compose.resources.StringResource

internal sealed interface ProfileProvider {
  sealed interface BuiltIn : ProfileProvider {
    val name: StringResource
    val summary: StringResource
    val icon: ImageVector
  }

  data object File : BuiltIn {
    override val name: StringResource = CommonRes.string.file
    override val summary: StringResource = Res.string.import_from_file
    override val icon: ImageVector = TabbyIcons.BaselineAttachFile
  }

  data object Url : BuiltIn {
    override val name: StringResource = CommonRes.string.url
    override val summary: StringResource = Res.string.import_from_url
    override val icon: ImageVector = TabbyIcons.BaselineCloudDownload
  }

  data object QR : BuiltIn {
    override val name: StringResource = Res.string.qr
    override val summary: StringResource = Res.string.import_from_qr
    override val icon: ImageVector = TabbyIcons.BaselineQrCodeScanner
  }

  class External(val name: String, val summary: String, val icon: ImageBitmap?, val id: String) :
    ProfileProvider
}
