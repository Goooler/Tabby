package com.github.kr328.clash.common.model

data class ConfigFile(
  val id: String,
  val name: String,
  val size: Long,
  val lastModified: Long,
  val isDirectory: Boolean,
)
