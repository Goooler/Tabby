package com.github.kr328.clash.settings.di

import com.github.kr328.clash.settings.vm.AccessControlViewModel
import com.github.kr328.clash.settings.vm.AndroidGeoFileImporter
import com.github.kr328.clash.settings.vm.AndroidOverrideRepository
import com.github.kr328.clash.settings.vm.AppSettingsViewModel
import com.github.kr328.clash.settings.vm.CoreSettingsViewModel
import com.github.kr328.clash.settings.vm.GeoFileImporter
import com.github.kr328.clash.settings.vm.NetworkSettingsViewModel
import com.github.kr328.clash.settings.vm.OverrideRepository
import com.github.kr328.clash.settings.vm.OverrideSettingsViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val settingsModule = module {
  single<OverrideRepository> { AndroidOverrideRepository() }
  single<GeoFileImporter> { AndroidGeoFileImporter(get()) }
  viewModelOf(::AccessControlViewModel)
  viewModelOf(::AppSettingsViewModel)
  viewModelOf(::CoreSettingsViewModel)
  viewModelOf(::NetworkSettingsViewModel)
  viewModelOf(::OverrideSettingsViewModel)
}
