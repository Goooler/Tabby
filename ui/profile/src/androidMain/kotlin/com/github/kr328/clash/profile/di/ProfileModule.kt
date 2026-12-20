package com.github.kr328.clash.profile.di

import com.github.kr328.clash.profile.vm.AndroidProfileFiles
import com.github.kr328.clash.profile.vm.AndroidProfileRepository
import com.github.kr328.clash.profile.vm.AndroidProfileSources
import com.github.kr328.clash.profile.vm.AndroidProviderRepository
import com.github.kr328.clash.profile.vm.FilesViewModel
import com.github.kr328.clash.profile.vm.NewProfileViewModel
import com.github.kr328.clash.profile.vm.ProfileFiles
import com.github.kr328.clash.profile.vm.ProfileRepository
import com.github.kr328.clash.profile.vm.ProfileSources
import com.github.kr328.clash.profile.vm.ProfilesViewModel
import com.github.kr328.clash.profile.vm.PropertiesViewModel
import com.github.kr328.clash.profile.vm.ProviderRepository
import com.github.kr328.clash.profile.vm.ProvidersViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val profileModule = module {
  single<ProfileSources> { AndroidProfileSources(get()) }
  single<ProfileFiles> { AndroidProfileFiles(get()) }
  single<ProviderRepository> { AndroidProviderRepository() }
  single<ProfileRepository> { AndroidProfileRepository() }
  viewModelOf(::PropertiesViewModel)
  viewModelOf(::FilesViewModel)
  viewModelOf(::NewProfileViewModel)
  viewModelOf(::ProfilesViewModel)
  viewModelOf(::ProvidersViewModel)
}
