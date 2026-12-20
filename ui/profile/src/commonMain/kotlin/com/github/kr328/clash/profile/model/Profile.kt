package com.github.kr328.clash.profile.model

import kotlin.uuid.Uuid

internal data class Profile(
  val uuid: Uuid,
  val name: String,
  val type: Type,
  val source: String,
  val active: Boolean,
  val interval: Long,
  val upload: Long,
  val download: Long,
  val total: Long,
  val expire: Long,
  val updatedAt: Long,
  val imported: Boolean,
  val pending: Boolean,
  val encrypted: Boolean = false,
) {
  enum class Type {
    File,
    Url,
    External,
  }

  val canUpdate
    get() = !encrypted && imported && type != Type.File
}
