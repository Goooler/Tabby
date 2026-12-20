package com.github.kr328.clash.profile.vm

import com.github.kr328.clash.profile.model.Profile
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow

internal sealed interface ProfileEvent {
  data object Changed : ProfileEvent

  data class Updated(val uuid: Uuid) : ProfileEvent

  data class Failed(val uuid: Uuid, val reason: String?) : ProfileEvent
}

internal data class FetchProgress(
  val action: Action,
  val source: String,
  val progress: Int,
  val max: Int,
) {
  enum class Action {
    FetchConfiguration,
    FetchProviders,
    Verifying,
  }
}

internal interface ProfileRepository {
  val events: Flow<ProfileEvent>

  suspend fun list(): List<Profile>

  suspend fun get(uuid: Uuid): Profile?

  suspend fun activate(uuid: Uuid)

  suspend fun update(uuid: Uuid)

  suspend fun duplicate(uuid: Uuid): Uuid

  suspend fun delete(uuid: Uuid)

  suspend fun patch(profile: Profile)

  suspend fun commit(profile: Profile, onProgress: suspend (FetchProgress) -> Unit)

  suspend fun release(uuid: Uuid)

  suspend fun create(type: Profile.Type, name: String, source: String = ""): Uuid
}
