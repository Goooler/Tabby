package com.github.kr328.clash.glue.remote

import com.github.kr328.clash.core.model.Profile
import com.github.kr328.clash.service.remote.IProfileManager
import kotlin.uuid.Uuid

class ProfileClient(remote: IProfileManager) : IProfileManager by remote {
  suspend fun queryByUUID(uuid: Uuid): Profile? = queryParcelByUUID(uuid)?.value

  suspend fun queryAll(): List<Profile> = queryAllParcels().map { it.value }

  suspend fun queryActive(): Profile? = queryActiveParcel()?.value
}
