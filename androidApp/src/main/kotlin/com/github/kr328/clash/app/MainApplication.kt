package com.github.kr328.clash.app

import android.app.Application
import android.content.Context
import co.touchlab.kermit.Logger
import com.github.kr328.clash.app.di.appModule
import com.github.kr328.clash.core.concord.clearStaleProfileSnapshots
import com.github.kr328.clash.core.database.initializeDatabase
import com.github.kr328.clash.crash.di.crashModule
import com.github.kr328.clash.glue.remote.Remote
import com.github.kr328.clash.glue.util.coreDir
import com.github.kr328.clash.home.di.homeModule
import com.github.kr328.clash.log.di.logModule
import com.github.kr328.clash.profile.di.profileModule
import com.github.kr328.clash.proxy.di.proxyModule
import com.github.kr328.clash.service.util.sendServiceRecreated
import com.github.kr328.clash.settings.di.settingsModule
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin

class MainApplication : Application() {

  override fun attachBaseContext(base: Context?) {
    super.attachBaseContext(base)
  }

  override fun onCreate() {
    super.onCreate()

    Logger.setTag("Tabby")

    val processName = getProcessName()
    if (processName == "$packageName:background") clearStaleProfileSnapshots(coreDir)
    if (processName != packageName) {
      initializeDatabase(this)
    }

    koin()

    extractGeoFiles()

    Logger.d("Process $processName started")

    if (processName == packageName) {
      Remote.launch()
    } else {
      sendServiceRecreated()
    }
  }

  private fun koin() {
    startKoin {
      androidLogger()
      androidContext(this@MainApplication)
      modules(
        appModule,
        homeModule,
        profileModule,
        crashModule,
        logModule,
        proxyModule,
        settingsModule,
      )
    }
  }

  private fun extractGeoFiles() {
    coreDir.mkdirs()

    val updateDate = packageManager.getPackageInfo(packageName, 0).lastUpdateTime
    val geoipFile = File(coreDir, "geoip.metadb")
    if (geoipFile.exists() && geoipFile.lastModified() < updateDate) {
      geoipFile.delete()
    }
    if (!geoipFile.exists()) {
      geoipFile.outputStream().use { assets.open("geoip.metadb").copyTo(it) }
    }

    val geositeFile = File(coreDir, "geosite.dat")
    if (geositeFile.exists() && geositeFile.lastModified() < updateDate) {
      geositeFile.delete()
    }
    if (!geositeFile.exists()) {
      geositeFile.outputStream().use { assets.open("geosite.dat").copyTo(it) }
    }

    val asnFile = File(coreDir, "ASN.mmdb")
    if (asnFile.exists() && asnFile.lastModified() < updateDate) {
      asnFile.delete()
    }
    if (!asnFile.exists()) {
      asnFile.outputStream().use { assets.open("ASN.mmdb").copyTo(it) }
    }
  }
}
