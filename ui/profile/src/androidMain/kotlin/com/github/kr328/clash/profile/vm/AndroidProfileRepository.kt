package com.github.kr328.clash.profile.vm

import com.github.kr328.clash.core.model.Profile as RemoteProfile
import com.github.kr328.clash.glue.remote.Broadcasts.Event
import com.github.kr328.clash.glue.remote.Remote
import com.github.kr328.clash.glue.util.withProfile
import com.github.kr328.clash.profile.model.Profile
import com.github.kr328.clash.service.remote.IProfileManager
import kotlin.uuid.Uuid
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch

internal class AndroidProfileRepository : ProfileRepository {
  override val events =
    Remote.broadcasts.event.mapNotNull { event ->
      when (event) {
        is Event.Stopped -> null
        is Event.ProfileUpdateCompleted -> event.uuid?.let { ProfileEvent.Updated(it) }
        is Event.ProfileUpdateFailed -> event.uuid?.let { ProfileEvent.Failed(it, event.reason) }
        else -> ProfileEvent.Changed
      }
    }

  override suspend fun list() = withProfile { queryAll().map { it.toProfile() } }

  override suspend fun get(uuid: Uuid) = withProfile { queryByUUID(uuid)?.toProfile() }

  override suspend fun activate(uuid: Uuid) {
    withProfile { setActive(uuid) }
  }

  override suspend fun update(uuid: Uuid) = withProfile { update(uuid) }

  override suspend fun duplicate(uuid: Uuid) = withProfile { clone(uuid) }

  override suspend fun delete(uuid: Uuid) = withProfile { delete(uuid) }

  override suspend fun patch(profile: Profile) = withProfile { saveProfile(profile) }

  override suspend fun release(uuid: Uuid) = withProfile { release(uuid) }

  override suspend fun create(type: Profile.Type, name: String, source: String) = withProfile {
    create(RemoteProfile.Type.valueOf(type.name), name, source)
  }

  override suspend fun commit(profile: Profile, onProgress: suspend (FetchProgress) -> Unit) =
    withProfile {
      saveProfile(profile)
      val manager = this
      coroutineScope {
        manager.commit(profile.uuid) progress@{ status ->
          val action =
            when (status.action) {
              FetchConfiguration -> FetchProgress.Action.FetchConfiguration
              FetchProviders -> FetchProgress.Action.FetchProviders
              Verifying -> FetchProgress.Action.Verifying
              SubscriptionInfo -> return@progress
            }
          launch {
            onProgress(
              FetchProgress(
                action,
                status.args.firstOrNull().orEmpty(),
                status.progress,
                status.max,
              ),
            )
          }
        }
      }
    }

  private suspend fun IProfileManager.saveProfile(profile: Profile) =
    patch(profile.uuid, profile.name, profile.source, profile.interval)

  private fun RemoteProfile.toProfile() =
    Profile(
      uuid,
      name,
      Profile.Type.valueOf(type.name),
      source,
      active,
      interval,
      upload,
      download,
      total,
      expire,
      updatedAt,
      imported,
      pending,
      encrypted,
    )
}
