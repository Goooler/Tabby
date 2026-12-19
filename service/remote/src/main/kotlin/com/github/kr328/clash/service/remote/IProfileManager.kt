package com.github.kr328.clash.service.remote

import android.os.Parcelable
import com.github.kr328.clash.core.model.Profile
import com.github.kr328.kaidl.BinderInterface
import kotlin.uuid.Uuid
import kotlinx.parcelize.Parcelize

@BinderInterface
interface IProfileManager {
  suspend fun create(
    type: Profile.Type,
    name: String,
    source: String = "",
  ): Uuid

  suspend fun clone(uuid: Uuid): Uuid

  suspend fun commit(uuid: Uuid, callback: IFetchObserver? = null)

  suspend fun release(uuid: Uuid)

  suspend fun delete(uuid: Uuid)

  suspend fun patch(
    uuid: Uuid,
    name: String,
    source: String,
    interval: Long,
  )

  suspend fun update(uuid: Uuid)

  suspend fun queryParcelByUUID(uuid: Uuid): ProfileParcel?

  suspend fun queryAllParcels(): List<ProfileParcel>

  suspend fun queryActiveParcel(): ProfileParcel?

  suspend fun setActive(uuid: Uuid)
}

// kaidl 0.2.0 only recognizes direct Parcelable supertypes, not KMP type aliases.
@Parcelize class ProfileParcel(val value: Profile) : Parcelable
