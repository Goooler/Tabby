package com.github.kr328.clash.glue.util

import android.content.Context
import java.io.File

val Context.logsDir: File
  get() = cacheDir.resolve("logs")

val Context.coreDir: File
  get() = filesDir
