package com.github.kr328.clash.profile.model

internal data class Provider(
  val name: String,
  val type: Type,
  val vehicleType: VehicleType,
  val updatedAt: Long,
) {
  enum class Type {
    Proxy,
    Rule,
  }

  enum class VehicleType {
    HTTP,
    File,
    Inline,
    Compatible,
  }
}
