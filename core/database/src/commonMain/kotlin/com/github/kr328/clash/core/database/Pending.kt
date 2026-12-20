package com.github.kr328.clash.core.database

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.github.kr328.clash.core.model.Profile
import kotlin.time.Clock
import kotlin.uuid.Uuid

@Entity(tableName = "pending")
data class Pending(
  @PrimaryKey val uuid: Uuid,
  val name: String,
  val type: Profile.Type,
  val source: String,
  val interval: Long,
  val upload: Long,
  val download: Long,
  val total: Long,
  val expire: Long,
  val createdAt: Long = Clock.System.now().toEpochMilliseconds(),
  val ageSecretKey: String? = null,
)
