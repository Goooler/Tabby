package com.github.kr328.clash.log.di

import com.github.kr328.clash.log.vm.AndroidLogCapture
import com.github.kr328.clash.log.vm.AndroidLogRepository
import com.github.kr328.clash.log.vm.LogCapture
import com.github.kr328.clash.log.vm.LogRepository
import com.github.kr328.clash.log.vm.LogcatViewModel
import com.github.kr328.clash.log.vm.LogsViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val logModule = module {
  single<LogRepository> { AndroidLogRepository(get()) }
  factory<LogCapture> { AndroidLogCapture(get()) }
  viewModelOf(::LogcatViewModel)
  viewModelOf(::LogsViewModel)
}
