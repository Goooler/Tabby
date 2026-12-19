package com.github.kr328.clash.home.vm

import android.app.Application
import com.github.kr328.clash.common.di.AppInfoProvider
import com.github.kr328.clash.core.ProxyCore

internal class AndroidVersionInfo(
  private val application: Application,
  private val appInfoProvider: AppInfoProvider,
) : VersionInfo {
  override val appVersion
    get() =
      application.packageManager.getPackageInfo(application.packageName, 0).versionName.orEmpty()

  override val buildCommit
    get() = appInfoProvider.buildCommit

  override val coreVersion
    get() = ProxyCore.coreVersion
}
